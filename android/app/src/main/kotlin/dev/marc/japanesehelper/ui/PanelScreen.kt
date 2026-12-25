package dev.marc.japanesehelper.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marc.japanesehelper.BubbleText
import dev.marc.japanesehelper.DeepL
import dev.marc.japanesehelper.EInk
import dev.marc.japanesehelper.PanelStudy
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.ReaderViewModel
import dev.marc.japanesehelper.Selection
import dev.marc.japanesehelper.StudyPage
import dev.marc.japanesehelper.StudyViewModel
import dev.marc.japanesehelper.contentLang
import dev.marc.japanesehelper.core.Panel
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.Breakdown
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.Ruby
import dev.marc.japanesehelper.core.text.WordKind
import dev.marc.japanesehelper.core.text.text
import kotlin.math.abs
import kotlin.math.roundToInt

/** Part de l'écran laissée au dessin quand la case a du texte. */
private const val IMAGE_SHARE = 0.45f

/**
 * Étude case par case : la case reste à l'écran, et le texte de ses bulles s'affiche dessous (à
 * côté si l'écran est large). Le sens des mots reste caché jusqu'à ce qu'on le demande, pour laisser
 * le temps de le retrouver de mémoire. Le détail se déplie.
 */
@Composable
fun PanelScreen(vm: ReaderViewModel, study: StudyViewModel, panels: PanelStudy) {
    val position by panels.position.collectAsStateWithLifecycle()
    val pages by panels.pages.collectAsStateWithLifecycle()
    val furigana by study.furigana.collectAsStateWithLifecycle()
    val page = pages[position.page]
    val index = page?.let(position::panelIn) ?: 0
    val panel = page?.panels?.getOrNull(index)
    BackHandler { vm.closePanels() }

    // Bulle touchée dans le dessin, à faire défiler à l'écran
    var focused by remember(position.page, index) { mutableStateOf<Int?>(null) }
    // Dessin en grand, texte caché
    var enlarged by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().pointerInput(panels) {
                var dx = 0f
                // Sens de lecture japonais : la suite vient de la gauche
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (abs(dx) > 60.dp.toPx()) { if (dx > 0) panels.next() else panels.previous() } },
                ) { change, amount ->
                    dx += amount
                    change.consume()
                }
            },
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = vm::closePanels) { Text(stringResource(R.string.panel_close)) }
                val where = stringResource(R.string.panel_page, position.page + 1, panels.pageCount) +
                    if (page != null && page.panels.isNotEmpty()) "\n" + stringResource(R.string.panel_position, index + 1, page.panels.size) else ""
                Text(where, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                FilterChip(selected = furigana, onClick = { study.setFurigana(!furigana) }, label = { Text(stringResource(R.string.study_furigana)) })
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val width = maxWidth
                val available = maxHeight
                val bitmap = page?.bitmap
                if (panel == null || bitmap == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (page?.unreadable == true) Text(stringResource(R.string.reader_unreadable)) else Loading(stringResource(R.string.panel_preparing))
                    }
                    return@BoxWithConstraints
                }
                // Une zone détectée peut ne rien contenir de lisible
                val bubbles = panel.texts.filter { (page.bubbles[it].text as? BubbleText.Done)?.text?.isBlank() != true }
                val image: @Composable (Modifier) -> Unit = { modifier ->
                    PanelImage(position.page, bitmap, page, panel, bubbles, focused, modifier) { hit ->
                        if (hit == null || hit == focused) enlarged = !enlarged else enlarged = false
                        focused = hit
                    }
                }
                val texts: @Composable (Modifier) -> Unit = { modifier ->
                    key(position.page, index) { Bubbles(vm, study, panels, page, bubbles, focused, modifier) }
                }
                when {
                    bubbles.isEmpty() || enlarged -> image(Modifier.fillMaxSize())
                    width > available -> Row {
                        image(Modifier.weight(1f).fillMaxHeight())
                        texts(Modifier.weight(1f).fillMaxHeight())
                    }
                    else -> Column {
                        val natural = width * (panel.box.height / panel.box.width)
                        val height = natural.coerceIn(available * 0.2f, available * IMAGE_SHARE)
                        image(Modifier.fillMaxWidth().height(height))
                        texts(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // La suite à gauche, comme dans le manga
                Button(onClick = panels::next, enabled = panels.hasNext, modifier = Modifier.weight(1.2f)) { Text(stringResource(R.string.panel_next)) }
                OutlinedButton(onClick = panels::previous, enabled = panels.hasPrevious, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.panel_previous)) }
            }
        }
    }
}

