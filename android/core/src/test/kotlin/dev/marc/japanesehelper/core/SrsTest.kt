package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.study.Grade
import dev.marc.japanesehelper.core.study.Schedule
import dev.marc.japanesehelper.core.study.Srs
import dev.marc.japanesehelper.core.text.Furigana
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SrsTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(paris).toInstant()
    private fun Schedule.next(grade: Grade, now: Instant = due) = Srs.review(this, grade, now, paris)

    @Test
    fun newWordIsDueAtOnce() {
        val now = at("2026-12-24T21:00")
        assertTrue(Schedule.new(now).isDue(now))
    }

    @Test
    fun intervalsGrowWithGoodAnswers() {
        val intervals = generateSequence(Schedule.new(at("2026-12-24T21:00"))) { it.next(Grade.GOOD) }.drop(1).take(5)
        assertEquals(listOf(1, 3, 8, 20, 50), intervals.map { it.intervalDays }.toList())
    }

    @Test
    fun dueInTheMorningWhateverTheTimeOfTheSession() {
        // Révisé à 21 h : dû le lendemain dès 4 h, pas seulement à 21 h
        assertEquals(at("2026-12-25T04:00"), Schedule.new(at("2026-12-24T21:00")).next(Grade.GOOD).due)
        // Après minuit, la séance compte encore pour la veille
        assertEquals(at("2026-12-25T04:00"), Schedule.new(at("2026-12-25T01:00")).next(Grade.GOOD).due)
        // Changement d'heure (29 mars 2026) : toujours 4 h, heure locale
        assertEquals(at("2026-03-29T04:00"), Schedule.new(at("2026-03-28T21:00")).next(Grade.GOOD).due)
    }

    @Test
    fun forgottenWordStartsAgain() {
        val known = Schedule(at("2026-12-24T04:00"), intervalDays = 20)
        val lapsed = known.next(Grade.AGAIN)
        assertEquals(0, lapsed.intervalDays)
        assertEquals(1, lapsed.lapses)
        assertTrue(lapsed.ease < known.ease)
        assertFalse(lapsed.isDue(known.due))
        // Raté encore dans la même séance : un seul oubli compté
        assertEquals(lapsed.copy(due = lapsed.next(Grade.AGAIN).due), lapsed.next(Grade.AGAIN))
        assertEquals(1, lapsed.next(Grade.GOOD).intervalDays)
    }

    @Test
    fun gradesAreOrdered() {
        for (days in listOf(0, 1, 2, 3, 10, 100)) for (ease in listOf(1.3, 2.5)) {
            val s = Schedule(at("2026-12-24T04:00"), days, ease)
            val (again, hard, good, easy) = Grade.entries.map { s.next(it).intervalDays }
            assertTrue(again < hard && hard <= good && good < easy, "$days j, facilité $ease : $again $hard $good $easy")
            if (days > 0) assertTrue(hard > days)
        }
        // La facilité ne descend jamais sous 1,3 et l'écart reste borné
        assertEquals(1.3, generateSequence(Schedule(at("2026-12-24T04:00"), 5)) { it.next(Grade.HARD) }.elementAt(12).ease)
        assertEquals(3650, Schedule(at("2026-12-24T04:00"), 3000).next(Grade.EASY).intervalDays)
    }

    @Test
    fun knownAfterThreeGoodAnswers() {
        val steps = generateSequence(Schedule.new(at("2026-12-24T21:00"))) { it.next(Grade.GOOD) }.take(4).toList()
        assertEquals(listOf(false, false, false, true), steps.map { it.isKnown })
        assertFalse(steps.last().next(Grade.AGAIN).isKnown)
    }

    @Test
    fun kanjiReadingsMatchAcrossConjugations() {
        fun known(written: String, reading: String) = Furigana.kanjiReadings(Furigana.align(written, reading))
        val yoseta = JapaneseAnalyzer.analyze("身を寄せた").words[2]
        assertEquals("寄せた", yoseta.surface)
        assertEquals(known("寄せる", "よせる"), Furigana.kanjiReadings(yoseta.furigana))
        assertTrue(known("方", "かた") != known("方", "ほう"))
        assertTrue(known("ハンパ", "はんぱ").isEmpty())
    }

    @Test
    fun wordIsLocatedInItsSentence() {
        val a = JapaneseAnalyzer.analyze("義経が身を寄せた奥州")
        assertEquals("寄せた", "義経が身を寄せた奥州".substring(a.spanOf(4, "寄せる")))
        // Nom composé trouvé en réunissant plusieurs mots : tout le composé
        val temple = JapaneseAnalyzer.analyze("昔の中尊寺金色堂だ")
        val i = temple.words.indexOfFirst { it.surface.startsWith("中") }
        assertEquals("中尊寺金色堂", temple.text.substring(temple.spanOf(i, "中尊寺金色堂")))
        // Le même mot deux fois : celui qui a été touché
        val twice = JapaneseAnalyzer.analyze("人は人だ")
        assertEquals(2..2, twice.spanOf(2, "人"))
    }
}
