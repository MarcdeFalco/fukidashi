package dev.marc.japanesehelper.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.CapturedPages
import dev.marc.japanesehelper.DeepL
import dev.marc.japanesehelper.EInk
import dev.marc.japanesehelper.PageSource
import dev.marc.japanesehelper.ReaderViewModel
import dev.marc.japanesehelper.StudyViewModel
import dev.marc.japanesehelper.core.Box as TextBox
import dev.marc.japanesehelper.core.Detection
import dev.marc.japanesehelper.core.TextKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val BubbleColor = Color(0xFF4FC3F7)
private val FreeTextColor = Color(0xFFFFB74D)
private val SelectedColor = Color(0xFFFFEB3B)

@Composable
fun ReaderScreen(vm: ReaderViewModel, study: StudyViewModel, source: PageSource) {
    val panelStudy by vm.panelStudy.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = vm.startPage) { source.pageCount }
    val detections by vm.detections.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val modelsReady by vm.modelsReady.collectAsStateWithLifecycle()
    val loadingStatus by vm.loadingStatus.collectAsStateWithLifecycle()
    var zoomed by remember { mutableStateOf(false) }
    var goToOpen by rememberSaveable { mutableStateOf(false) }
    val jumpTo by vm.jumpTo.collectAsStateWithLifecycle()
    /** Pages que le téléphone ne sait pas décoder (image abîmée ou format inconnu). */
    val unreadablePages = remember { mutableStateSetOf<Int>() }
    LaunchedEffect(jumpTo, source) {
        jumpTo?.let {
            pager.scrollToPage(it)
            vm.jumpDone()
        }
    }
    LaunchedEffect(pager.currentPage) { vm.setCurrentPage(pager.currentPage) }
    val scope = rememberCoroutineScope()
    val isZoomed by rememberUpdatedState(zoomed)

    panelStudy?.let {
        PanelScreen(vm, study, it)
        return
    }

    Box(Modifier.fillMaxSize().background(if (EInk.isEInk) Color.White else Color.Black)) {
        // Sens de lecture japonais : page suivante à gauche
        HorizontalPager(
            state = pager,
            modifier = if (!EInk.isEInk) Modifier else Modifier.pointerInput(Unit) {
                instantPageSwipe(isZoomed = { isZoomed }) { direction ->
                    scope.launch { pager.scrollToPage((pager.currentPage + direction).coerceIn(0, source.pageCount - 1)) }
                }
            },
            reverseLayout = true,
            userScrollEnabled = !zoomed && !EInk.isEInk,
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            PageView(
                source = source,
                page = page,
                detections = detections[page].orEmpty(),
                selected = selection?.takeIf { it.page == page }?.detection,
                onLoaded = { vm.detect(page, it) },
                onFailed = { unreadablePages += page },
                onTapDetection = { bitmap, det -> vm.read(page, bitmap, det) },
                onTapEmpty = vm::clearSelection,
                onZoomChanged = { if (page == pager.currentPage) zoomed = it },
            )
        }

        val unreadable = pager.currentPage in unreadablePages
        val status = when {
            unreadable -> stringResource(R.string.reader_unreadable)
            !modelsReady -> stringResource(loadingStatus)
            detections[pager.currentPage] == null -> stringResource(R.string.reader_detecting)
            else -> detections[pager.currentPage]!!.size.let { pluralStringResource(R.plurals.reader_zones, it, it) }
        }
        Text(
            "${pager.currentPage + 1} / ${source.pageCount} · $status",
            color = if (EInk.isEInk) Color.Black else Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp)
                .background(if (EInk.isEInk) Color.White else Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small)
                .clickable(enabled = source.pageCount > 1, onClickLabel = stringResource(R.string.reader_go_to)) { goToOpen = true }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )

        if (goToOpen) {
            GoToPageDialog(
                current = pager.currentPage,
                pageCount = source.pageCount,
                onGo = { page ->
                    goToOpen = false
                    vm.clearSelection()
                    scope.launch { pager.scrollToPage(page) }
                },
                onDismiss = { goToOpen = false },
            )
        }

        if (selection == null && !zoomed) {
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (modelsReady && !unreadable) {
                    FilledTonalButton(onClick = vm::openPanels) { Text(stringResource(R.string.reader_study_panels)) }
                }
                // Livre papier : photographier la page suivante
                if (source is CapturedPages) Button(onClick = vm::openCamera) { Text(stringResource(R.string.reader_next_photo)) }
            }
        }

        selection?.let { sel ->
            val cards by study.cards.collectAsStateWithLifecycle()
            val furigana by study.furigana.collectAsStateWithLifecycle()
            val names by vm.characterNames.collectAsStateWithLifecycle()
            val knownReadings by study.knownReadings.collectAsStateWithLifecycle()
            StudySheet(
                selection = sel,
                onWord = vm::selectWord,
                onGrammar = vm::selectGrammar,
                tagLabel = vm::tagLabel,
                onDismiss = vm::clearSelection,
                onTranslate = if (DeepL.available) vm::translate else null,
                furigana = furigana,
                onFurigana = study::setFurigana,
                knownReadings = knownReadings,
                names = names,
                onName = vm::setName,
                learned = remember(cards) { cards.map { it.entryId }.toSet() },
                onLearn = { entry, key -> study.learn(sel, entry, key) },
            )
        }
    }
}

