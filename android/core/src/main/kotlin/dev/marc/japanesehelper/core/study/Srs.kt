package dev.marc.japanesehelper.core.study

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/** Réponse à une révision, de l'oubli à l'évidence. */
enum class Grade { AGAIN, HARD, GOOD, EASY }

/**
 * Où en est la mémorisation d'un mot.
 * [due] : prochaine révision ; [intervalDays] : écart jusqu'à elle (0 = mot nouveau ou oublié) ;
 * [ease] : facteur d'allongement des écarts, propre au mot ; [lapses] : nombre d'oublis.
 */
data class Schedule(val due: Instant, val intervalDays: Int = 0, val ease: Double = START_EASE, val lapses: Int = 0) {
    fun isDue(now: Instant) = !due.isAfter(now)

    /** Mot retenu : au moins une semaine d'écart, soit trois « su » de suite. */
    val isKnown get() = intervalDays >= 7

    companion object {
        const val START_EASE = 2.5

        /** Mot ajouté à l'instant : à réviser dès la prochaine séance. */
        fun new(now: Instant) = Schedule(now)
    }
}

/**
 * Révision espacée, variante de SM-2 (l'algorithme d'origine d'Anki) : 1 jour, 3 jours, puis
 * l'écart est multiplié par [Schedule.ease]. Un mot oublié repart de zéro, avec une facilité réduite.
 */
object Srs {
    private const val MIN_EASE = 1.3
    private const val MAX_INTERVAL = 3650

    /** Un mot oublié revient dans la séance ; s'il n'est pas revu, il est dû peu après. */
    private val RETRY: Duration = Duration.ofMinutes(10)

    /** La journée commence à 4 h : une séance après minuit compte pour la veille. */
    private const val DAY_START_HOUR = 4L

    fun review(s: Schedule, grade: Grade, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Schedule {
        if (grade == Grade.AGAIN) {
            // Mot jamais retenu (nouveau, ou déjà raté dans la séance) : pas de nouvelle pénalité
            val forgotten = s.intervalDays > 0
            return s.copy(
                due = now + RETRY,
                intervalDays = 0,
                ease = if (forgotten) max(MIN_EASE, s.ease - 0.2) else s.ease,
                lapses = s.lapses + if (forgotten) 1 else 0,
            )
        }
        val previous = s.intervalDays
        val good = when (previous) {
            0 -> 1
            1 -> 3
            else -> grow(previous, s.ease)
        }
        val days = when (grade) {
            Grade.HARD -> if (previous == 0) 1 else grow(previous, 1.2)
            Grade.GOOD -> good
            // Toujours plus loin que « su », même quand les écarts courts s'arrondissent pareil
            else -> if (previous == 0) 4 else max(good + 1, grow(previous, s.ease * 1.3))
        }.coerceAtMost(MAX_INTERVAL)
        val ease = when (grade) {
            Grade.HARD -> max(MIN_EASE, s.ease - 0.15)
            Grade.EASY -> s.ease + 0.15
            else -> s.ease
        }
        return s.copy(due = dayStart(now, zone, days), intervalDays = days, ease = ease)
    }

    private fun grow(days: Int, factor: Double) = max(days + 1, (days * factor).roundToInt())

    /** Début de la journée d'étude, [plusDays] jours après celle de [now]. */
    private fun dayStart(now: Instant, zone: ZoneId, plusDays: Int): Instant =
        now.atZone(zone).minusHours(DAY_START_HOUR).toLocalDate().plusDays(plusDays.toLong())
            .atTime(DAY_START_HOUR.toInt(), 0).atZone(zone).toInstant()
}
