package dev.marc.japanesehelper.core.text

/**
 * Fréquence des mots courants qui ont un homophone courant, d'après wordfreq (export/export_frequency.py).
 * Celle des kanji ne suffit pas : 不 est plus fréquent que 普, mais 普通 (normal) l'est bien plus que 不通 (coupé).
 */
object WordFrequency {
    private val levels: Map<Long, Int> by lazy {
        checkNotNull(WordFrequency::class.java.getResourceAsStream("/dev/marc/japanesehelper/core/text/frequency.tsv")) { "frequency.tsv manquant" }
            .bufferedReader().useLines { lines -> lines.associate { l -> l.substringBefore('\t').toLong() to l.substringAfter('\t').toInt() } }
    }

    /** Toutes les valeurs du fichier sont plus petites. */
    private const val UNKNOWN = 1000

    /** Rang de l'entrée JMdict [id], plus petit = plus courant ; à défaut, d'après celui de son premier [kanji]. */
    fun of(id: Long, kanji: Int?): Int? = levels[id] ?: kanji?.plus(UNKNOWN)
}
