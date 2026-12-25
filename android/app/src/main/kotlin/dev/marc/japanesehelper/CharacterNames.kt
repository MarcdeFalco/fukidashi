package dev.marc.japanesehelper

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

/**
 * Noms de personnages retenus par le lecteur, un par ligne. Dans no_backup, comme « Mes mots » :
 * ils disent ce qu'on lit, et l'appli promet de ne rien envoyer (docs/privacy.html).
 */
class CharacterNames private constructor(context: Context) {
    private val file = File(context.noBackupFilesDir, "names.txt")
    private val _all = MutableStateFlow(
        try {
            if (file.exists()) file.readLines().filter { it.isNotBlank() }.toSet() else emptySet()
        } catch (e: IOException) {
            Log.e("CharacterNames", "Lecture des noms", e)
            emptySet()
        },
    )
    val all: StateFlow<Set<String>> = _all.asStateFlow()

    /** Lève IOException si le fichier ne peut être écrit ; la liste reste alors inchangée. */
    fun add(name: String) = save(_all.value + name.trim())
    fun remove(name: String) = save(_all.value - name)

    private fun save(names: Set<String>) {
        // Écrit à côté puis renommé : une coupure ne perd pas la liste
        val temp = File(file.path + ".tmp")
        temp.writeText(names.joinToString("\n"))
        if (!temp.renameTo(file)) throw IOException("${file.name} : renommage impossible")
        _all.value = names
    }

    companion object {
        @Volatile private var instance: CharacterNames? = null
        fun shared(context: Context) = instance ?: synchronized(this) {
            instance ?: CharacterNames(context.applicationContext).also { instance = it }
        }
    }
}
