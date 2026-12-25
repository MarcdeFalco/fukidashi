package dev.marc.japanesehelper.core.text

/** Un sens d'une entrée : gloses + natures et remarques (codes JMdict). */
data class Sense(val glosses: List<String>, val pos: List<String>, val misc: List<String>, val info: List<String>)

data class DictEntry(
    val id: Long,
    val kanji: List<String>,
    val kana: List<String>,
    /** Lectures marquées « courantes » dans JMdict. */
    val commonKana: List<String>,
    val senses: List<Sense>,
    val sensesFr: List<Sense>,
    val common: Boolean,
    /** Rang de fréquence, plus petit = plus courant ([WordFrequency]) ; null si inconnu. */
    val frequency: Int? = null,
)

/** Recherche d'une forme exacte, écrite ou lue, les entrées les plus courantes d'abord. */
interface WordDictionary {
    fun lookup(text: String, limit: Int = 6): List<DictEntry>
}
