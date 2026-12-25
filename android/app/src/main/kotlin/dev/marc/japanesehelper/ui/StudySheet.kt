package dev.marc.japanesehelper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marc.japanesehelper.BubbleText
import dev.marc.japanesehelper.EInk
import dev.marc.japanesehelper.KanjiInfo
import dev.marc.japanesehelper.Selection
import dev.marc.japanesehelper.WordInfo
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.Furigana
import dev.marc.japanesehelper.core.text.GrammarPoint
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.Sense
import dev.marc.japanesehelper.core.text.text
import androidx.compose.ui.res.stringResource
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.contentLang
import dev.marc.japanesehelper.core.text.Kana
import dev.marc.japanesehelper.core.text.Ruby
import dev.marc.japanesehelper.core.text.Word
import dev.marc.japanesehelper.core.text.WordKind

/** Couleur d'un mot selon sa nature, pour lire la structure de la phrase d'un coup d'œil. */
@Composable
internal fun kindColor(kind: WordKind): Color {
    val dark = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue < 1.5f }
    return when (kind) {
        WordKind.VERB -> if (dark) Color(0xFF82B1FF) else Color(0xFF1565C0)
        WordKind.I_ADJECTIVE, WordKind.NA_ADJECTIVE -> if (dark) Color(0xFF81C784) else Color(0xFF2E7D32)
        WordKind.PARTICLE -> if (dark) Color(0xFFFFB74D) else Color(0xFFE65100)
        WordKind.COPULA -> if (dark) Color(0xFFBDBDBD) else Color(0xFF616161)
        WordKind.PROPER_NOUN -> if (dark) Color(0xFFCE93D8) else Color(0xFF7B1FA2)
        WordKind.ADVERB -> if (dark) Color(0xFF4DD0E1) else Color(0xFF00838F)
        else -> MaterialTheme.colorScheme.onSurface
    }
}

