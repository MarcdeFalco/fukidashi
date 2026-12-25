package dev.marc.japanesehelper

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.marc.japanesehelper.core.Detection
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.GrammarPoint
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Kana
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.archive.ArchiveException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

/** Texte de la bulle sélectionnée. */
sealed interface BubbleText {
    data object Reading : BubbleText
    data class Done(val text: String) : BubbleText
    data class Failed(val message: String) : BubbleText
}

/** Résultats du dictionnaire pour une forme cherchée. */
data class LookupResult(val key: String, val entries: List<DictEntry>)

/** Fiche d'un mot : résultats par forme (la plus pertinente d'abord) et ses kanji. */
data class WordInfo(val results: List<LookupResult>, val kanji: List<KanjiInfo>)

/**
 * Bulle sélectionnée : texte reconnu, analyse (mots, grammaire), et ce que l'on étudie
 * dedans ([word] : indice du mot touché, [grammar] : point de grammaire mis en évidence).
 */
data class Selection(
    val page: Int,
    val detection: Detection,
    val text: BubbleText,
    val analysis: Analysis? = null,
    val word: Int? = null,
    val wordInfo: WordInfo? = null,
    val grammar: GrammarPoint? = null,
    /** Lectures corrigées par JMdict (indice du mot -> lecture), Kuromoji se trompant parfois. */
    val readings: Map<Int, String> = emptyMap(),
    /** Phrase découpée en mots et tournures, avec leur sens ; null tant que le dictionnaire est consulté. */
    val breakdown: Breakdown? = null,
    /** Traduction DeepL, demandée à la main (versions debug et essai seulement). */
    val translation: BubbleText? = null,
)

class ReaderViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = OcrEngine(app)
    val deepL = DeepL(app)

    /** Dictionnaire, ouvert en arrière-plan au démarrage (copie de ~60 Mo la 1re fois). */
    private val dictionary = viewModelScope.async(Dispatchers.IO) { Dictionary.shared(app) }

    private val names = CharacterNames.shared(app)
    val characterNames: StateFlow<Set<String>> = names.all

    private val _source = MutableStateFlow<PageSource?>(null)
    val source: StateFlow<PageSource?> = _source.asStateFlow()

    /** Archives récentes et page où reprendre. */
    private val library = Library(app)
    val recents: StateFlow<List<RecentArchive>> = library.recents

    private val _opening = MutableStateFlow(false)
    /** Fichier en cours d'ouverture (copie d'une archive venue d'un stockage en ligne). */
    val opening: StateFlow<Boolean> = _opening.asStateFlow()

    /** Page à afficher à l'ouverture de [source]. */
    var startPage = 0
        private set

    private var archive: RecentArchive? = null

    /** Fini avant toute ouverture, pour ne pas effacer la copie d'une archive qui s'ouvre. */
    private val cleanup = viewModelScope.launch(Dispatchers.IO) { ArchiveSource.clearCopies(app) }
    private var openJob: Job? = null

    private val _modelsReady = MutableStateFlow(false)
    val modelsReady: StateFlow<Boolean> = _modelsReady.asStateFlow()

    /** Étape de chargement en cours (texte en ressource), affichée tant que les modèles ne sont pas prêts. */
    private val _loadingStatus = MutableStateFlow(R.string.status_preparing)
    val loadingStatus: StateFlow<Int> = _loadingStatus.asStateFlow()

    /** Zones détectées par page (absente = pas encore analysée). */
    private val _detections = MutableStateFlow<Map<Int, List<Detection>>>(emptyMap())
    val detections: StateFlow<Map<Int, List<Detection>>> = _detections.asStateFlow()

    private val _selection = MutableStateFlow<Selection?>(null)
    val selection: StateFlow<Selection?> = _selection.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _cameraOpen = MutableStateFlow(false)
    val cameraOpen: StateFlow<Boolean> = _cameraOpen.asStateFlow()

    /** Page à afficher après un changement de source (nouvelle photo). */
    private val _jumpTo = MutableStateFlow<Int?>(null)
    val jumpTo: StateFlow<Int?> = _jumpTo.asStateFlow()

    /** Dossier des photos de la séance en cours. */
    val capturesDir = java.io.File(app.cacheDir, "captures")

    /**
     * Pages chargées en attente de détection, traitées une à une : la page affichée d'abord,
     * puis la suivante. Sur un processeur lent (6 s par page), la page affichée n'attend pas
     * ses voisines, et la suivante est prête quand on tourne la page.
     */
    private val pending = mutableMapOf<Int, Bitmap>()
    private var detecting: Int? = null
    private var detectJob: Job? = null
    private var currentPage = 0
    private var ocrJob: Job? = null

    init {
        // Analyseur japonais : ~1 s de chargement, fait d'avance
        viewModelScope.launch(Dispatchers.Default) { JapaneseAnalyzer.warmUp() }
        // Chargement anticipé : la copie et l'initialisation prennent quelques secondes
        viewModelScope.launch {
            runCatching { engine.load { _loadingStatus.value = it } }
                .onSuccess { _modelsReady.value = true }
                .onFailure {
                    _loadingStatus.value = R.string.status_unavailable
                    report(R.string.error_models, it)
                }
        }
    }

    fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        // Une seule ouverture à la fois : la dernière demandée
        openJob?.cancel()
        openJob = viewModelScope.launch {
            _opening.value = true
            try {
                cleanup.join()
                val newSource = PageSource.open(getApplication(), uris)
                _source.value?.close()
                resetDetections()
                clearSelection()
                archive = (newSource as? ArchiveSource)?.let { library.opened(it.name, it.size, it.uri, it.pageCount) }
                startPage = archive?.page ?: 0
                currentPage = startPage
                _cameraOpen.value = false
                _source.value = newSource
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                report(R.string.error_open, e)
            } finally {
                if (isActive) _opening.value = false
            }
        }
    }

    fun open(recent: RecentArchive) {
        recent.uri?.let { open(listOf(Uri.parse(it))) }
    }

    fun forget(recent: RecentArchive) = library.remove(recent)

    fun openCamera() {
        _cameraOpen.value = true
    }

    fun closeCamera() {
        _cameraOpen.value = false
    }

    /** Nouvelle photo : ajoutée à la séance en cours, ou début d'une nouvelle séance. */
    fun onPhotoCaptured(file: java.io.File) {
        val current = _source.value as? CapturedPages
        val files = if (current != null) {
            current.files + file
        } else {
            // Nouvelle séance : on oublie les photos précédentes
            capturesDir.listFiles()?.filter { it != file }?.forEach { it.delete() }
            _source.value?.close()
            archive = null
            startPage = 0
            resetDetections()
            listOf(file)
        }
        _selection.value = null
        _source.value = CapturedPages(files)
        _jumpTo.value = files.lastIndex
        _cameraOpen.value = false
    }

    fun jumpDone() {
        _jumpTo.value = null
    }

    fun close() {
        _source.value?.close()
        _source.value = null
        archive = null
        _selection.value = null
    }

    /** Page affichée : sa détection passe avant celle des autres pages. */
    fun setCurrentPage(page: Int) {
        currentPage = page
        archive?.let { library.setPage(it, page) }
    }

    /** Demande la détection d'une page chargée, une seule fois. */
    fun detect(page: Int, bitmap: Bitmap) {
        if (page in _detections.value || page == detecting) return
        pending[page] = bitmap
        if (detectJob?.isActive != true) detectJob = viewModelScope.launch { detectPending() }
    }

    private suspend fun detectPending() {
        while (true) {
            // Page affichée, puis la suivante, puis les autres de la plus proche à la plus lointaine
            val page = pending.keys.minByOrNull { p ->
                when (p - currentPage) {
                    0 -> 0
                    1 -> 1
                    else -> 1 + kotlin.math.abs(p - currentPage)
                }
            } ?: return
            val ahead = page != currentPage
            // Une page d'avance passe après la lecture de bulle en cours
            if (ahead) ocrJob?.join()
            val bitmap = pending.remove(page) ?: continue
            detecting = page
            runCatching { engine.detect(bitmap, interruptible = ahead) }
                .onSuccess { dets -> _detections.update { it + (page to dets) } }
                .onFailure {
                    when (it) {
                        is kotlinx.coroutines.CancellationException -> throw it
                        // Interrompue par une lecture de bulle : reprise ensuite
                        is OcrEngine.Interrupted -> pending.putIfAbsent(page, bitmap)
                        else -> report(R.string.error_detect, it)
                    }
                }
            detecting = null
        }
    }

    private fun resetDetections() {
        detectJob?.cancel()
        pending.clear()
        detecting = null
        _detections.value = emptyMap()
    }

    fun read(page: Int, bitmap: Bitmap, detection: Detection) {
        ocrJob?.cancel()
        _selection.value = Selection(page, detection, BubbleText.Reading)
        ocrJob = viewModelScope.launch {
            val text = runCatching { engine.recognize(bitmap, detection) }
                .fold({ BubbleText.Done(it) }, { BubbleText.Failed(it.message ?: it.toString()) })
            _selection.update { if (it?.detection == detection) it.copy(text = text) else it }
            if (text is BubbleText.Done) analyze(detection, text.text)
        }
    }

    /** Découpe le texte lu, puis complète avec le dictionnaire. */
    private suspend fun analyze(detection: Detection, text: String) {
        val analysis = withContext(Dispatchers.Default) { JapaneseAnalyzer.analyze(text, names.all.value) }
        _selection.update { if (it?.detection == detection) it.copy(analysis = analysis) else it }
        val readings = runCatching { withContext(Dispatchers.IO) { dictionary.await().readings(analysis) } }.getOrDefault(emptyMap())
        _selection.update { if (it?.analysis == analysis) it.copy(readings = readings) else it }
        runCatching { withContext(Dispatchers.IO) { Breakdown.of(analysis, dictionary.await(), readings) } }
            .onSuccess { b -> _selection.update { if (it?.analysis == analysis) it.copy(breakdown = b) else it } }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else report(R.string.error_lookup, it) }
    }

    /** Retient [name] comme nom de personnage, ou l'oublie, et redécoupe la bulle ouverte. */
    fun setName(name: String, known: Boolean) {
        runCatching { if (known) names.add(name) else names.remove(name) }.onFailure { return report(R.string.error_names, it) }
        val sel = _selection.value ?: return
        val text = (sel.text as? BubbleText.Done)?.text ?: return
        ocrJob?.cancel()
        // Les mots changent de place : rien ne reste sélectionné
        _selection.value = sel.copy(analysis = null, word = null, wordInfo = null, grammar = null, readings = emptyMap(), breakdown = null)
        ocrJob = viewModelScope.launch { analyze(sel.detection, text) }
    }

    /** Mot touché dans la phrase : recherche dans le dictionnaire. Re-toucher le désélectionne. */
    fun selectWord(index: Int) {
        val sel = _selection.value ?: return
        val analysis = sel.analysis ?: return
        if (sel.word == index) {
            _selection.value = sel.copy(word = null, wordInfo = null)
            return
        }
        _selection.value = sel.copy(word = index, wordInfo = null, grammar = null)
        viewModelScope.launch {
            val info = runCatching { lookupWord(analysis, index) }
                .onFailure { report(R.string.error_lookup, it) }.getOrNull() ?: return@launch
            _selection.update { if (it?.analysis == analysis && it.word == index) it.copy(wordInfo = info) else it }
        }
    }

    private suspend fun lookupWord(analysis: Analysis, index: Int): WordInfo = withContext(Dispatchers.IO) {
        val dict = dictionary.await()
        val word = analysis.words[index]
        val hits = analysis.lookupKeys(index)
            .map { LookupResult(it, dict.lookup(it)) }
            .filter { it.entries.isNotEmpty() }
        // Autres découpages utiles seulement pour un nom composé (中尊寺金色堂 -> 中尊寺) ;
        // pour un verbe conjugué, 備え (nom) à côté de 備える n'apporterait que de la confusion
        val compound = hits.firstOrNull()?.key?.let { it.length > word.surface.length && it != word.lemma } == true
        val results = if (compound) hits else hits.take(1)
        // Kanji de la forme trouvée (ou du mot tel qu'écrit)
        val written = results.firstOrNull()?.let { r -> r.entries.first().kanji.firstOrNull { Kana.hasKanji(it) } ?: r.key }
            ?: analysis.words[index].surface
        val kanji = written.filter(Kana::isKanji).toSet().mapNotNull { dict.kanji(it.toString()) }
        WordInfo(results, kanji)
    }

    /** Traduit la bulle sélectionnée (DeepL), dans la langue des explications. */
    fun translate(lang: Lang) {
        val sel = _selection.value ?: return
        val text = (sel.text as? BubbleText.Done)?.text ?: return
        if (sel.translation is BubbleText.Reading || sel.translation is BubbleText.Done) return
        _selection.value = sel.copy(translation = BubbleText.Reading)
        viewModelScope.launch {
            val result = runCatching { deepL.translate(text, lang) }
                .fold({ BubbleText.Done(it) }, { BubbleText.Failed(explainTranslation(it)) })
            _selection.update { if (it?.detection == sel.detection) it.copy(translation = result) else it }
        }
    }

    private fun explainTranslation(t: Throwable): String {
        val reason = when {
            t is DeepLException && t.code == 403 -> R.string.deepl_error_key
            t is DeepLException && t.code == 456 -> R.string.deepl_error_quota
            t is java.io.IOException -> R.string.deepl_error_network
            else -> return t.message ?: t.toString()
        }
        return getApplication<Application>().getString(reason)
    }

    /** Point de grammaire touché : mis en évidence dans la phrase (re-toucher l'enlève). */
    fun selectGrammar(point: GrammarPoint) {
        _selection.update { it?.copy(grammar = if (it.grammar == point) null else point) }
    }

    /** Libellé d'un code JMdict (natures, registres) dans la langue [lang]. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun tagLabel(code: String, lang: Lang): String =
        if (dictionary.isCompleted) runCatching { dictionary.getCompleted().tagLabel(code, lang) }.getOrDefault(code) else code

    fun clearSelection() {
        ocrJob?.cancel()
        _selection.value = null
    }

    fun dismissError() {
        _error.value = null
    }

    private fun report(what: Int, t: Throwable) {
        val app = getApplication<Application>()
        Log.e("ReaderViewModel", app.getString(what), t)
        _error.value = app.getString(R.string.error_format, app.getString(what), explain(t))
    }

    private fun explain(t: Throwable): String {
        val reason = when (t) {
            is ArchiveException -> when (t.reason) {
                ArchiveException.Reason.RAR -> R.string.error_archive_rar
                ArchiveException.Reason.SEVEN_ZIP -> R.string.error_archive_7z
                ArchiveException.Reason.NOT_ZIP, ArchiveException.Reason.DAMAGED -> R.string.error_archive_damaged
                ArchiveException.Reason.ENCRYPTED -> R.string.error_archive_encrypted
                ArchiveException.Reason.UNSUPPORTED -> R.string.error_archive_compression
                ArchiveException.Reason.NO_IMAGES -> R.string.error_archive_empty
            }
            is FileNotFoundException, is SecurityException -> R.string.error_file_missing
            else -> return t.message ?: t.toString()
        }
        return getApplication<Application>().getString(reason)
    }

    override fun onCleared() {
        _source.value?.close()
    }
}