/** Choix d'une page au curseur, qui va de droite à gauche comme les pages. */
@Composable
private fun GoToPageDialog(current: Int, pageCount: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var target by rememberSaveable { mutableIntStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_go_to)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${target + 1} / $pageCount", style = MaterialTheme.typography.titleLarge)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Slider(
                        value = target.toFloat(),
                        onValueChange = { target = it.roundToInt().coerceIn(0, pageCount - 1) },
                        valueRange = 0f..(pageCount - 1).toFloat(),
                    )
                }
                // Réglage fin : un curseur de 200 pages est trop serré pour viser juste
                Row {
                    TextButton(onClick = { target++ }, enabled = target < pageCount - 1) { Text("← +1") }
                    TextButton(onClick = { target-- }, enabled = target > 0) { Text("−1 →") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onGo(target) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Placement de l'image ajustée à l'écran (avant zoom). */
private class Fit(bitmap: Bitmap, container: IntSize) {
    val scale = minOf(container.width.toFloat() / bitmap.width, container.height.toFloat() / bitmap.height)
    val offset = Offset((container.width - bitmap.width * scale) / 2, (container.height - bitmap.height * scale) / 2)

    fun toContent(b: TextBox) = Offset(offset.x + b.left * scale, offset.y + b.top * scale) to Size(b.width * scale, b.height * scale)
    fun toImage(p: Offset) = Offset((p.x - offset.x) / scale, (p.y - offset.y) / scale)
}

@Composable
private fun PageView(
    source: PageSource,
    page: Int,
    detections: List<Detection>,
    selected: Detection?,
    onLoaded: (Bitmap) -> Unit,
    onFailed: () -> Unit,
    onTapDetection: (Bitmap, Detection) -> Unit,
    onTapEmpty: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, source, page) {
        value = try {
            source.load(page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("ReaderScreen", "Page ${page + 1} illisible", e)
            onFailed()
            null
        }
    }
    LaunchedEffect(bitmap) { bitmap?.let(onLoaded) }

    var size by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val currentDetections by rememberUpdatedState(detections)
    val currentOnZoomChanged by rememberUpdatedState(onZoomChanged)

    // écran = centre + (contenu - centre) * zoom + pan
    fun center() = Offset(size.width / 2f, size.height / 2f)
    fun screenToContent(p: Offset) = (p - center() - pan) / zoom + center()
    fun setZoom(newZoom: Float, newPan: Offset) {
        zoom = newZoom.coerceIn(1f, 5f)
        val maxX = size.width * (zoom - 1) / 2
        val maxY = size.height * (zoom - 1) / 2
        pan = Offset(newPan.x.coerceIn(-maxX, maxX), newPan.y.coerceIn(-maxY, maxY))
        currentOnZoomChanged(zoom > 1f)
    }
    /** Zoom autour d'un point fixe de l'écran. */
    fun zoomAround(focus: Offset, newZoom: Float, extraPan: Offset = Offset.Zero) {
        val q = screenToContent(focus)
        val z = newZoom.coerceIn(1f, 5f)
        setZoom(z, focus - center() - (q - center()) * z + extraPan)
    }

    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    Canvas(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                pinchZoom(
                    isZoomed = { zoom > 1f },
                    onGesture = { centroid, panChange, zoomChange -> zoomAround(centroid, zoom * zoomChange, panChange) },
                )
            }
            .pointerInput(bitmap) {
                val bmp = bitmap ?: return@pointerInput
                detectTapGestures(
                    onDoubleTap = { p -> if (zoom > 1f) setZoom(1f, Offset.Zero) else zoomAround(p, 2.5f) },
                    onTap = { p ->
                        val pt = Fit(bmp, size).toImage(screenToContent(p))
                        val hit = currentDetections.filter { it.box.contains(pt.x, pt.y) }.minByOrNull { it.box.area }
                        if (hit != null) onTapDetection(bmp, hit) else onTapEmpty()
                    },
                )
            },
    ) {
        val bmp = bitmap ?: return@Canvas
        val img = image ?: return@Canvas
        val fit = Fit(bmp, size)
        translate(pan.x, pan.y) {
            scale(zoom, pivot = center) {
                drawImage(
                    img,
                    dstOffset = IntOffset(fit.offset.x.toInt(), fit.offset.y.toInt()),
                    dstSize = IntSize((bmp.width * fit.scale).toInt(), (bmp.height * fit.scale).toInt()),
                    filterQuality = FilterQuality.Medium,
                )
                for (det in detections) {
                    val (topLeft, rectSize) = fit.toContent(det.box)
                    if (EInk.isEInk) {
                        // Pas de couleurs ni de transparence en e-ink : traits noirs, pointillés hors bulles
                        val width = (if (det == selected) 4.dp else 1.5.dp).toPx() / zoom
                        val dashes = if (det.kind == TextKind.BUBBLE) null
                            else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx() / zoom, 4.dp.toPx() / zoom))
                        drawRect(Color.Black, topLeft, rectSize, style = Stroke(width, pathEffect = dashes))
                        continue
                    }
                    val color = when {
                        det == selected -> SelectedColor
                        det.kind == TextKind.BUBBLE -> BubbleColor
                        else -> FreeTextColor
                    }
                    drawRect(color.copy(alpha = if (det == selected) 0.3f else 0.12f), topLeft, rectSize)
                    drawRect(color, topLeft, rectSize, style = Stroke(width = 2.dp.toPx() / zoom))
                }
            }
        }
    }
}

