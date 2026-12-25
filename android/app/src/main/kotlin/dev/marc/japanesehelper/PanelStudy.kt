package dev.marc.japanesehelper

import android.graphics.Bitmap
import android.util.Log
import dev.marc.japanesehelper.core.Detection
import dev.marc.japanesehelper.core.Panel
import dev.marc.japanesehelper.core.PanelDetector
import dev.marc.japanesehelper.core.text.Lang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Page préparée pour l'étude : ses cases, et ses bulles lues et analysées au fur et à mesure. */
data class StudyPage(
    /** Absente si l'image est illisible, ou libérée parce que la page est loin. */
    val bitmap: Bitmap?,
    val panels: List<Panel>,
    /** Une bulle par zone de texte ; les cases y renvoient par leur indice. */
    val bubbles: List<Selection>,
    val unreadable: Boolean = false,
)

/** Où l'on en est. [panel] peut dépasser la dernière case : page prise par la fin, pas encore découpée. */
data class StudyPosition(val page: Int, val panel: Int) {
    fun panelIn(page: StudyPage) = panel.coerceIn(0, maxOf(0, page.panels.lastIndex))
}

/**
 * Étude case par case. Tout est préparé d'avance : la page courante à partir de la case affichée,
 * puis la suivante, puis la précédente, une bulle à la fois. Appelé sur le fil principal.
 */
