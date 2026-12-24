package dev.marc.japanesehelper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Archive déjà ouverte, et page où la lecture s'est arrêtée (à partir de 0). */
data class RecentArchive(
    val name: String,
    val size: Long,
    /** Nul si Android ne permet pas de la rouvrir sans repasser par l'appli qui l'a envoyée. */
    val uri: String?,
    val page: Int,
    val pageCount: Int,
) {
    val title: String get() = name.substringBeforeLast('.')

    /** Même archive, quelle que soit l'appli ou l'adresse par laquelle elle arrive. */
    fun isSame(other: RecentArchive) = name == other.name && size == other.size
}

/**
 * Archives récentes, la dernière ouverte en premier. Le fichier est dans no_backup : la liste
 * des lectures ne part pas dans la sauvegarde Google.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Library(private val context: Context) {
    private val file = File(context.noBackupFilesDir, "library.json")

    /** Écritures une à une, dans l'ordre, et menées à bien même si l'écran se ferme. */
    private val writer = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    private val _recents = MutableStateFlow(load())
    val recents: StateFlow<List<RecentArchive>> = _recents.asStateFlow()

    /** Enregistre l'ouverture d'une archive et rend la page où reprendre. */
    fun opened(name: String, size: Long, uri: Uri, pageCount: Int): RecentArchive {
        val kept = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        val fresh = RecentArchive(name, size, uri.toString().takeIf { kept }, 0, pageCount)
        val old = _recents.value.firstOrNull { it.isSame(fresh) }
        val item = fresh.copy(
            uri = fresh.uri ?: old?.uri,
            page = (old?.page ?: 0).coerceIn(0, pageCount - 1),
        )
        val all = listOf(item) + _recents.value.filterNot { it.isSame(item) }
        update(all.take(MAX_RECENTS))
        return item
    }

    fun setPage(archive: RecentArchive, page: Int) {
        val current = _recents.value
        if (current.none { it.isSame(archive) && it.page != page }) return
        update(current.map { if (it.isSame(archive)) it.copy(page = page) else it })
    }

    fun remove(archive: RecentArchive) = update(_recents.value.filterNot { it.isSame(archive) })

    private fun update(items: List<RecentArchive>) {
        val before = _recents.value.mapNotNull { it.uri }.toSet()
        _recents.value = items
        // Android limite le nombre d'accès gardés : rendre ceux qui ne servent plus
        (before - items.mapNotNull { it.uri }.toSet()).forEach {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        writer.launch { runCatching { save(items) }.onFailure { Log.w("Library", "Écriture impossible", it) } }
    }

    private fun save(items: List<RecentArchive>) {
        val json = JSONArray()
        for (item in items) {
            json.put(
                JSONObject()
                    .put("name", item.name)
                    .put("size", item.size)
                    .put("uri", item.uri)
                    .put("page", item.page)
                    .put("pageCount", item.pageCount),
            )
        }
        // Jamais de fichier à moitié écrit si l'appli est tuée
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.toString())
        check(tmp.renameTo(file)) { "renommage impossible" }
    }

    private fun load(): List<RecentArchive> = runCatching {
        if (!file.exists()) return emptyList()
        val json = JSONArray(file.readText())
        List(json.length()) { i ->
            val o = json.getJSONObject(i)
            RecentArchive(
                o.getString("name"),
                o.getLong("size"),
                if (o.isNull("uri")) null else o.getString("uri"),
                o.getInt("page"),
                o.getInt("pageCount"),
            )
        }
    }.onFailure { Log.w("Library", "Lecture impossible", it) }.getOrDefault(emptyList())

    companion object {
        private const val MAX_RECENTS = 30
    }
}
