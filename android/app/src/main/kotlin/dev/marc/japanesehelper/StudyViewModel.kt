package dev.marc.japanesehelper

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.marc.japanesehelper.core.study.Grade
import dev.marc.japanesehelper.core.study.Schedule
import dev.marc.japanesehelper.core.study.Srs
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.Furigana
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Kana
import dev.marc.japanesehelper.core.text.Ruby
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/** Verso d'une carte : définitions, et phrase analysée pour ses furigana. */
data class CardAnswer(val entry: DictEntry?, val analysis: Analysis, val readings: Map<Int, String>)

/** Séance de révision : [queue] commence par la carte affichée. Vide : séance terminée. */
data class ReviewSession(
    val queue: List<StudyCard>,
    /** Mots retenus depuis le début de la séance. */
    val done: Int = 0,
    val revealed: Boolean = false,
    /** Préparé dès l'affichage du recto ; null tant qu'il se charge. */
    val answer: CardAnswer? = null,
)

/** Mots à apprendre et leur révision. */
class StudyViewModel(app: Application) : AndroidViewModel(app) {
    private val store = StudyStore(app)

    /** Tous les mots, du plus récent au plus ancien. */
    private val _cards = MutableStateFlow<List<StudyCard>>(emptyList())
    val cards: StateFlow<List<StudyCard>> = _cards.asStateFlow()

    /** Heure prise en compte pour les mots à réviser, rafraîchie au retour dans l'appli. */
    private val now = MutableStateFlow(Instant.now())

    val dueCount: StateFlow<Int> = combine(_cards, now) { cards, t -> cards.count { it.schedule.isDue(t) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Lectures de kanji sues grâce aux mots retenus : leurs furigana ne s'affichent plus d'office. */
    val knownReadings: StateFlow<Set<Ruby>> = _cards.map { cards ->
        cards.filter { it.schedule.isKnown }
            .flatMap { Furigana.kanjiReadings(Furigana.align(it.written, it.reading)) }.toSet()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val prefs = app.getSharedPreferences("study", android.content.Context.MODE_PRIVATE)

    /** Furigana affichés d'office, ou masqués jusqu'à ce qu'on touche le mot. Réglage conservé. */
    private val _furigana = MutableStateFlow(prefs.getBoolean("furigana", true))
    val furigana: StateFlow<Boolean> = _furigana.asStateFlow()

    fun setFurigana(shown: Boolean) {
        _furigana.value = shown
        prefs.edit().putBoolean("furigana", shown).apply()
    }

    private val _session = MutableStateFlow<ReviewSession?>(null)
    val session: StateFlow<ReviewSession?> = _session.asStateFlow()

    /** Écran « Mes mots » ouvert. */
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        attempt {
            val saved = store.all()
            // Un mot a pu être ajouté pendant la lecture de la base
            _cards.update { added -> added + saved.filter { s -> added.none { it.entryId == s.entryId } } }
        }
    }

    fun refresh() {
        now.value = Instant.now()
    }

    fun openWords() {
        refresh()
        _open.value = true
    }

    fun closeWords() {
        _session.value = null
        _open.value = false
    }

    /** Ajoute le mot étudié dans [sel] : [entry], trouvée dans le dictionnaire sous la forme [key]. */
    fun learn(sel: Selection, entry: DictEntry, key: String) {
        val analysis = sel.analysis ?: return
        val index = sel.word ?: return
        if (_cards.value.any { it.entryId == entry.id }) return
        val word = analysis.words[index]
        // Lecture dans la phrase si elle vaut pour cette entrée (方 : ほう ou かた), sinon la plus courante
        val inSentence = (sel.readings[index] ?: word.reading)?.takeIf { key == word.surface }
        val reading = entry.kana.firstOrNull { Kana.toHiragana(it) == inSentence }
            ?: entry.commonKana.firstOrNull() ?: entry.kana.firstOrNull() ?: key
        val time = Instant.now()
        val card = StudyCard(entry.id, key, reading, analysis.text, analysis.spanOf(index, key), time, Schedule.new(time))
        _cards.update { listOf(card) + it }
        refresh()
        attempt(undo = { _cards.update { cards -> cards.filter { it.entryId != card.entryId } } }) { store.save(card) }
    }

    fun forget(card: StudyCard) = attempt {
        store.delete(card.entryId)
        _cards.update { cards -> cards.filter { it.entryId != card.entryId } }
    }

    fun startReview() {
        refresh()
        show(ReviewSession(_cards.value.filter { it.schedule.isDue(now.value) }.sortedBy { it.schedule.due }))
    }

    fun endReview() {
        refresh()
        _session.value = null
    }

    fun reveal() = _session.update { it?.copy(revealed = true) }

    /** Réponse à la carte affichée ; un mot oublié revient à la fin de la séance. */
    fun grade(grade: Grade) {
        val s = _session.value?.takeIf { it.revealed } ?: return
        val card = s.queue.firstOrNull() ?: return
        val reviewed = card.copy(schedule = Srs.review(card.schedule, grade, Instant.now()))
        _cards.update { cards -> cards.map { if (it.entryId == card.entryId) reviewed else it } }
        attempt { store.save(reviewed) }
        val rest = s.queue.drop(1)
        show(if (grade == Grade.AGAIN) ReviewSession(rest + reviewed, s.done) else ReviewSession(rest, s.done + 1))
    }

    private fun show(session: ReviewSession) {
        _session.value = session
        val card = session.queue.firstOrNull() ?: return refresh()
        attempt {
            val answer = withContext(Dispatchers.IO) {
                val dict = Dictionary.shared(getApplication())
                val analysis = JapaneseAnalyzer.analyze(card.sentence, CharacterNames.shared(getApplication()).all.value)
                CardAnswer(dict.entry(card.entryId), analysis, dict.readings(analysis))
            }
            // Comparaison sur la file entière : la même carte peut revenir après un oubli
            _session.update { if (it?.queue == session.queue) it.copy(answer = answer) else it }
        }
    }

    fun dismissError() {
        _error.value = null
    }

    private fun attempt(undo: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                undo()
                val app = getApplication<Application>()
                Log.e("StudyViewModel", "Mots à apprendre", e)
                _error.value = app.getString(R.string.error_format, app.getString(R.string.error_words), e.message ?: e.toString())
            }
        }
    }

    override fun onCleared() = store.close()
}