class PanelStudy(
    private val source: PageSource,
    startPage: Int,
    private val scope: CoroutineScope,
    private val engine: OcrEngine,
    private val analysis: BubbleAnalysis,
    private val translate: suspend (String, Lang) -> BubbleText,
    /** Zones déjà détectées pendant la lecture. */
    private val known: (Int) -> List<Detection>?,
    private val onDetected: (Int, List<Detection>) -> Unit,
    private val onPage: (Int) -> Unit,
    private val onError: (Int, Throwable) -> Unit,
) {
    val pageCount = source.pageCount

    private val _position = MutableStateFlow(StudyPosition(startPage, 0))
    val position: StateFlow<StudyPosition> = _position.asStateFlow()

    private val _pages = MutableStateFlow<Map<Int, StudyPage>>(emptyMap())
    val pages: StateFlow<Map<Int, StudyPage>> = _pages.asStateFlow()

    /** Bulles dont l'analyse a échoué (page, indice) : signalé une fois, pas réessayé en boucle. */
    private val failed = mutableSetOf<Pair<Int, Int>>()
    private var job: Job? = null

    init {
        prepare()
    }

    fun close() {
        job?.cancel()
    }

    val hasNext: Boolean
        get() = _position.value.let { p -> p.page < pageCount - 1 || _pages.value[p.page]?.let { p.panelIn(it) < it.panels.lastIndex } == true }

    val hasPrevious: Boolean
        get() = _position.value.let { p -> p.page > 0 || _pages.value[p.page]?.let { p.panelIn(it) > 0 } == true }

    fun next() {
        val p = _position.value
        val page = _pages.value[p.page]
        when {
            page != null && p.panelIn(page) < page.panels.lastIndex -> moveTo(StudyPosition(p.page, p.panelIn(page) + 1))
            p.page < pageCount - 1 -> moveTo(StudyPosition(p.page + 1, 0))
        }
    }

    fun previous() {
        val p = _position.value
        val page = _pages.value[p.page]
        when {
            page != null && p.panelIn(page) > 0 -> moveTo(StudyPosition(p.page, p.panelIn(page) - 1))
            p.page > 0 -> moveTo(StudyPosition(p.page - 1, Int.MAX_VALUE))
        }
    }

    private fun moveTo(position: StudyPosition) {
        val turned = position.page != _position.value.page
        _position.value = position
        if (turned) onPage(position.page)
        prepare()
    }

    private fun prepare() {
        if (job?.isActive != true) job = scope.launch { while (step()) { /* une étape à la fois, la plus utile d'abord */ } }
    }

    /** Fait le prochain travail utile ; faux s'il n'y en a plus. */
    private suspend fun step(): Boolean {
        val at = _position.value
        // Une image pèse ~18 Mo : seules les pages voisines la gardent
        _pages.update { pages -> pages.mapValues { (n, p) -> if (abs(n - at.page) > 1 && p.bitmap != null) p.copy(bitmap = null) else p } }
        for (n in listOf(at.page, at.page + 1, at.page - 1)) {
            if (n !in 0 until pageCount) continue
            val page = _pages.value[n]
            if (page == null || page.bitmap == null && !page.unreadable) {
                load(n, page)
                return true
            }
            val start = if (n == at.page) at.panelIn(page) else 0
            val order = page.panels.indices.sortedBy { (it - start).mod(page.panels.size) }.flatMap { page.panels[it].texts }
            val bubble = order.firstOrNull { n to it !in failed && needsWork(page.bubbles[it]) } ?: continue
            read(n, page.bitmap ?: continue, bubble)
            return true
        }
        return false
    }

    private fun needsWork(s: Selection) =
        s.text is BubbleText.Reading || s.text is BubbleText.Done && s.breakdown == null

    private suspend fun load(n: Int, before: StudyPage?) {
        val page = try {
            val bitmap = source.load(n)
            // Page déjà étudiée, dont l'image avait été libérée
            before?.copy(bitmap = bitmap) ?: run {
                val detections = known(n) ?: engine.detect(bitmap).also { onDetected(n, it) }
                val panels = withContext(Dispatchers.Default) { PanelDetector.detect(bitmap.toRgbImage().toGray(), detections.map { it.box }) }
                StudyPage(bitmap, panels, detections.map { Selection(n, it, BubbleText.Reading) })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("PanelStudy", "Page ${n + 1} illisible", e)
            StudyPage(null, emptyList(), emptyList(), unreadable = true)
        }
        _pages.update { it + (n to page) }
    }

    private suspend fun read(n: Int, bitmap: Bitmap, index: Int) {
        val bubble = _pages.value[n]!!.bubbles[index]
        val text = bubble.text as? BubbleText.Done ?: try {
            BubbleText.Done(engine.recognize(bitmap, bubble.detection))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            BubbleText.Failed(e.message ?: e.toString())
        }
        update(n, index) { it.copy(text = text) }
        if (text !is BubbleText.Done) return
        try {
            analysis.analyze(text.text) { change -> update(n, index, change) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failed += n to index
            onError(R.string.error_lookup, e)
        }
    }

    private fun update(n: Int, index: Int, change: (Selection) -> Selection) = _pages.update { pages ->
        val page = pages[n] ?: return@update pages
        pages + (n to page.copy(bubbles = page.bubbles.mapIndexed { i, s -> if (i == index) change(s) else s }))
    }

    /** Mot touché dans la bulle [index] de la page affichée : ouvre sa fiche, ou la referme. */
    fun selectWord(index: Int, word: Int) {
        val n = _position.value.page
        val bubble = _pages.value[n]?.bubbles?.getOrNull(index) ?: return
        val words = bubble.analysis ?: return
        if (bubble.word == word) return update(n, index) { it.copy(word = null, wordInfo = null) }
        update(n, index) { it.copy(word = word, wordInfo = null) }
        scope.launch {
            val info = try {
                analysis.lookupWord(words, word)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return@launch onError(R.string.error_lookup, e)
            }
            update(n, index) { if (it.analysis == words && it.word == word) it.copy(wordInfo = info) else it }
        }
    }

    fun translate(index: Int, lang: Lang) {
        val n = _position.value.page
        val bubble = _pages.value[n]?.bubbles?.getOrNull(index) ?: return
        val text = (bubble.text as? BubbleText.Done)?.text ?: return
        if (bubble.translation is BubbleText.Reading || bubble.translation is BubbleText.Done) return
        update(n, index) { it.copy(translation = BubbleText.Reading) }
        scope.launch {
            val result = translate(text, lang)
            update(n, index) { it.copy(translation = result) }
        }
    }

    /** Nom de personnage retenu ou oublié : redécoupe toutes les bulles où il figure. */
    fun nameChanged(name: String) {
        _pages.update { pages ->
            pages.mapValues { (_, page) ->
                page.copy(bubbles = page.bubbles.map { s ->
                    if ((s.text as? BubbleText.Done)?.text?.contains(name) != true) s
                    else s.copy(analysis = null, word = null, wordInfo = null, readings = emptyMap(), breakdown = null)
                })
            }
        }
        // L'analyse en cours a pu commencer avec les anciens noms : on la reprend
        job?.cancel()
        job = null
        prepare()
    }
}
