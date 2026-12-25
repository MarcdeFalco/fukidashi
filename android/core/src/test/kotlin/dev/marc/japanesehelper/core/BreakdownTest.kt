package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.Block
import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.Sense
import dev.marc.japanesehelper.core.text.WordDictionary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Découpage de la phrase, avec quelques entrées de JMdict recopiées. */
class BreakdownTest {
    private val dict = object : WordDictionary {
        private fun entry(id: Long, kanji: String?, kana: String, vararg senses: Sense, common: Boolean = true, frequency: Int? = null) =
            DictEntry(id, listOfNotNull(kanji), listOf(kana), listOf(kana), senses.toList(), emptyList(), common, frequency)

        private fun sense(gloss: String, pos: String, misc: String = "", info: String = "") =
            Sense(listOf(gloss), pos.split(" "), misc.split(" ").filter { it != "" }, listOf(info).filter { it != "" })

        private val entries = listOf(
            entry(1, "身", "み", sense("body", "n")),
            entry(2, "寄せる", "よせる", sense("to come near", "v1 vi"), sense("to bring near", "v1 vt")),
            entry(3, "身を寄せる", "みをよせる", sense("to live under another's roof", "exp v1")),
            entry(4, null, "かもしれない", sense("may", "exp")),
            entry(5, "花", "はな", sense("flower", "n")),
            entry(6, "彼の", "かの", sense("that", "adj-pn", "uk")),
            entry(7, "要る", "いる", sense("to be needed", "v5r vi", "uk")),
            entry(8, "居る", "いる", sense("to be", "v1 vi", "uk")),
            entry(9, "離す", "はなす", sense("to separate", "v5s vt")),
            entry(10, "話す", "はなす", sense("to talk", "v5s vt")),
            entry(13, "強い", "こわい", sense("tough", "adj-i", "uk"), common = false),
            entry(14, "怖い", "こわい", sense("scary", "adj-i")),
            entry(15, "普通", "ふつう", sense("normal", "n"), frequency = 368),
            entry(16, "不通", "ふつう", sense("suspension", "n"), frequency = 554),
            entry(17, "公演", "こうえん", sense("performance", "n"), frequency = 430),
            entry(18, "公園", "こうえん", sense("park", "n"), frequency = 440),
            entry(12, null, "とする", sense("to try to", "exp vs-i")),
            entry(11, null, "さっぱり", sense("refreshed", "adv"), sense("not at all (with neg. verb)", "adv")),
        )

        override fun lookup(text: String, limit: Int) = entries.filter { text in it.kanji || text in it.kana }.take(limit)
    }

    private fun read(text: String) = JapaneseAnalyzer.analyze(text).let { it to Breakdown.of(it, dict) }
    private fun blocks(text: String) = read(text).let { (a, b) -> b.blocks.map { k -> a.words.slice(k.words).joinToString("|") { it.surface } } }
    private fun glosses(text: String, word: String) =
        read(text).second.words.first { it.word.surface == word }.senses.map { it.en.glosses.first() }

    private fun phrase(text: String): Triple<List<String>, List<String>, List<String>> {
        val (a, b) = read(text)
        val block: Block = b.blocks.first { it.isPhrase }
        return Triple(block.expressionSpans.map { it.second.key }, block.grammar.map { it.point.id }, block.detailed(a).map { a.words[it].surface })
    }

    @Test
    fun particlesGoWithTheirWordAndIdiomsStayWhole() {
        assertEquals(listOf("義経|が", "身|を|寄せた", "奥州", "平泉|は", "静かだ"), blocks("義経が身を寄せた奥州平泉は静かだ。"))
        assertEquals(Triple(listOf("身を寄せる"), emptyList(), listOf("身", "を", "寄せた")), phrase("身を寄せた"))
    }

    @Test
    fun fixedPhrasesAreNotSplitFurther() {
        assertEquals(Triple(listOf("かもしれない"), listOf("kamoshirenai"), emptyList()), phrase("行くかもしれない"))
        assertEquals(Triple(emptyList(), listOf("temoii"), listOf("読んで")), phrase("読んでもいい"))
        // しか〜ない encadre 言え : le verbe reste détaillé
        assertEquals(listOf("しか", "言えない"), phrase("これしか言えない").third)
    }

    @Test
    fun chanceMatchesAreRejected() {
        // は + な n'est pas 花 ; 彼の se lit かれの, pas かの
        assertTrue(read("それはな").second.blocks.none { it.isPhrase })
        assertTrue(read("彼の本").second.blocks.none { it.isPhrase })
        assertTrue(read("気分がさっぱりとした").second.blocks.none { it.isPhrase })
    }

    @Test
    fun senseFollowsTheSentence() {
        assertEquals(listOf("to bring near"), glosses("身を寄せた", "寄せた"))
        assertEquals(listOf("to be"), glosses("誰もいない", "いない"))
        assertEquals(listOf("not at all (with neg. verb)"), glosses("さっぱりわからない", "さっぱり"))
        assertEquals(listOf("refreshed"), glosses("気分がさっぱりとした", "さっぱり"))
        // En kana, impossible de trancher : les deux verbes
        assertEquals(listOf("to separate", "to talk"), glosses("はなさないで！", "はなさないで"))
        // Un homophone bien plus rare n'est pas proposé, deux mots courants le sont
        assertEquals(listOf("normal"), glosses("こわくないよ！ふつう！", "ふつう"))
        assertEquals(listOf("performance", "park"), glosses("こうえんにいく", "こうえん"))
        // 強い (dur) s'écrit d'habitude en kana, mais il est rare
        assertEquals(listOf("scary"), glosses("こわくない", "こわくない"))
    }

    @Test
    fun wordsSayWhatTheyQualify() {
        val (_, b) = read("身を寄せた奥州は強大な国だ")
        assertEquals(listOf("寄せた" to "奥州", "強大な" to "国"), b.words.mapNotNull { w -> w.qualifies?.let { w.word.surface to b.words[it].word.surface } })
        // Avant une tournure (こと, はず…), rien à qualifier
        assertTrue(read("聞いたことがある").second.words.all { it.qualifies == null })
    }

    @Test
    fun rolesDescribeEndings() {
        fun roles(text: String) = read(text).second.words.last().roles.map { it.pattern to it.meaning(Lang.FR) }
        assertEquals(listOf("〜ている" to "Action en cours, état", "〜た" to "Passé, action accomplie"), roles("備えていた"))
        assertEquals(listOf("〜だろう／〜でしょう" to "Supposition"), roles("雨だろう"))
        assertEquals(listOf("〜なさい" to "Ordre"), roles("帰りなさい"))
        assertEquals(listOf("〜てください" to "Demande polie"), roles("待ってください"))
        assertEquals(listOf("〜ないで" to "Sans faire ; ne fais pas"), roles("見ないで"))
    }
}
