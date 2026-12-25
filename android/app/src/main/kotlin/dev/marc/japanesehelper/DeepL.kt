package dev.marc.japanesehelper

import android.content.Context
import dev.marc.japanesehelper.core.text.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Réponse d'erreur de l'API DeepL. */
class DeepLException(val code: Int) : Exception("DeepL : HTTP $code")

/**
 * Traduction d'une bulle par l'API DeepL, dans les versions debug et essai seulement (ENABLED) :
 * l'appli publiée reste hors ligne. La clé est saisie dans l'appli et rangée dans no_backup, donc
 * absente de la sauvegarde en ligne d'Android ; à défaut, celle de local.properties (debug).
 */
class DeepL(context: Context) {
    private val file = File(context.noBackupFilesDir, "deepl.key")

    @Volatile
    private var saved = if (ENABLED && file.exists()) file.readText().trim() else ""

    /** Clé refusée par DeepL : à corriger avant la prochaine traduction. */
    @Volatile
    private var rejected = false

    private val key get() = saved.ifEmpty { BuildConfig.DEEPL_KEY }

    val hasSavedKey get() = saved.isNotEmpty()
    val needsKey get() = key.isEmpty() || rejected

    /** Enregistre la clé, ou l'efface si [value] est vide. */
    fun saveKey(value: String) {
        saved = value.trim()
        rejected = false
        if (saved.isEmpty()) file.delete() else file.writeText(saved)
    }

    suspend fun translate(text: String, lang: Lang): String = withContext(Dispatchers.IO) {
        check(ENABLED) { "DeepL absent de cette version" }
        val key = key
        // Les clés gratuites (suffixe :fx) ont leur propre serveur
        val host = if (key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
        val target = when (lang) {
            Lang.FR -> "FR"
            Lang.EN -> "EN-US"
        }
        val body = listOf("text" to text, "source_lang" to "JA", "target_lang" to target)
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = URL("https://$host/v2/translate").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "DeepL-Auth-Key $key")
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode != 200) {
                rejected = conn.responseCode == 403
                throw DeepLException(conn.responseCode)
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            json.getJSONArray("translations").getJSONObject(0).getString("text")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Faux dans l'appli publiée, qui n'a pas la permission INTERNET. */
        const val ENABLED = BuildConfig.DEEPL
    }
}
