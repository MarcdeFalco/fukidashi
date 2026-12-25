package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Sense
import dev.marc.japanesehelper.core.text.WordDictionary
import dev.marc.japanesehelper.core.text.WordKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Qui fait l'action, qui la reçoit : le sens de に dépend du verbe. */
class WhoDoesWhatTest {
    private fun grammar(text: String) = JapaneseAnalyzer.analyze(text).grammar.map { it.point.id }
    private fun ni(text: String) = grammar(text).filter { it == "ni" || it.startsWith("ni-") && it.substringAfter('-') in ROLES }

    @Test
    fun niFollowsItsVerb() {
        val expected = mapOf(
            "とーちゃんにかってもらった" to listOf("ni-favor"),
            "あなたに来てほしい" to listOf("ni-favor"),
            "とーちゃんに店に連れて行ってもらった" to listOf("ni-favor", "ni"),
            "犬に手を噛まれた" to listOf("ni-agent"),
            "母に行けと言われた" to listOf("ni-agent"),
            "先生に「帰れ」と言われた" to listOf("ni-agent"),
            "子供に薬を飲ませる" to listOf("ni-causee"),
            "母に買い物に行かせられた" to listOf("ni-forcer", "ni"),
            "父にもらった" to listOf("ni-source"),
            "妹に買ってくれた" to listOf("ni-benefit"),
        )
        expected.forEach { (text, roles) -> assertEquals(roles, ni(text), text) }
    }

    /** Un lieu, un moment, un but n'agissent pas ; 会う, 任せる visent quelqu'un. */
    @Test
    fun ordinaryNi() {
        for (text in listOf(
            "駅に行く", "学校に行かせてもらった", "誕生日にかってもらった", "机に置かれた手紙", "一緒に食べてもらった", "東京に行ってもらった", "お前に任せられない",
            "母に会わせてもらった", "先生に聞いた",
        )) assertEquals(listOf("ni"), ni(text), text)
        // Rien ne dit si 大工 est une personne : on ne tranche pas
        assertEquals(listOf("ni-either"), ni("大工に直してもらった"))
    }

    @Test
    fun givingAndReceivingAreDistinct() {
        assertTrue("temorau" in grammar("買ってもらった") && "tekureru" !in grammar("買ってもらった"))
        assertTrue("tekureru" in grammar("買ってくれた"))
        assertTrue("teageru" in grammar("買ってあげた"))
        assertTrue("sasetemorau" in grammar("帰らせてもらった") && "temorau" !in grammar("帰らせてもらった"))
    }

    @Test
    fun drawnOutFamilyWordsAreCommonNouns() {
        val dad = DictEntry(1, listOf("父ちゃん"), listOf("とうちゃん"), emptyList(), listOf(Sense(listOf("dad"), listOf("n"), emptyList(), emptyList())), emptyList(), false)
        val dict = object : WordDictionary {
            override fun lookup(text: String, limit: Int) = if (text == "とうちゃん") listOf(dad) else emptyList()
        }
        val word = Breakdown.of(JapaneseAnalyzer.analyze("とーちゃんにかってもらった"), dict).words.first()
        assertEquals(WordKind.NOUN, word.word.kind)
        assertEquals("とーちゃん", word.word.surface)
        assertEquals(listOf(dad), word.senses.map { it.entry })
        assertEquals("おとーさん", JapaneseAnalyzer.analyze("おとーさんは？").words.first().surface)
    }

    /** JMdict range 掻く parmi les mots en kana ; 書く, bien plus courant, doit apparaître avant. */
    @Test
    fun commonHomophoneComesFirst() {
        fun verb(id: Long, kanji: String, freq: Int?, vararg misc: String) =
            DictEntry(id, listOf(kanji), listOf("かく"), listOf("かく"), listOf(Sense(listOf(kanji), listOf("v5k", "vt"), misc.toList(), emptyList())), emptyList(), true, freq)
        val dict = object : WordDictionary {
            override fun lookup(text: String, limit: Int) = if (text == "かく") listOf(verb(1, "掻く", null, "uk"), verb(2, "書く", 169)) else emptyList()
        }
        val word = Breakdown.of(JapaneseAnalyzer.analyze("手紙をかく"), dict).words.last()
        assertEquals(listOf("書く", "掻く"), word.senses.map { it.entry.kanji.first() })
    }

    private companion object {
        val ROLES = setOf("agent", "favor", "causee", "forcer", "source", "benefit", "either")
    }
}
