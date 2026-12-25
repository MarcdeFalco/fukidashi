package dev.marc.japanesehelper.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.Block
import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.EntrySense
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.SentenceMatch
import dev.marc.japanesehelper.core.text.Word
import dev.marc.japanesehelper.core.text.WordKind
import dev.marc.japanesehelper.core.text.WordReading
import dev.marc.japanesehelper.core.text.text

/**
 * La phrase dans l'ordre de lecture : chaque mot avec son sens et son rôle, les tournures de
 * plusieurs mots dans un cadre. Pas de traduction : de quoi construire le sens soi-même.
 */
@Composable
internal fun SentenceTab(
    analysis: Analysis,
    breakdown: Breakdown?,
    readings: Map<Int, String>,
    hidden: Set<Int>,
    lang: Lang,
    /** Types de phrase révélés ; sinon, au lecteur de les chercher d'abord. */
    typesShown: Boolean,
    onTypes: () -> Unit,
    onWord: (Int) -> Unit,
) {
    if (analysis.sentences.isNotEmpty()) SentenceTypes(analysis, typesShown, lang, onTypes)
    analysis.alternative?.let { UncertainCut(it) }
    if (breakdown == null) {
        Loading(stringResource(R.string.study_looking_up))
        return
    }
    val line: @Composable (Int) -> Unit = { i -> WordLine(analysis, breakdown.words, i, readings, i in hidden, lang) { onWord(i) } }
    Text(stringResource(R.string.sentence_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    breakdown.blocks.forEach { block ->
        if (block.isPhrase) {
            Phrase(analysis, block, hidden, lang, line)
        } else {
            Column(Modifier.padding(vertical = 4.dp)) { block.words.forEach { line(it) } }
            HorizontalDivider()
        }
    }
}

/** Phrase en hiragana que l'on peut couper autrement : l'autre découpage, au lecteur de trancher. */
@Composable
private fun UncertainCut(other: List<Word>) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.cut_uncertain), style = MaterialTheme.typography.bodyMedium)
            Text(other.joinToString(" ") { it.surface }, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * Types de phrase (question, ordre, condition…). Fermé, il invite à chercher ; ouvert, il nomme
 * chaque type avec l'indice qui le signale, surligné dans la phrase, et un autre exemple.
 */
@Composable
private fun SentenceTypes(analysis: Analysis, shown: Boolean, lang: Lang, onClick: () -> Unit) {
    val types = analysis.sentences
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            if (!shown) {
                Text(stringResource(R.string.types_question), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(pluralStringResource(R.plurals.types_find, types.size, types.size), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            types.forEachIndexed { n, m ->
                if (n > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val title = m.type.title(lang)
                Text(if (m.sure) title else stringResource(R.string.types_unsure, title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.types_clue, clueWords(analysis, m).joinToString(" … ")), style = MaterialTheme.typography.labelLarge)
                Text(m.type.clue(lang), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.grammar_example, "${m.type.example} ${m.type.translation(lang)}"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Les mots entiers qui portent l'indice : 帰ろう plutôt que son seul う. */
private fun clueWords(analysis: Analysis, m: SentenceMatch): List<String> =
    m.clues.map { analysis.wordAt(it.first)..analysis.wordAt(it.last) }.distinct()
        .map { analysis.words.slice(it).joinToString("") { w -> w.surface } }

/** Tournure : ce qu'elle veut dire en bloc, puis ses mots. Toucher l'en-tête montre l'explication. */
@Composable
private fun Phrase(analysis: Analysis, block: Block, hidden: Set<Int>, lang: Lang, line: @Composable (Int) -> Unit) {
    var open by remember(block) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Column(Modifier.fillMaxWidth().clickable(enabled = block.grammar.isNotEmpty()) { open = !open }) {
                Text(
                    analysis.words.slice(block.words).joinToString("") { it.surface },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                block.expressionSpans.forEach { (span, e) ->
                    Spacer(Modifier.height(4.dp))
                    // Lecture tue tant que celle d'un de ses mots est masquée
                    val kana = e.meaning.entry.kana.first().takeIf { it != e.key && span.none(hidden::contains) }
                    Text(listOfNotNull(e.key, kana).joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                    Meaning(e.meaning, lang)
                }
                block.grammar.map { it.point }.distinct().forEach { p ->
                    val text = p.text(lang)
                    Spacer(Modifier.height(4.dp))
                    Text("${text.pattern} · ${text.title}", style = MaterialTheme.typography.titleSmall)
                    if (open) {
                        p.form(lang)?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                        Text(text.explanation, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            block.detailed(analysis).forEach {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                line(it)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordLine(
    analysis: Analysis,
    words: List<WordReading>,
    index: Int,
    readings: Map<Int, String>,
    hidden: Boolean,
    lang: Lang,
    onClick: () -> Unit,
) {
    val reading = words[index]
    val word = reading.word
    val colon = if (lang == Lang.FR) " : " else ": "
    if (word.kind == WordKind.PARTICLE || word.kind == WordKind.COPULA) {
        // Mot-outil : une ligne, en retrait sous le mot qu'il accompagne
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(word.surface, fontSize = 20.sp, color = kindColor(word.kind))
            Spacer(Modifier.width(12.dp))
            val role = reading.roles.joinToString(" + ") { it.meaning(lang) }
                .ifEmpty { reading.senses.firstOrNull()?.let { glosses(it, lang) } ?: word.kind.label(lang) }
            Text(role, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.Bottom) {
            RubyText(rubyOf(analysis, readings, index, hidden), kindColor(word.kind), 24.sp)
            val base = if (word.lemma != word.surface && word.kind != WordKind.NOUN) " ← ${word.lemma}" else ""
            Text(word.kind.label(lang) + base, style = MaterialTheme.typography.labelLarge, color = kindColor(word.kind), modifier = Modifier.padding(bottom = 4.dp))
        }
        when (reading.senses.size) {
            0 -> if (word.kind !in setOf(WordKind.PROPER_NOUN, WordKind.NUMBER) && reading.roles.isEmpty()) {
                Text(stringResource(R.string.sentence_unknown), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            1 -> Meaning(reading.senses.first(), lang)
            else -> {
                Text(stringResource(R.string.sentence_ambiguous), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                reading.senses.forEach { s ->
                    Text("${s.entry.kanji.firstOrNull() ?: s.entry.kana.first()}$colon${glosses(s, lang)}", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        reading.roles.forEach { Text("${it.pattern}$colon${it.meaning(lang)}", style = MaterialTheme.typography.bodyMedium) }
        reading.qualifies?.let {
            Text("↳ " + stringResource(R.string.sentence_modifies, words[it].word.surface), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Sens retenu. En français, l'anglais reste dessous : les gloses françaises de JMdict sont triées par ordre alphabétique. */
@Composable
internal fun Meaning(sense: EntrySense, lang: Lang) {
    Text(glosses(sense, lang), style = MaterialTheme.typography.bodyLarge)
    if (lang == Lang.FR && sense.fr != null) {
        Text(
            stringResource(R.string.sentence_in_english, sense.en.glosses.take(2).joinToString(", ")),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Au plus [max] gloses ; sans [max], assez pour cerner le mot. */
internal fun glosses(s: EntrySense, lang: Lang, max: Int? = null): String =
    s.fr?.takeIf { lang == Lang.FR }?.glosses?.take(max ?: 5)?.joinToString(", ") ?: s.en.glosses.take(max ?: 3).joinToString(", ")
