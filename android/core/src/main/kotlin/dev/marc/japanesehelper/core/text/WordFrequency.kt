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

    /**
     * [level] désigne-t-il un mot trop rare à côté de [best] pour être proposé ? Écart de 130 centibels, soit
     * vingt fois : 不通 disparaît derrière 普通, 公園 reste à côté de 公演. Fréquence inconnue : on ne tranche pas.
     */
    fun negligible(level: Int?, best: Int?): Boolean =
        level != null && best != null && level < UNKNOWN && level - best >= 130

    /** Toutes les valeurs du fichier sont plus petites. */
    private const val UNKNOWN = 1000

    /** Rang de l'entrée JMdict [id], plus petit = plus courant ; à défaut, d'après celui de son premier [kanji]. */
    fun of(id: Long, kanji: Int?): Int? = levels[id] ?: kanji?.plus(UNKNOWN)
}
