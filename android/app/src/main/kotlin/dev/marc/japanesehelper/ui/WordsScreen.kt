package dev.marc.japanesehelper.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marc.japanesehelper.CardAnswer
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.ReviewSession
import dev.marc.japanesehelper.StudyCard
import dev.marc.japanesehelper.StudyViewModel
import dev.marc.japanesehelper.contentLang
import dev.marc.japanesehelper.core.study.Grade
import dev.marc.japanesehelper.core.study.Srs
import dev.marc.japanesehelper.core.text.Furigana
import dev.marc.japanesehelper.core.text.Lang
import java.time.Duration
import java.time.Instant

/** « Mes mots » : la liste, ou la séance de révision en cours. */
@Composable
fun WordsScreen(study: StudyViewModel, tagLabel: (String, Lang) -> String) {
    val session by study.session.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
        when (val s = session) {
            null -> {
                BackHandler { study.closeWords() }
                WordList(study)
            }
            else -> {
                BackHandler { study.endReview() }
                Review(s, tagLabel, study::reveal, study::grade, study::endReview)
            }
        }
    }
}

@Composable
private fun WordList(study: StudyViewModel) {
    val cards by study.cards.collectAsStateWithLifecycle()
    val due by study.dueCount.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<StudyCard?>(null) }

    Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp)) {
        TextButton(onClick = study::closeWords) { Text(stringResource(R.string.about_back)) }
        Text(stringResource(R.string.words_title), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        when {
            cards.isEmpty() -> Text(stringResource(R.string.words_empty), style = MaterialTheme.typography.bodyLarge)
            due > 0 -> Button(onClick = study::startReview, Modifier.fillMaxWidth()) {
                Text(pluralStringResource(R.plurals.words_review, due, due))
            }
            else -> Text(stringResource(R.string.words_nothing_due), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(cards, key = { it.entryId }) { card -> WordRow(card, onRemove = { removing = card }) }
        }
    }

    removing?.let { card ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.words_remove_confirm, card.written)) },
            confirmButton = {
                TextButton(onClick = { study.forget(card); removing = null }) { Text(stringResource(R.string.words_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.words_cancel)) } },
        )
    }
}

@Composable
private fun WordRow(card: StudyCard, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val reading = if (card.reading == card.written) "" else "  ${card.reading}"
            Text(card.written + reading, style = MaterialTheme.typography.titleMedium)
            Text(sentence(card), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(dueLabel(card), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        TextButton(onClick = onRemove) { Text(stringResource(R.string.words_remove)) }
    }
    HorizontalDivider()
}

@Composable
private fun dueLabel(card: StudyCard): String {
    val now = Instant.now()
    if (card.schedule.isDue(now)) return stringResource(R.string.words_due_now)
    // Oublié il y a quelques minutes : revient bientôt
    if (card.schedule.intervalDays == 0) return stringResource(R.string.review_soon)
    // Arrondi au jour supérieur : dû demain à 4 h = « dans 1 j »
    val days = (Duration.between(now, card.schedule.due).toHours() / 24 + 1).toInt()
    return stringResource(R.string.words_due_in, interval(days))
}

@Composable
private fun interval(days: Int): String = when {
    days < 60 -> stringResource(R.string.interval_days, days)
    days < 730 -> stringResource(R.string.interval_months, days / 30)
    else -> stringResource(R.string.interval_years, days / 365)
}

/** La phrase de la bulle, le mot souligné (lisible aussi sur e-ink). */
private fun sentence(card: StudyCard) = buildAnnotatedString {
    append(card.sentence)
    addStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline), card.span.first, card.span.last + 1)
}

@Composable
private fun Review(
    session: ReviewSession,
    tagLabel: (String, Lang) -> String,
    onReveal: () -> Unit,
    onGrade: (Grade) -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp).fillMaxSize()) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.about_back)) }
        val card = session.queue.firstOrNull()
        if (card == null) {
            Text(stringResource(R.string.review_finished), style = MaterialTheme.typography.headlineMedium)
            Text(pluralStringResource(R.plurals.review_done, session.done, session.done), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.review_close)) }
            return@Column
        }
        Text(
            stringResource(R.string.review_remaining, session.queue.size),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Une carte, un défilement : la suivante repart du haut
        key(session.queue) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val answer = session.answer
                if (!session.revealed) {
                    Text(card.written, fontSize = 44.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Text(sentence(card), fontSize = 22.sp, lineHeight = 32.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.review_question), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    RubyText(Furigana.align(card.written, card.reading), MaterialTheme.colorScheme.onSurface, true, 44.sp)
                    Spacer(Modifier.height(16.dp))
                    if (answer == null) CircularProgressIndicator() else Answer(card, answer, tagLabel)
                }
            }
        }
        if (session.revealed) {
            GradeButtons(card, onGrade)
        } else {
            Button(onClick = onReveal, Modifier.fillMaxWidth()) { Text(stringResource(R.string.review_show)) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Answer(card: StudyCard, answer: CardAnswer, tagLabel: (String, Lang) -> String) {
    val lang = contentLang()
    FlowRow(horizontalArrangement = Arrangement.Center, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        var at = 0
        answer.analysis.words.forEachIndexed { i, word ->
            val start = at
            at += word.surface.length
            val studied = start <= card.span.last && at > card.span.first
            val color = if (studied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            RubyText(answer.readings[i]?.let { Furigana.align(word.surface, it) } ?: word.furigana, color, true, 22.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    answer.entry?.let { EntryCard(it, lang, { code -> tagLabel(code, lang) }) }
        ?: Text(stringResource(R.string.study_no_entry), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Les quatre réponses, avec le délai avant la prochaine révision. */
@Composable
private fun GradeButtons(card: StudyCard, onGrade: (Grade) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val now = remember(card) { Instant.now() }
        Grade.entries.forEach { grade ->
            val label = when (grade) {
                Grade.AGAIN -> R.string.review_again
                Grade.HARD -> R.string.review_hard
                Grade.GOOD -> R.string.review_good
                Grade.EASY -> R.string.review_easy
            }
            val days = Srs.review(card.schedule, grade, now).intervalDays
            OutlinedButton(onClick = { onGrade(grade) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(label), maxLines = 1)
                    Text(if (days == 0) stringResource(R.string.review_soon) else interval(days), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