// ---------------- Dessin ----------------

/** La case, cadrée au plus grand ; ce qui l'entoure est estompé, et ses bulles sont numérotées. */
@Composable
private fun PanelImage(
    pageIndex: Int,
    bitmap: Bitmap,
    page: StudyPage,
    panel: Panel,
    bubbles: List<Int>,
    focused: Int?,
    modifier: Modifier,
    /** Bulle touchée, ou null à côté. */
    onTap: (Int?) -> Unit,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val margin = 0.015f * maxOf(bitmap.width, bitmap.height)
    val target = panel.box.let { Rect(it.left - margin, it.top - margin, it.right + margin, it.bottom + margin) }
    // D'une case à l'autre de la page, le regard glisse ; à la page suivante, il saute
    val view = remember(pageIndex) { Animatable(target, Rect.VectorConverter) }
    LaunchedEffect(view, target) { if (EInk.isEInk) view.snapTo(target) else view.animateTo(target, tween(350)) }

    val measurer = rememberTextMeasurer()
    val paper = MaterialTheme.colorScheme.background
    val badge = MaterialTheme.colorScheme.primary
    val onBadge = MaterialTheme.colorScheme.onPrimary
    val currentTap by rememberUpdatedState(onTap)
    val description = stringResource(R.string.panel_image)
    Canvas(
        modifier.clipToBounds().semantics { contentDescription = description }.pointerInput(page.panels, panel, bubbles) {
            detectTapGestures { p ->
                val f = Frame(view.value, Size(size.width.toFloat(), size.height.toFloat()))
                val at = f.toImage(p)
                currentTap(bubbles.filter { page.bubbles[it].detection.box.contains(at.x, at.y) }.minByOrNull { page.bubbles[it].detection.box.area })
            }
        },
    ) {
        val f = Frame(view.value, size)
        drawImage(
            image,
            dstOffset = f.toScreen(0f, 0f).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) },
            dstSize = IntSize((bitmap.width * f.scale).roundToInt(), (bitmap.height * f.scale).roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
        val outline = Path().apply {
            panel.outline.forEachIndexed { i, p -> f.toScreen(p.x, p.y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            close()
        }
        val texts = Path().apply {
            panel.texts.forEach { t -> page.bubbles[t].detection.box.let { addRect(Rect(f.toScreen(it.left, it.top), f.toScreen(it.right, it.bottom))) } }
        }
        clipPath(outline, ClipOp.Difference) { clipPath(texts, ClipOp.Difference) { drawRect(paper.copy(alpha = if (EInk.isEInk) 1f else 0.8f)) } }

        bubbles.forEachIndexed { n, t ->
            val box = page.bubbles[t].detection.box
            val topLeft = f.toScreen(box.left, box.top)
            val bottomRight = f.toScreen(box.right, box.bottom)
            if (t == focused) drawRect(badge, topLeft, Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y), style = Stroke(3.dp.toPx()))
            // Une seule bulle : pas de numéro à relier
            if (bubbles.size > 1) {
                val r = 10.dp.toPx()
                val center = Offset((bottomRight.x + r / 2).coerceIn(r, size.width - r), (topLeft.y - r / 2).coerceIn(r, size.height - r))
                drawCircle(badge, r, center)
                val label = measurer.measure("${n + 1}", TextStyle(onBadge, 12.sp, FontWeight.Bold))
                drawText(label, topLeft = center - Offset(label.size.width / 2f, label.size.height / 2f))
            }
        }
    }
}

/** Cadrage : le rectangle [view] de l'image, au plus grand et centré dans [size]. */
private class Frame(view: Rect, size: Size) {
    val scale = minOf(size.width / view.width, size.height / view.height)
    private val origin = Offset(size.width / 2, size.height / 2) - view.center * scale

    fun toScreen(x: Float, y: Float) = origin + Offset(x, y) * scale
    fun toImage(p: Offset) = (p - origin) / scale
}

// ---------------- Bulles ----------------

@Composable
private fun Bubbles(vm: ReaderViewModel, study: StudyViewModel, panels: PanelStudy, page: StudyPage, bubbles: List<Int>, focused: Int?, modifier: Modifier) {
    val scroll = rememberScrollState()
    var content by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(modifier.verticalScroll(scroll).onPlaced { content = it }.padding(horizontal = 16.dp)) {
        bubbles.forEachIndexed { n, t ->
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(focused) { if (focused == t) requester.bringIntoView() }
            if (n > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
                if (bubbles.size > 1) {
                    Box(
                        Modifier.padding(top = 14.dp, end = 10.dp).size(22.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Text("${n + 1}", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold) }
                }
                BubbleStudy(
                    vm, study, page.bubbles[t],
                    onWord = { panels.selectWord(t, it) },
                    onTranslate = if (DeepL.available) { lang -> panels.translate(t, lang) } else null,
                    onCard = { card ->
                        // Le haut de la fiche à mi-hauteur : la fin de la phrase reste au-dessus
                        val top = content?.takeIf { it.isAttached && card.isAttached }?.localPositionOf(card, Offset.Zero)?.y ?: return@BubbleStudy
                        val limit = scroll.value + scroll.viewportSize * 0.4f
                        if (top > limit) scroll.animateScrollTo((top - scroll.viewportSize * 0.4f).roundToInt())
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Une bulle : la phrase et ses tournures, puis à la demande le sens et le reste. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BubbleStudy(
    vm: ReaderViewModel,
    study: StudyViewModel,
    bubble: Selection,
    onWord: (Int) -> Unit,
    onTranslate: ((Lang) -> Unit)?,
    /** Fiche de mot ouverte, à amener à l'écran. */
    onCard: suspend (LayoutCoordinates) -> Unit,
    modifier: Modifier,
) {
    val lang = contentLang()
    val furigana by study.furigana.collectAsStateWithLifecycle()
    val knownReadings by study.knownReadings.collectAsStateWithLifecycle()
    val names by vm.characterNames.collectAsStateWithLifecycle()
    val cards by study.cards.collectAsStateWithLifecycle()
    var revealed by remember(bubble.analysis) { mutableStateOf(emptySet<Int>()) }
    // Sens demandés : mot par mot, ou tous d'un coup
    var meanings by remember(bubble.analysis) { mutableStateOf(emptySet<Int>()) }
    var allMeanings by remember(bubble.analysis) { mutableStateOf(false) }
    var typesShown by remember(bubble.analysis) { mutableStateOf(false) }
    var detailed by remember { mutableStateOf(false) }

    Column(modifier) {
        val text = when (val t = bubble.text) {
            BubbleText.Reading -> return@Column Loading(stringResource(R.string.study_reading))
            is BubbleText.Failed -> return@Column Text(stringResource(R.string.study_error, t.message), color = MaterialTheme.colorScheme.error)
            is BubbleText.Done -> t.text
        }
        val analysis = bubble.analysis ?: return@Column Text(text, fontSize = 22.sp, modifier = Modifier.padding(vertical = 12.dp))
        val hidden = hiddenWords(bubble, revealed, furigana, knownReadings)
        // Lecture masquée : un premier toucher la montre, le suivant ouvre la fiche du mot
        val openWord: (Int) -> Unit = { i ->
            revealed = revealed + i
            if (i !in hidden) onWord(i)
        }
        // Dans la phrase, un indice à la fois : la lecture si elle est masquée, puis le sens, puis la fiche
        val touch: (Int) -> Unit = { i ->
            val concealed = !allMeanings && i !in meanings && bubble.breakdown?.let { shortMeaning(it, i, lang) }.orEmpty().isNotEmpty()
            if (i in hidden || !concealed) openWord(i) else meanings = meanings + i
        }
        val highlight = if (typesShown && detailed) analysis.sentences.flatMap { it.clues } else emptyList()
        GlossedSentence(analysis, bubble, hidden, { allMeanings || it in meanings }, highlight, lang, touch)

        bubble.word?.let { i ->
            // La fiche s'ouvre sous la phrase, souvent hors de l'écran
            var card by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var height by remember { mutableIntStateOf(0) }
            // À chaque changement de taille : la fiche s'allonge quand le dictionnaire répond
            LaunchedEffect(i, height) { card?.let { onCard(it) } }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).onSizeChanged { height = it.height }.onPlaced { card = it },
            ) {
                Column(Modifier.padding(12.dp)) {
                    WordTab(
                        analysis, hidden.isNotEmpty(), i, bubble.wordInfo, bubble.readings, lang, { vm.tagLabel(it, lang) },
                        remember(cards) { cards.map { it.entryId }.toSet() }, { entry, key -> study.learn(bubble, entry, key) },
                    )
                    CharacterName(analysis, i, names, vm::setName)
                    TextButton(onClick = { onWord(i) }) { Text(stringResource(R.string.panel_close_word)) }
                }
            }
        }

        bubble.breakdown?.let { Phrases(analysis, it, hidden, allMeanings, lang) }

        when (val t = bubble.translation) {
            null -> {}
            BubbleText.Reading -> Loading(stringResource(R.string.study_translating))
            is BubbleText.Done -> Text(t.text, fontSize = 16.sp, fontStyle = FontStyle.Italic, modifier = Modifier.padding(vertical = 4.dp))
            is BubbleText.Failed -> Text(stringResource(R.string.study_error, t.message), color = MaterialTheme.colorScheme.error)
        }
        FlowRow {
            TextButton(onClick = {
                // Tout recacher, y compris les mots révélés un par un
                if (allMeanings) meanings = emptySet()
                allMeanings = !allMeanings
            }) { Text(stringResource(if (allMeanings) R.string.panel_hide_meanings else R.string.panel_show_meanings)) }
            TextButton(onClick = { detailed = !detailed }) { Text(stringResource(if (detailed) R.string.panel_less else R.string.panel_more)) }
            if (onTranslate != null && bubble.translation == null) {
                TextButton(onClick = { onTranslate(lang) }) { Text(stringResource(R.string.study_translate)) }
            }
        }
        if (detailed) SentenceTab(analysis, bubble.breakdown, bubble.readings, hidden, lang, typesShown, { typesShown = !typesShown }, openWord)
    }
}

/** La phrase mot par mot : lecture au-dessus ; au-dessous, sens ou rôle s'il est demandé ([shown]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlossedSentence(
    analysis: Analysis,
    bubble: Selection,
    hidden: Set<Int>,
    shown: (Int) -> Boolean,
    highlight: List<IntRange>,
    lang: Lang,
    onWord: (Int) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        analysis.words.forEachIndexed { i, word ->
            val marked = highlight.any { word.lastToken >= it.first && word.firstToken <= it.last }
            val background = when {
                i == bubble.word -> MaterialTheme.colorScheme.primaryContainer
                marked -> Color(0x66FFEB3B)
                else -> Color.Transparent
            }
            // Ponctuation : collée au mot qui précède, elle n'ouvre pas de ligne à elle seule
            if (word.kind == WordKind.SYMBOL && i > 0) return@forEachIndexed
            val punctuation = analysis.words.drop(i + 1).takeWhile { it.kind == WordKind.SYMBOL }.joinToString("") { it.surface }
            Row {
                Column(
                    Modifier
                        .background(background, RoundedCornerShape(6.dp))
                        .then(if (word.isClickable) Modifier.clickable { onWord(i) } else Modifier)
                        .padding(horizontal = 1.dp),
                ) {
                    RubyText(rubyOf(analysis, bubble.readings, i, i in hidden), kindColor(word.kind), 24.sp)
                    val small = word.kind == WordKind.PARTICLE || word.kind == WordKind.COPULA
                    // Des points à la place du sens caché : il y a quelque chose à toucher
                    val meaning = bubble.breakdown?.let { shortMeaning(it, i, lang) }.orEmpty().let { if (it.isEmpty() || shown(i)) it else "···" }
                    // Homophones : une ligne chacun, pour que le premier ne chasse pas le second
                    val lines = meaning.split('\n')
                    lines.forEach {
                        Text(
                            it,
                            fontSize = 12.sp, lineHeight = 14.sp, maxLines = if (lines.size > 1) 1 else 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(max = if (small) 76.dp else maxOf(108, word.surface.length * 24).dp),
                        )
                    }
                }
                if (punctuation.isNotEmpty()) RubyText(listOf(Ruby(punctuation)), kindColor(WordKind.SYMBOL), 24.sp)
            }
        }
    }
}

/** Le sens d'un mot en deux ou trois mots (une ligne par homophone), ou le rôle d'une particule. */
private fun shortMeaning(breakdown: Breakdown, index: Int, lang: Lang): String {
    val reading = breakdown.words[index]
    val word = reading.word
    val roles = reading.roles.joinToString(" + ") { it.meaning(lang) }
    return when {
        word.kind == WordKind.SYMBOL -> ""
        word.kind == WordKind.PARTICLE || word.kind == WordKind.COPULA ->
            roles.ifEmpty { reading.senses.firstOrNull()?.let { glosses(it, lang, 1) } ?: word.kind.label(lang) }
        // Homophones : un sens de chacun avec son kanji, au lecteur de choisir
        reading.senses.size > 1 -> reading.senses.take(2).joinToString("\n") { s ->
            listOfNotNull(s.entry.kanji.firstOrNull(), glosses(s, lang, 1)).joinToString(" ")
        }
        reading.senses.size == 1 -> glosses(reading.senses.first(), lang, 2)
        word.kind == WordKind.PROPER_NOUN -> word.kind.label(lang)
        else -> roles
    }
}

/** Tournures de la phrase, une par ligne ; toucher en ouvre l'explication, avec le sens s'il est caché. */
@Composable
private fun Phrases(analysis: Analysis, breakdown: Breakdown, hidden: Set<Int>, meanings: Boolean, lang: Lang) {
    val expressions = breakdown.blocks.flatMap { it.expressionSpans }
    val points = breakdown.blocks.flatMap { b -> b.grammar.map { it.point } }.distinct()
    if (expressions.isEmpty() && points.isEmpty()) return
    var open by remember(analysis) { mutableStateOf<Any?>(null) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .then(if (EInk.isEInk) Modifier else Modifier.animateContentSize()).padding(vertical = 4.dp),
    ) {
        val line: @Composable (Any, String, String, @Composable () -> Unit) -> Unit = { id, pattern, meaning, more ->
            Column(Modifier.fillMaxWidth().clickable { open = if (open == id) null else id }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                Row {
                    Text(pattern, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(if (meanings || open == id) meaning else "···", style = MaterialTheme.typography.bodyMedium, maxLines = if (open == id) 4 else 1, overflow = TextOverflow.Ellipsis)
                }
                if (open == id) more()
            }
        }
        expressions.forEach { (span, e) ->
            line(e, e.key, glosses(e.meaning, lang, 2)) {
                // Lecture tue tant que celle d'un de ses mots est masquée
                e.meaning.entry.kana.first().takeIf { it != e.key && span.none(hidden::contains) }?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                Meaning(e.meaning, lang)
            }
        }
        points.forEach { p ->
            val t = p.text(lang)
            line(p, t.pattern, t.title) {
                p.form(lang)?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                Text(t.explanation, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
