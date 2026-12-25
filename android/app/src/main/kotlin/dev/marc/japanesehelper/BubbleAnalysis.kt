package dev.marc.japanesehelper

import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.JapaneseAnalyzer
import dev.marc.japanesehelper.core.text.Kana
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Analyse du texte d'une bulle, commune à la lecture de la page et à l'étude case par case. */
class BubbleAnalysis(private val dictionary: Deferred<Dictionary>, private val names: CharacterNames) {
    /**
     * Découpe [text], puis complète avec le dictionnaire. Chaque étape est donnée à [update] dès
     * qu'elle est prête. Lève l'erreur du dictionnaire, le découpage restant acquis.
     */
    suspend fun analyze(text: String, update: ((Selection) -> Selection) -> Unit) {
        val analysis = withContext(Dispatchers.Default) { JapaneseAnalyzer.analyze(text, names.all.value) }
        update { it.copy(analysis = analysis) }
        val readings = runCatching { withContext(Dispatchers.IO) { dictionary.await().readings(analysis) } }.getOrDefault(emptyMap())
        update { if (it.analysis == analysis) it.copy(readings = readings) else it }
        val breakdown = withContext(Dispatchers.IO) { Breakdown.of(analysis, dictionary.await(), readings) }
        update { if (it.analysis == analysis) it.copy(breakdown = breakdown) else it }
    }

    suspend fun lookupWord(analysis: Analysis, index: Int): WordInfo = withContext(Dispatchers.IO) {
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
}