/**
 * E-ink : glisser horizontalement tourne la page d'un coup, sans l'animation du pager
 * (chaque image intermédiaire redessinerait l'écran). [onSwipe] reçoit +1 pour la page
 * suivante (glissement vers la droite, sens japonais), -1 pour la précédente.
 * Le geste est consommé dès qu'il devient horizontal : la page n'y voit pas un toucher de bulle.
 */
private suspend fun PointerInputScope.instantPageSwipe(isZoomed: () -> Boolean, onSwipe: (Int) -> Unit) =
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var swiping = false
        var dx = 0f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // Pincement ou page zoomée : geste laissé à la page
            if (event.changes.count { it.pressed } > 1 || isZoomed()) return@awaitEachGesture
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val moved = change.position - down.position
            if (!swiping && abs(moved.x) > viewConfiguration.touchSlop * 2 && abs(moved.x) > abs(moved.y) * 1.5f) swiping = true
            if (swiping) {
                dx = moved.x
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (swiping && abs(dx) > 60.dp.toPx()) onSwipe(if (dx > 0) 1 else -1)
    }

/**
 * Pincer pour zoomer ; glisser pour se déplacer seulement si déjà zoomé.
 * À zoom 1, un doigt seul n'est pas consommé : le pager peut tourner la page.
 */
private suspend fun PointerInputScope.pinchZoom(
    isZoomed: () -> Boolean,
    onGesture: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers >= 2 || isZoomed()) {
            val zoomChange = event.calculateZoom()
            val panChange = event.calculatePan()
            if (zoomChange != 1f || panChange != Offset.Zero) {
                onGesture(event.calculateCentroid(), panChange, zoomChange)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        }
    } while (event.changes.any { it.pressed })
}
