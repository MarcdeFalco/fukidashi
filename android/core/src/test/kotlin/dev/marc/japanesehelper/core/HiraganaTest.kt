package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Sense
import dev.marc.japanesehelper.core.text.WordDictionary
import dev.marc.japanesehelper.core.text.WordKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phrases tout en hiragana, sans particules : le parler des enfants dans les mangas. */
class HiraganaTest {
    private fun cut(text: String) = JapaneseAnalyzer.analyze(text).words.joinToString("|") { it.surface }
    private fun lemma(text: String, surface: String) = JapaneseAnalyzer.analyze(text).words.first { it.surface == surface }.lemma

    @Test
    fun wordsWithoutKanji() {
        assertEquals("ここ|の|みち|あっちがわ|とおって|！", cut("ここのみちあっちがわとおって！"))
        assertEquals("がっこう|の|まえ|で|まってて", cut("がっこうのまえでまってて"))
        assertEquals("でんしゃ|が|おくれた|せい|で|まにあわなかった", cut("でんしゃがおくれたせいでまにあわなかった"))
        assertEquals("むり|を|しない|ほう|が|いい", cut("むりをしないほうがいい"))
        assertEquals("かぞく|と|いく", cut("かぞくといく"))
        assertEquals("ねこ|いた|！", cut("ねこいた！"))
        assertEquals("みず|のみたい", cut("みずのみたい"))
        assertEquals("あした|うみ|いこう", cut("あしたうみいこう"))
        assertEquals("うみ", lemma("あしたうみいこう", "うみ"))
        assertEquals("はら|へった", cut("はらへった"))
        assertEquals("ともだち|と|はなす", cut("ともだちとはなす"))
    }

    @Test
    fun usualVerbBehindASharedForm() {
        assertEquals("とおる", lemma("あっちがわとおって！", "とおって"))
        assertEquals("まつ", lemma("まって！", "まって"))
        assertEquals("もつ", lemma("これもって", "もって"))
    }

    /** Les mots ajoutés ne cachent pas les formes conjuguées qui se lisent comme eux (支店, 委員, 城). */
    @Test
    fun conjugatedFormsBeforeHomophones() {
        assertEquals("何|してん|の|？", cut("何してんの？"))
        assertEquals("やめろ|！", cut("やめろ！"))
        assertTrue(JapaneseAnalyzer.analyze("どうすればいいんだ").words.none { it.surface == "いいん" && it.kind == WordKind.NOUN })
    }

    @Test
    fun uncertainCutIsShown() {
        assertEquals("これ|か|って", assertNotNull(JapaneseAnalyzer.analyze("これかって").alternative).joinToString("|") { it.surface })
        assertNull(JapaneseAnalyzer.analyze("がっこうのまえでまってて").alternative)
        assertNull(JapaneseAnalyzer.analyze("ここのみちあっちがわとおって！").alternative)
        assertNull(JapaneseAnalyzer.analyze("水飲みたい").alternative)
    }

    /** みち : 海驢 (otarie) est marqué « s'écrit en kana », mais 道 est le mot courant. */
    @Test
    fun commonNounBeforeRareOne() {
        fun noun(id: Long, kanji: String, common: Boolean, vararg misc: String) =
            DictEntry(id, listOf(kanji), listOf("みち"), listOf("みち"), listOf(Sense(listOf(kanji), listOf("n"), misc.toList(), emptyList())), emptyList(), common)
        val dict = object : WordDictionary {
            override fun lookup(text: String, limit: Int) = if (text == "みち") listOf(noun(1, "海驢", false, "uk"), noun(2, "道", true)) else emptyList()
        }
        val word = Breakdown.of(JapaneseAnalyzer.analyze("ここのみちあっちがわとおって！"), dict).words.first { it.word.surface == "みち" }
        assertEquals(listOf("道"), word.senses.map { it.entry.kanji.first() })
    }
}
