package dev.marc.japanesehelper.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pages dessinées pour l'occasion : les vraies planches ne sont pas dans le dépôt. */
class PanelsTest {
    private fun page(width: Int = 800, height: Int = 1200, paper: Color = Color.WHITE, draw: Graphics2D.() -> Unit): GrayImage {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            color = paper
            fillRect(0, 0, width, height)
            color = Color.BLACK
            stroke = BasicStroke(3f)
            draw()
        }
        return RgbImage(width, height, img.getRGB(0, 0, width, height, null, 0, width)).toGray()
    }

    /** Case avec son cadre et un peu de dessin. */
    private fun Graphics2D.panel(x: Int, y: Int, w: Int, h: Int) {
        drawRect(x, y, w, h)
        drawOval(x + w / 4, y + h / 4, w / 2, h / 2)
        drawLine(x, y + h * 2 / 3, x + w, y + h * 3 / 4)
    }

    /** Bulle : contour noir, intérieur blanc. */
    private fun Graphics2D.bubble(b: Box) {
        color = Color.WHITE
        fillOval(b.left.toInt(), b.top.toInt(), b.width.toInt(), b.height.toInt())
        color = Color.BLACK
        drawOval(b.left.toInt(), b.top.toInt(), b.width.toInt(), b.height.toInt())
    }

    private fun centers(panels: List<Panel>) = panels.map { p ->
        ((p.outline.minOf { it.x } + p.outline.maxOf { it.x }) / 200).toInt() to ((p.outline.minOf { it.y } + p.outline.maxOf { it.y }) / 200).toInt()
    }

    private val grid: Graphics2D.() -> Unit = {
        panel(40, 40, 340, 340)
        panel(400, 40, 360, 340)
        panel(40, 400, 720, 340)
        panel(40, 760, 200, 400)
        panel(260, 760, 500, 400)
    }

    @Test
    fun rowsFromTopThenRightToLeft() {
        assertEquals(listOf(5 to 2, 2 to 2, 4 to 5, 5 to 9, 1 to 9), centers(PanelDetector.detect(page(draw = grid), emptyList())))
    }

    @Test
    fun largerPagesAreReducedThenMappedBack() {
        val big = page(1600, 2400) { scale(2.0, 2.0); grid() }
        assertEquals(listOf(11 to 4, 4 to 4, 8 to 11, 10 to 19, 2 to 19), centers(PanelDetector.detect(big, emptyList())))
    }

    @Test
    fun tallRightPanelComesBeforeTheStackOnItsLeft() {
        val p = page { panel(400, 40, 360, 1120); panel(40, 40, 340, 500); panel(40, 560, 340, 600) }
        assertEquals(listOf(5 to 6, 2 to 2, 2 to 8), centers(PanelDetector.detect(p, emptyList())))
    }

    @Test
    fun slantedGutter() {
        val p = page {
            drawPolygon(Polygon(intArrayOf(40, 760, 760, 40), intArrayOf(40, 40, 500, 640), 4))
            drawPolygon(Polygon(intArrayOf(40, 760, 760, 40), intArrayOf(660, 520, 1160, 1160), 4))
            drawOval(200, 150, 300, 250)
            drawOval(200, 750, 300, 250)
        }
        assertEquals(2, PanelDetector.detect(p, emptyList()).size)
    }

    @Test
    fun bubbleAcrossAGutterStaysWholeInOnePanel() {
        val bubble = Box(500f, 330f, 640f, 520f)
        val panels = PanelDetector.detect(page { grid(); bubble(bubble) }, listOf(bubble))
        assertEquals(5, panels.size)
        // Plus de la bulle est dans la case du dessous
        assertEquals(listOf(2), panels.indices.filter { panels[it].texts.isNotEmpty() })
        assertEquals(true, panels[2].box.top <= bubble.top)
    }

    @Test
    fun characterStickingOutOfItsPanel() {
        val p = page { grid(); fillOval(200, 360, 60, 80) }
        assertEquals(5, PanelDetector.detect(p, emptyList()).size)
    }

    @Test
    fun whiteBandInsideAPanelIsNotAGutter() {
        // Deux étagères : lignes parallèles, mais le cadre est continu
        val p = page { drawRect(40, 40, 720, 1120); drawLine(40, 500, 760, 500); drawLine(40, 530, 760, 530) }
        assertEquals(1, PanelDetector.detect(p, emptyList()).size)
    }

    @Test
    fun pageWithoutFramesIsOnePanelWithAllItsTexts() {
        val texts = listOf(Box(100f, 100f, 200f, 300f), Box(600f, 120f, 700f, 320f))
        val panels = PanelDetector.detect(page { drawOval(200, 300, 400, 600) }, texts)
        assertEquals(listOf(listOf(1, 0)), panels.map { it.texts })
        // Page blanche aussi
        assertEquals(1, PanelDetector.detect(page { }, emptyList()).size)
    }

    @Test
    fun blackGutters() {
        val p = page(paper = Color.BLACK) {
            color = Color.WHITE
            fillRect(40, 40, 720, 540)
            fillRect(40, 620, 340, 540)
            fillRect(420, 620, 340, 540)
        }
        assertEquals(listOf(4 to 3, 5 to 8, 2 to 8), centers(PanelDetector.detect(p, emptyList())))
    }

    @Test
    fun doublePageReadsRightPageFirst() {
        val spread = page(1700, 1200) {
            panel(40, 40, 720, 540); panel(40, 600, 720, 560)
            panel(940, 40, 720, 540); panel(940, 600, 720, 560)
        }
        assertEquals(listOf(13 to 3, 13 to 8, 4 to 3, 4 to 8), centers(PanelDetector.detect(spread, emptyList())))
    }

    @Test
    fun pageNumberIsNotAPanel() {
        val p = page { panel(40, 40, 720, 500); panel(40, 560, 720, 560); fillRect(390, 1150, 20, 14) }
        assertEquals(2, PanelDetector.detect(p, emptyList()).size)
    }

    @Test
    fun bubblesReadRightToLeftUnlessClearlyBelow() {
        val boxes = listOf(
            Box(50f, 60f, 150f, 260f), // à gauche, un peu plus bas
            Box(300f, 40f, 400f, 240f), // en haut à droite
            Box(320f, 400f, 420f, 560f), // tout en bas à droite
        )
        assertEquals(listOf(1, 0, 2), PanelDetector.readingOrder(listOf(0, 1, 2), boxes))
    }

    @Test
    fun postUnderABubbleIsNotAGutter() {
        // Un poteau planté dans l'herbe, dont la bulle collée en haut de la case cache le départ
        val text = Box(490f, 36f, 640f, 560f)
        val p = page {
            drawRect(40, 40, 720, 700)
            drawLine(486, 40, 486, 740)
            drawLine(497, 40, 497, 740)
            fillRect(440, 715, 110, 25)
            drawOval(100, 200, 300, 300)
            bubble(Box(500f, 50f, 630f, 550f))
            panel(40, 760, 720, 400)
        }
        assertEquals(listOf(4 to 3, 4 to 9), centers(PanelDetector.detect(p, listOf(text))))
    }
}
