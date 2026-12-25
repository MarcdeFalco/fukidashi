package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.Grammar
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.SentenceMatch
import dev.marc.japanesehelper.core.text.SentenceType
import dev.marc.japanesehelper.core.text.SentenceType.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SentencesTest {
    private fun matches(text: String): List<SentenceMatch> = JapaneseAnalyzer.analyze(text).sentences
    private fun check(text: String, vararg types: SentenceType) = assertEquals(types.toSet(), matches(text).map { it.type }.toSet(), text)
    private fun grammar(text: String) = JapaneseAnalyzer.analyze(text).grammar.map { it.point.id }.toSet()

    @Test
    fun intentions() {
        check("どこへ行くんだ？", QUESTION)
        check("何してんの？", QUESTION)
        check("俺に触るな！", PROHIBITION)
        check("そんなこと言うなよ", PROHIBITION)
        check("触らないでくれ", PROHIBITION)
        check("うるさい、黙れ", ORDER)
        check("やってみろ！", ORDER)
        check("みんな逃げろーーッ！！", ORDER)
        check("食べな", ORDER)
        check("俺についてこい！", ORDER)
        check("ここで待っててね", REQUEST)
        check("父さんになりたくない", WISH)
        check("待ってくれよ、親父！", REQUEST)
        check("教えてもらえますか", REQUEST)
        check("一緒に帰ろうぜ", INVITATION)
        check("一緒に行きませんか", INVITATION)
        check("医者になりたかった", WISH)
        check("早く治りますように", WISH)
        check("もっと勉強すればよかった", REGRET)
        check("早く逃げなきゃ", OBLIGATION)
        check("行かなくてはいけない", OBLIGATION)
        check("座ってもいいですか？", PERMISSION)
        check("休んだほうがいい", ADVICE)
        check("雨が降るかもしれない", SUPPOSITION)
        check("彼は結婚するそうだ", HEARSAY)
        check("雨が降りそうだ", SUPPOSITION)
        check("なんてきれいなんだ！", EXCLAMATION)
    }

    @Test
    fun links() {
        check("春になると花が咲く", CONDITION)
        check("早くしないと間に合わない", CONDITION)
        check("何があっても守る", CONCESSION)
        check("雨なのに出かけた", CONCESSION)
        check("お前が死んだら終わりだ", CONDITION)
        check("寒いので帰ります", CAUSE)
        check("彼は来ると言っていた", QUOTE)
        check("彼女は私より背が高い", COMPARISON)
        check("見れば見るほど美しい", COMPARISON)
        check("先生に怒られた", PASSIVE)
        check("子供に薬を飲ませる", CAUSATIVE)
        check("死にたくなければ動くな", CONDITION, PROHIBITION)
    }

    /** Une étiquette fausse égare : ces phrases n'en portent pas, ou pas celle qu'on croirait. */
    @Test
    fun silentWhenNothingIsMarked() {
        listOf(
            "昨日は学校を休んで病院へ行きました。", "もう時間がありません。", "先生と話した", "彼が何を考えているか分からない。", "死んでたまるか！",
            "やめないか！", "何も食べないで寝た", "もう食べられない", "わたしの本", "だから言ったじゃないか", "疲れてて…",
        ).forEach { check(it) }
        check("「帰れ」と言われた", QUOTE, PASSIVE)
        check("先生は明日来られますか", QUESTION)
        check("なんだ、お前か", QUESTION)
    }

    @Test
    fun saysWhenItDependsOnContext() {
        for (text in listOf("助けて！", "泣かないで", "動くんじゃねえ", "そうか…", "大丈夫だろ？", "助かるために戦う")) {
            assertTrue(matches(text).single().let { !it.sure }, text)
        }
    }

    @Test
    fun cluesCoverTheMarker() {
        val a = JapaneseAnalyzer.analyze("何してんの？")
        assertEquals(listOf("何", "の", "？"), a.sentences.single().clues.map { r -> a.tokens.slice(r).joinToString("") { it.surface } })
        SentenceType.entries.forEach { t ->
            assertTrue(t in matches(t.example).map { it.type }, "exemple de $t")
            assertTrue(Lang.entries.all { t.title(it).isNotBlank() && t.clue(it).isNotBlank() })
        }
    }

    /** L'exemple d'une fiche doit porter la tournure qu'elle décrit. */
    @Test
    fun examplesShowTheirPoint() {
        // でも coupé en で + も, お茶 en un seul morceau : limites connues de Kuromoji
        val missed = Grammar.points.filter { p -> p.example != null && p.id !in grammar(p.example!!.substringBefore(' ')) }.map { it.id }
        assertEquals(listOf("demo", "o-prefix"), missed)
    }

    @Test
    fun spokenFormsAndPhrases() {
        assertTrue("teshimau" in grammar("もう食べちゃった"))
        assertTrue("teoku" in grammar("見といて"))
        assertEquals(setOf("nakereba"), grammar("行かなければならない"))
        assertTrue("nakute-ii" in grammar("言わなくてもいい") && "temoii" !in grammar("言わなくてもいい"))
        assertTrue("tewaikenai" !in grammar("行かなくてはいけない"))
        assertTrue("wake-ga-nai" in grammar("死ぬわけがない"))
        assertTrue("you-ni-suru" in grammar("毎日走るようにしている"))
        assertTrue("noni-na" in grammar("雨なのに出かけた"))
        assertTrue("ta" in grammar("死んだ") && "da" !in grammar("死んだ"))
        assertTrue("ba-hodo" in grammar("見れば見るほど美しい"))
        assertTrue("na-final" in grammar("今日は寒いな") && "na-prohibition" !in grammar("今日は寒いな"))
    }
}