private const val TAB_SENTENCE = 0
private const val TAB_WORD = 1
private const val TAB_GRAMMAR = 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudySheet(
    selection: Selection,
    onWord: (Int) -> Unit,
    onGrammar: (GrammarPoint) -> Unit,
    tagLabel: (String, Lang) -> String,
    onDismiss: () -> Unit,
    /** Traduction DeepL de la bulle ; null dans les versions sans clé. */
    onTranslate: ((Lang) -> Unit)? = null,
    /** Furigana affichés d'office ; sinon masqués, révélés mot par mot. */
    furigana: Boolean = true,
    onFurigana: (Boolean) -> Unit = {},
    /** Lectures de kanji déjà sues, masquées même quand les furigana sont affichés. */
    knownReadings: Set<Ruby> = emptySet(),
    /** Entrées déjà dans « Mes mots ». */
    learned: Set<Long> = emptySet(),
    /** Ajoute une entrée à « Mes mots », avec la forme sous laquelle elle a été trouvée. */
    onLearn: (DictEntry, String) -> Unit = { _, _ -> },
    /** Noms de personnages retenus ; [onName] en ajoute (true) ou en oublie un (false). */
    names: Set<String> = emptySet(),
    onName: (String, Boolean) -> Unit = { _, _ -> },
) {
    val lang = contentLang()
    val label: (String) -> String = { tagLabel(it, lang) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    // Mots dont on a demandé la lecture dans cette bulle
    var revealed by remember(selection.analysis) { mutableStateOf(emptySet<Int>()) }
    // Types de phrase : à deviner d'abord, bulle après bulle
    var typesShown by remember(selection.analysis) { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(TAB_SENTENCE) }
    val clipboard = LocalClipboardManager.current
    // Un mot touché ouvre sa fiche ; touché de nouveau, on revient à la phrase
    val openWord: (Int) -> Unit = { i ->
        tab = if (selection.word == i && tab == TAB_WORD) TAB_SENTENCE else TAB_WORD
        if (selection.word != i || tab == TAB_SENTENCE) onWord(i)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        // E-ink : pas de voile gris sur la page
        scrimColor = if (EInk.isEInk) Color.Transparent else BottomSheetDefaults.ScrimColor,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
            when (val text = selection.text) {
                BubbleText.Reading -> Loading(stringResource(R.string.study_reading))
                is BubbleText.Failed -> Text(stringResource(R.string.study_error, text.message), color = MaterialTheme.colorScheme.error)
                is BubbleText.Done -> {
                    val analysis = selection.analysis
                    val hidden = hiddenWords(selection, revealed, furigana, knownReadings)
                    if (analysis == null) {
                        Text(text.text, fontSize = 24.sp)
                        Loading(stringResource(R.string.study_analyzing))
                    } else {
                        val highlight = analysis.grammar.filter { it.point == selection.grammar }.map { it.first..it.last } +
                            if (typesShown && tab == TAB_SENTENCE) analysis.sentences.flatMap { it.clues } else emptyList()
                        // Lecture masquée : un premier toucher la montre, le suivant ouvre la fiche du mot
                        Sentence(analysis, selection.readings, selection.word, highlight, hidden) { i ->
                            revealed = revealed + i
                            if (i !in hidden) openWord(i)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = furigana, onClick = { onFurigana(!furigana) }, label = { Text(stringResource(R.string.study_furigana)) })
                        Spacer(Modifier.width(8.dp))
                        if (onTranslate != null && selection.translation == null) {
                            TextButton(onClick = { onTranslate(lang) }) { Text(stringResource(R.string.study_translate)) }
                        }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(text.text)) }) { Text(stringResource(R.string.study_copy)) }
                    }
                    when (val t = selection.translation) {
                        null -> {}
                        BubbleText.Reading -> Loading(stringResource(R.string.study_translating))
                        is BubbleText.Done -> Text(t.text, fontSize = 18.sp, fontStyle = FontStyle.Italic, modifier = Modifier.padding(bottom = 8.dp))
                        is BubbleText.Failed -> Text(stringResource(R.string.study_error, t.message), color = MaterialTheme.colorScheme.error)
                    }
                    if (analysis != null) {
                        TabRow(selectedTabIndex = tab) {
                            Tab(selected = tab == TAB_SENTENCE, onClick = { tab = TAB_SENTENCE }, text = { Text(stringResource(R.string.study_tab_sentence)) })
                            Tab(selected = tab == TAB_WORD, onClick = { tab = TAB_WORD }, text = { Text(stringResource(R.string.study_tab_word)) })
                            Tab(selected = tab == TAB_GRAMMAR, onClick = { tab = TAB_GRAMMAR }, text = { Text(stringResource(R.string.study_tab_grammar, analysis.grammar.distinctBy { it.point }.size)) })
                        }
                        // Seul le contenu de l'onglet défile : la phrase reste visible
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            Spacer(Modifier.height(12.dp))
                            when (tab) {
                                TAB_SENTENCE -> SentenceTab(analysis, selection.breakdown, selection.readings, hidden, lang, typesShown, { typesShown = !typesShown }, openWord)
                                TAB_WORD -> {
                                    WordTab(analysis, hidden.isNotEmpty(), selection.word, selection.wordInfo, selection.readings, lang, label, learned, onLearn)
                                    selection.word?.let { i ->
                                        CharacterName(analysis, i, names) { name, known ->
                                            tab = TAB_SENTENCE
                                            onName(name, known)
                                        }
                                    }
                                }
                                else -> GrammarTab(analysis, selection.grammar, lang, onGrammar)
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Mots dont la lecture est masquée : ni touchés, ni déjà révélés. */
internal fun hiddenWords(selection: Selection, revealed: Set<Int>, furigana: Boolean, knownReadings: Set<Ruby>): Set<Int> {
    val analysis = selection.analysis ?: return emptySet()
    return analysis.words.indices.filter { i ->
        val kanji = Furigana.kanjiReadings(rubyOf(analysis, selection.readings, i))
        kanji.isNotEmpty() && i != selection.word && i !in revealed && (!furigana || knownReadings.containsAll(kanji))
    }.toSet()
}

@Composable
internal fun Loading(label: String) {
    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

/**
 * Nom de personnage que l'analyse ne connaît pas. S'il est déjà repéré, un toucher le retient ; sinon
 * on montre ses caractères dans la bulle, car un nom haché (よ + つば) déborde du mot touché.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CharacterName(analysis: Analysis, index: Int, names: Set<String>, onName: (String, Boolean) -> Unit) {
    val word = analysis.words[index]
    var choosing by remember(analysis, index) { mutableStateOf(false) }
    val found = word.name
    Spacer(Modifier.height(8.dp))
    when (found) {
        null -> TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.name_question)) }
        in names -> TextButton(onClick = { onName(found, false) }) { Text(stringResource(R.string.name_forget, found)) }
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onName(found, true) }) { Text(stringResource(R.string.name_keep, found)) }
            TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.name_other)) }
        }
    }
    if (!choosing) return
    val start = analysis.words.take(index).sumOf { it.surface.length }
    var range by remember { mutableStateOf(start until start + word.surface.length) }
    // Premier toucher : début du nom ; second : fin
    var first by remember { mutableStateOf<Int?>(null) }
    val name = analysis.text.substring(range).trim()
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.name_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.name_hint))
                FlowRow(Modifier.padding(top = 12.dp)) {
                    analysis.text.forEachIndexed { i, c ->
                        Text(
                            c.toString(), fontSize = 28.sp,
                            modifier = Modifier
                                .background(if (i in range) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable(enabled = c.isLetter()) {
                                    val f = first
                                    range = if (f == null) i..i else minOf(f, i)..maxOf(f, i)
                                    first = if (f == null) i else null
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.length in 2..12 && name.all { it.isLetter() }, onClick = { choosing = false; onName(name, true) }) {
                Text(stringResource(R.string.name_keep, name))
            }
        },
        dismissButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.name_cancel)) } },
    )
}

/** Lecture du mot [i], corrigée par JMdict au besoin ; des points si elle est masquée. */
internal fun rubyOf(analysis: Analysis, readings: Map<Int, String>, i: Int, hidden: Boolean = false): List<Ruby> =
    analysis.words[i].let { w -> readings[i]?.let { Furigana.align(w.surface, it) } ?: w.furigana }
        .map { if (hidden && it.reading != null) it.copy(reading = "・".repeat(it.text.length)) else it }

/** La phrase, mot par mot, avec furigana ; chaque mot se touche. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sentence(
    analysis: Analysis,
    readings: Map<Int, String>,
    selected: Int?,
    highlight: List<IntRange>,
    hidden: Set<Int>,
    onWord: (Int) -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        analysis.words.forEachIndexed { i, word ->
            val inGrammar = highlight.any { word.lastToken >= it.first && word.firstToken <= it.last }
            val bg = when {
                i == selected -> MaterialTheme.colorScheme.primaryContainer
                inGrammar -> Color(0x66FFEB3B)
                else -> Color.Transparent
            }
            Box(
                Modifier
                    .padding(horizontal = 1.dp)
                    .background(bg, RoundedCornerShape(6.dp))
                    .then(if (word.isClickable) Modifier.clickable { onWord(i) } else Modifier)
                    .padding(horizontal = 2.dp),
            ) {
                RubyText(rubyOf(analysis, readings, i, i in hidden), kindColor(word.kind), 26.sp)
            }
        }
    }
}

/** Texte avec lecture au-dessus des kanji ; une ligne de lecture vide garde l'alignement. */
@Composable
internal fun RubyText(parts: List<Ruby>, color: Color, size: TextUnit) {
    Row(verticalAlignment = Alignment.Bottom) {
        parts.forEach { part ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    part.reading.orEmpty(),
                    fontSize = size * 0.42f,
                    lineHeight = size * 0.5f,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(part.text, fontSize = size, lineHeight = size * 1.2f, color = color)
            }
        }
    }
}

// ---------------- Onglet « Mot » ----------------

@Composable
internal fun WordTab(
    analysis: Analysis,
    anyHidden: Boolean,
    index: Int?,
    info: WordInfo?,
    readings: Map<Int, String>,
    lang: Lang,
    tagLabel: (String) -> String,
    learned: Set<Long>,
    onLearn: (DictEntry, String) -> Unit,
) {
    if (index == null) {
        Text(stringResource(if (anyHidden) R.string.study_hidden_hint else R.string.study_word_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Legend(lang)
        return
    }
    val word = analysis.words[index]
    WordHeader(word, info, readings[index], lang)
    Inflection(word, lang)
    when {
        info == null -> Loading(stringResource(R.string.study_looking_up))
        info.results.isEmpty() -> Text(stringResource(R.string.study_no_entry), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> Definitions(info, lang, tagLabel, learned, onLearn)
    }
    info?.kanji?.takeIf { it.isNotEmpty() }?.let { KanjiSection(it, lang) }
}

@Composable
private fun WordHeader(word: Word, info: WordInfo?, corrected: String?, lang: Lang) {
    val entry = info?.results?.firstOrNull()?.entries?.firstOrNull()
    // Lecture : corrigée par JMdict, sinon celle de Kuromoji, sinon celle du dictionnaire
    val parts = if (corrected != null) {
        Furigana.align(word.surface, corrected)
    } else if (word.reading == null && entry != null && Kana.hasKanji(word.surface)) {
        Furigana.align(word.surface, entry.kana.firstOrNull())
    } else {
        word.furigana
    }
    Row(verticalAlignment = Alignment.Bottom) {
        SelectionContainer { RubyText(parts, kindColor(word.kind), 34.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.padding(bottom = 6.dp)) {
            Text(word.kind.label(lang), style = MaterialTheme.typography.labelLarge, color = kindColor(word.kind))
            if (word.lemma != word.surface) {
                Text(stringResource(R.string.study_base_form, word.lemma), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Décomposition : 寄せた = 寄せる + た (passé). */
@Composable
private fun Inflection(word: Word, lang: Lang) {
    val steps = word.inflection
    if (steps.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "${word.surface} = ${word.lemma} + " + steps.joinToString(" + ") { it.label },
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            val sep = if (lang == Lang.FR) " : " else ": "
            steps.forEach { Text("• ${it.label}$sep${it.meaning(lang)}", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Definitions(
    info: WordInfo,
    lang: Lang,
    tagLabel: (String) -> String,
    learned: Set<Long>,
    onLearn: (DictEntry, String) -> Unit,
) {
    info.results.forEachIndexed { r, result ->
        if (r > 0) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.study_other_split, result.key), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        result.entries.take(if (r == 0) 3 else 1).forEach { entry ->
            EntryCard(entry, lang, tagLabel) {
                if (entry.id in learned) {
                    Text(stringResource(R.string.study_learned), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    TextButton(onClick = { onLearn(entry, result.key) }) { Text(stringResource(R.string.study_learn)) }
                }
            }
        }
    }
}

/** Une entrée du dictionnaire ; [action] : bouton au bout de la ligne de titre. */
@Composable
internal fun EntryCard(entry: DictEntry, lang: Lang, tagLabel: (String) -> String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val written = (entry.kanji.take(2) + entry.kana.take(2)).distinct().joinToString(" ・ ")
            Text(written, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
            if (entry.common) {
                Spacer(Modifier.width(8.dp))
                Badge(stringResource(R.string.study_common), MaterialTheme.colorScheme.tertiaryContainer)
            }
            Spacer(Modifier.width(8.dp))
            action()
        }
        // Définitions françaises (JMdict fre) seulement en français ; l'anglais toujours
        if (lang == Lang.FR && entry.sensesFr.isNotEmpty()) {
            SensesList(entry.sensesFr, lang, tagLabel)
            Text(stringResource(R.string.study_in_english), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
        }
        SensesList(entry.senses.take(6), lang, tagLabel)
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun SensesList(senses: List<Sense>, lang: Lang, tagLabel: (String) -> String) {
    // Typographie : espace avant le point-virgule en français seulement
    val sep = if (lang == Lang.FR) " ; " else "; "
    senses.forEachIndexed { i, s ->
        Column(Modifier.padding(top = 4.dp)) {
            val tags = (s.pos + s.misc).map(tagLabel).distinct()
            if (tags.isNotEmpty()) {
                Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("${i + 1}. " + s.glosses.joinToString(sep), style = MaterialTheme.typography.bodyLarge)
            s.info.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun KanjiSection(kanji: List<KanjiInfo>, lang: Lang) {
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.study_kanji), style = MaterialTheme.typography.titleMedium)
    kanji.forEach { k ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(
                k.literal, fontSize = 40.sp, textAlign = TextAlign.Center,
                modifier = Modifier.width(64.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val meanings = if (lang == Lang.FR) k.meaningsFr.ifEmpty { k.meaningsEn } else k.meaningsEn
                Text(meanings.take(6).joinToString(", "), style = MaterialTheme.typography.bodyLarge)
                if (k.onyomi.isNotEmpty()) Text(stringResource(R.string.kanji_on, k.onyomi.joinToString("、")), style = MaterialTheme.typography.bodyMedium)
                if (k.kunyomi.isNotEmpty()) Text(stringResource(R.string.kanji_kun, k.kunyomi.joinToString("、")), style = MaterialTheme.typography.bodyMedium)
                val meta = listOfNotNull(
                    k.jlpt?.let { stringResource(R.string.kanji_jlpt, it) },
                    k.grade?.let { if (it <= 6) stringResource(R.string.kanji_grade, it) else stringResource(R.string.kanji_jouyou) },
                    k.strokes?.let { stringResource(R.string.kanji_strokes, it) },
                )
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(lang: Lang) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(WordKind.NOUN, WordKind.VERB, WordKind.I_ADJECTIVE, WordKind.PARTICLE, WordKind.PROPER_NOUN, WordKind.ADVERB, WordKind.COPULA)
            .forEach {
                val label = if (it == WordKind.I_ADJECTIVE) stringResource(R.string.study_adjective) else it.label(lang)
                Text(label, color = kindColor(it), style = MaterialTheme.typography.labelLarge)
            }
    }
}

// ---------------- Onglet « Grammaire » ----------------

@Composable
private fun GrammarTab(analysis: Analysis, selected: GrammarPoint?, lang: Lang, onGrammar: (GrammarPoint) -> Unit) {
    if (analysis.grammar.isEmpty()) {
        Text(stringResource(R.string.grammar_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(
        stringResource(R.string.grammar_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Un point par fiche, même s'il apparaît plusieurs fois (deux を…)
    analysis.grammar.groupBy { it.point }.forEach { (p, matches) ->
        val text = p.text(lang)
        val excerpts = matches.map { m -> analysis.tokens.subList(m.first, m.last + 1).joinToString("") { it.surface } }.distinct()
        Surface(
            color = if (p == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onGrammar(p) },
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text.pattern, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(text.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Badge(p.level, levelColor(p.level))
                }
                val quoted = excerpts.map { stringResource(R.string.grammar_quote, it) }.joinToString(", ")
                val times = if (matches.size > 1) " " + stringResource(R.string.grammar_times, matches.size) else ""
                Text(
                    stringResource(R.string.grammar_in_bubble, quoted) + times,
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                p.form(lang)?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                Text(text.explanation, style = MaterialTheme.typography.bodyMedium)
                text.exampleJa?.let {
                    Text(stringResource(R.string.grammar_example, "$it ${text.exampleTranslation.orEmpty()}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

private fun levelColor(level: String) = when (level) {
    "N5" -> Color(0xFFC8E6C9)
    "N4" -> Color(0xFFBBDEFB)
    "N3" -> Color(0xFFFFE0B2)
    else -> Color(0xFFF8BBD0)
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        color = Color.Black,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
