package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.WordDictionary
import dev.marc.japanesehelper.core.text.WordKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NamesTest {
    private fun words(text: String, vararg names: String) = JapaneseAnalyzer.analyze(text, names.toSet()).words.map { it.surface }
    private fun names(text: String, vararg known: String) = JapaneseAnalyzer.analyze(text, known.toSet()).words.mapNotNull { it.name }

    @Test
    fun choppedNameAtTheStartOfASentence() {
        for (after in listOf("は元気だ", "も行く！", "と！", "の家", "だよ", "って誰？", "！", "、ごはんだよ")) {
            assertEquals(listOf("よつば"), names("よつば$after"), after)
        }
        assertEquals(listOf("よつば", "は", "元気だ"), words("よつばは元気だ"))
        assertEquals(WordKind.PROPER_NOUN, JapaneseAnalyzer.analyze("よつばは元気だ").words.first().kind)
    }

    @Test
    fun nameBeforeAnHonorific() {
        assertEquals(listOf("あさぎ"), names("ねえ、あさぎちゃんは？"))
        assertEquals(listOf("ふうか"), names("今日はふうかさんと遊ぶ"))
        assertEquals(listOf("えな"), names("えなちゃんとみうらちゃん"))
        assertEquals(listOf("ルフィ"), names("ルフィさん"))
        assertEquals(listOf("とー", "よつば"), names("とーちゃん、よつばおなかすいた"))
    }

    /** Ni たくさん, ni ちゃんと, ni les parents ne sont des personnages à deviner. */
    @Test
    fun ordinaryWordsAreNotNames() {
        for (text in listOf(
            "もうちゃんとしなさい", "これがちゃんとできた", "もういくんだ", "さんぽに行こう", "たくさんある", "もうおじさんったら", "三人でさんじに",
            "おまわりさんだ", "みなさん、こんにちは", "お母さん", "おばあちゃん", "赤ちゃんが泣いた", "ねこちゃん", "見えないよ", "なみだが出た", "ね、行こう",
        )) assertEquals(emptyList(), names(text), text)
    }

    @Test
    fun rememberedNames() {
        assertEquals(listOf("今日", "よつば", "は", "行く"), words("今日よつばは行く", "よつば"))
        assertEquals(listOf("やんだ", "が", "来た"), words("やんだが来た", "やんだ"))
        assertEquals(listOf("よつば", "よつば"), names("よつばだよ！よつばは強いぞ", "よつば"))
        // Pas au milieu d'un mot
        assertEquals(emptyList(), names("見えないよ", "えな"))
        // Le nom de remplacement déjà dans la phrase
        assertEquals(listOf("よつば"), names("田中とよつば", "よつば"))
        // Le texte n'est jamais modifié
        for (t in listOf("よつばと田中よつばちゃん！！", "よつばよつば", "超よつば号")) assertEquals(t, words(t, "よつば").joinToString(""))
    }

    /** よつば, « trèfle à quatre feuilles » dans JMdict, n'a pas ce sens ici. */
    @Test
    fun namesHaveNoMeaning() {
        val dict = object : WordDictionary {
            override fun lookup(text: String, limit: Int): List<DictEntry> = if (text == "よつば" || text == "つば") error(text) else emptyList()
        }
        assertTrue(Breakdown.of(JapaneseAnalyzer.analyze("よつば！"), dict).words.first().senses.isEmpty())
    }
}
