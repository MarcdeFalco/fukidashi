package dev.marc.japanesehelper

import dev.marc.japanesehelper.core.text.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Traduction d'une bulle par l'API DeepL. Disponible seulement dans les versions de
 * développement compilées avec une clé (deepl.key dans local.properties) : l'appli publiée reste hors ligne.
 */
object DeepL {
    private val key = BuildConfig.DEEPL_KEY

    val available: Boolean = key.isNotEmpty()

    suspend fun translate(text: String, lang: Lang): String = withContext(Dispatchers.IO) {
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
            if (conn.responseCode != 200) error("DeepL : HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            json.getJSONArray("translations").getJSONObject(0).getString("text")
        } finally {
            conn.disconnect()
        }
    }
}
