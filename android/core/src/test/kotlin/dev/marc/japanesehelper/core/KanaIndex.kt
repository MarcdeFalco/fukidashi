package dev.marc.japanesehelper.core

import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.util.SimpleResourceResolver
import dev.marc.japanesehelper.core.text.Kana
import java.io.File
import java.util.zip.GZIPOutputStream

/**
 * Fabrique `kana.bin`, lu par Segmenter : pour chaque suite de hiragana, les mots courants qu'IPADIC ne
 * connaît qu'en kanji. À relancer si IPADIC ou JMdict change :
 *
 *     python export/export_kana_words.py export/out/dictionary.db kana_words.tsv
 *     cd android && ./gradlew :core:kanaIndex -Pwords=../kana_words.tsv
 */
private object KanaIndex {
    private class Entry(val id: Int, val features: Array<String>, val cost: Int) {
        val pos1 get() = features[0]
        val pos2 get() = features[1]
        val pos3 get() = features[2]
        val lemma get() = features[6]
        val inflected get() = features[5] != "*"
        val kana = Kana.toHiragana(features[7])
    }

    private class Kept(val entry: Entry, val base: String, val extra: Int)

    private val WORDS = setOf("名詞", "動詞", "形容詞", "副詞", "連体詞", "接続詞", "感動詞")

    fun build(words: File, output: File) {
        val ranks = HashMap<String, Int>()
        words.forEachLine { line ->
            val (word, reading, rank) = line.split('\t')
            ranks.merge(word + '\t' + Kana.toHiragana(reading), rank.toInt(), ::minOf)
        }
        val dictionary = TokenInfoDictionary.newInstance(SimpleResourceResolver(Tokenizer::class.java))
        val entries = entries(dictionary)
        val bases = entries.filter { it.features[5] == "基本形" }.groupBy({ it.lemma + it.features[4] }, { it.kana })
        val tokenizer = Tokenizer()
        val kept = entries.mapNotNull { keep(it, bases, ranks, tokenizer) }
            // À même nature, un seul mot par lecture : le découpage n'en dépend pas, le sens se choisit après
            .groupBy { Triple(it.entry.kana, dictionary.getLeftId(it.entry.id), dictionary.getRightId(it.entry.id)) }
            .map { (_, same) -> same.minBy { it.entry.cost + it.extra } }
            .sortedWith(compareBy({ it.entry.kana }, { it.entry.id }))
            .groupBy { it.entry.kana }
        GZIPOutputStream(output.outputStream()).bufferedWriter().use { out ->
            for ((kana, list) in kept) {
                out.write(kana + "\t" + list.joinToString("\t") { "${it.entry.id},${it.extra}" + if (it.base != kana) ",${it.base}" else "" } + "\n")
            }
        }
        println("${kept.size} suites de hiragana, ${kept.values.sumOf { it.size }} mots, ${output.length() / 1024} Ko")
    }

    private fun entries(dictionary: TokenInfoDictionary): List<Entry> = buildList {
        var source = 0
        try {
            while (true) {
                for (id in dictionary.lookupWordIds(source)) add(Entry(id, dictionary.getAllFeaturesArray(id), dictionary.getWordCost(id)))
                source++
            }
        } catch (e: IndexOutOfBoundsException) {
            // Fin de la table : Kuromoji n'en donne pas la taille
        }
    }

    private fun keep(e: Entry, bases: Map<String, List<String>>, ranks: Map<String, Int>, tokenizer: Tokenizer): Kept? {
        if (e.pos1 !in WORDS || !Kana.hasKanji(e.lemma) || e.kana.any { it !in 'ぁ'..'ゖ' && it != 'ー' }) return null
        // Noms de personnes et sigles : trop d'homophones. 来る a déjà ses formes en kana.
        if (e.pos2 == "数" || e.pos2 == "固有名詞" && e.pos3 != "地域" || e.lemma == "来る") return null
        if (e.kana.length == 1 && (e.pos1 != "名詞" || e.pos2 != "一般")) return null
        val readings = if (e.inflected) bases[e.lemma + e.features[4]].orEmpty().filter { it.first() == e.kana.first() } else listOf(e.kana)
        val base = readings.firstOrNull { ranks.containsKey(e.lemma + "\t" + it) }
        // Suffixes (側, 達) : JMdict ne les donne pas toujours comme mots courants
        val suffix = e.pos2 == "接尾" && e.pos3 == "一般"
        if (base == null && !suffix) return null
        val extra = (ranks[e.lemma + "\t" + base] ?: 0) * RARITY / 100 + if (conjugated(e, tokenizer)) CONJUGATED else 0
        return Kept(e, base ?: e.kana, extra)
    }

    /** し|てん (支店), いい|ん (委員), しろ (城) : un nom qui se lit aussi comme une forme conjuguée très courante. */
    private fun conjugated(e: Entry, tokenizer: Tokenizer): Boolean {
        if (e.pos1 != "名詞") return false
        val pieces = tokenizer.tokenize(e.kana)
        return pieces.all { it.isKnown } && (pieces.first().partOfSpeechLevel1 == "動詞" && pieces.first().partOfSpeechLevel2 == "自立" || pieces.first().partOfSpeechLevel1 == "形容詞") &&
            pieces.drop(1).all { it.partOfSpeechLevel1 in setOf("助動詞", "助詞") || it.partOfSpeechLevel2 == "非自立" }
    }

    private const val RARITY = 100
    private const val CONJUGATED = 5000
}

fun main(args: Array<String>) = KanaIndex.build(File(args[0]), File(args[1]))
