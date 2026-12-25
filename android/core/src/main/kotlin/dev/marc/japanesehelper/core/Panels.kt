package dev.marc.japanesehelper.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Point(val x: Float, val y: Float)

/**
 * Case d'une page : son contour (polygone convexe, les cases n'étant pas toujours droites) et le
 * rectangle à montrer, élargi aux bulles qui débordent. [texts] : indices de ses zones de texte,
 * dans l'ordre de lecture.
 */
data class Panel(val outline: List<Point>, val box: Box, val texts: List<Int>)

/**
 * Découpe une page en cases, dans l'ordre de lecture japonais (de haut en bas, puis de droite à
 * gauche). Aucun modèle : on cherche les gouttières, bandes blanches bordées d'un trait, et on
 * coupe la page le long de la plus nette, puis chaque morceau de la même façon.
 *
 * En cas de doute, on ne coupe pas : deux cases réunies se lisent encore, une case tranchée non.
 */
object PanelDetector {
    /** Hauteur d'une page à l'analyse : les filets de 2 px y restent visibles, le calcul reste court. */
    private const val SIZE = 1200

    private fun isSpread(width: Int, height: Int) = width > height * 1.15f

    /** [texts] : zones de texte de [page] ; tout est dans les coordonnées de [page]. */
    fun detect(page: GrayImage, texts: List<Box>): List<Panel> {
        // Une double page garde le détail de chacune
        val scale = SIZE.toFloat() / if (isSpread(page.width, page.height)) page.height else max(page.width, page.height)
        if (scale >= 1f) return detectReduced(page, texts)
        val small = PilResize.bilinear(page, (page.width * scale).roundToInt(), (page.height * scale).roundToInt())
        return detectReduced(small, texts.map { it.scaled(scale) }).map { p ->
            p.copy(outline = p.outline.map { Point(it.x / scale, it.y / scale) }, box = p.box.scaled(1 / scale))
        }
    }

    private fun Box.scaled(k: Float) = Box(left * k, top * k, right * k, bottom * k)

    private fun detectReduced(page: GrayImage, texts: List<Box>): List<Panel> {
        val levels = IntArray(256)
        for (b in page.data) levels[b.toInt() and 0xFF]++
        val paper = max(percentile(levels, page.data.size, 0.9), 140)
        val normal = split(Ink(page, texts) { it < paper * 0.6 })
        // Page à gouttières noires (retour en arrière, nuit)
        val regions = if (normal.size > 1 || !darkEdges(page)) normal
            else split(Ink(page, texts) { it > 90 }).takeIf { it.size > 1 } ?: normal
        return assign(regions, texts, page)
    }

    private fun percentile(levels: IntArray, total: Int, p: Double): Int {
        var n = 0
        for (v in levels.indices) {
            n += levels[v]
            if (n >= total * p) return v
        }
        return 255
    }

    private fun darkEdges(page: GrayImage): Boolean {
        var dark = 0
        var n = 0
        val d = min(page.width, page.height) / 60
        fun look(x: Int, y: Int) { n++; if (page[x, y] < 70) dark++ }
        for (x in 0 until page.width step 4) { look(x, d); look(x, page.height - 1 - d) }
        for (y in 0 until page.height step 4) { look(d, y); look(page.width - 1 - d, y) }
        return dark > n * 0.6
    }

    /** Traits de la page (poussières et bords du scan ôtés), et zones de texte, qui enjambent parfois une gouttière. */
    private class Ink(page: GrayImage, texts: List<Box>, isInk: (Int) -> Boolean) {
        val width = page.width
        val height = page.height
        val size = if (isSpread(width, height)) height else max(width, height)
        val ink = BooleanArray(width * height)
        val text = BooleanArray(width * height)

        /** Cœur des zones de texte : y passer, c'est couper une bulle en deux. */
        val core = BooleanArray(width * height)

        init {
            val edge = max(2, size / 150)
            for (y in edge until height - edge) for (x in edge until width - edge) ink[y * width + x] = isInk(page[x, y])
            removeSpecks()
            for (b in texts) {
                fill(text, b, 2f, 2f)
                fill(core, b, -b.width * 0.15f, -b.height * 0.15f)
            }
        }

        private fun fill(map: BooleanArray, b: Box, dx: Float, dy: Float) {
            for (y in max(0, (b.top - dy).toInt())..min(height - 1, (b.bottom + dy).toInt())) {
                for (x in max(0, (b.left - dx).toInt())..min(width - 1, (b.right + dx).toInt())) map[y * width + x] = true
            }
        }

        private fun removeSpecks() {
            val seen = BooleanArray(ink.size)
            val stack = IntArray(ink.size)
            for (start in ink.indices) {
                if (!ink[start] || seen[start]) continue
                // stack garde toute la tache : ses pixels sont lus puis laissés en place
                var n = 1
                var read = 0
                stack[0] = start
                seen[start] = true
                while (read < n) {
                    val p = stack[read++]
                    val x = p % width
                    val y = p / width
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val q = ny * width + nx
                        if (ink[q] && !seen[q]) { seen[q] = true; stack[n++] = q }
                    }
                }
                if (n < SPECK) for (i in 0 until n) ink[stack[i]] = false
            }
        }
    }

    private const val SPECK = 8

    private class Cut(val score: Float, val a: Point, val b: Point, val horizontal: Boolean)

    private fun split(ink: Ink): List<List<Point>> {
        val w = ink.width.toFloat()
        val h = ink.height.toFloat()
        val page = listOf(Point(0f, 0f), Point(w, 0f), Point(w, h), Point(0f, h))
        // Double page : la page de droite d'abord, même si une gouttière traverse les deux
        if (isSpread(ink.width, ink.height)) {
            fold(ink, page)?.let { x ->
                return split(ink, listOf(Point(x, 0f), Point(w, 0f), Point(w, h), Point(x, h)), 0) +
                    split(ink, listOf(Point(0f, 0f), Point(x, 0f), Point(x, h), Point(0f, h)), 0)
            }
        }
        return split(ink, page, 0)
    }

    /** Milieu de la bande blanche qui sépare les deux pages, s'il y en a une près du pli. */
    private fun fold(ink: Ink, page: List<Point>): Float? {
        val from = (ink.width * 0.44f).toInt()
        val to = (ink.width * 0.56f).toInt()
        val free = (from..to).filter { x -> (0 until ink.height).none { ink.ink[it * ink.width + x] } }
        // Milieu de la plus longue suite de colonnes blanches
        var best = 0
        var end = 0
        var run = 0
        free.forEachIndexed { i, x ->
            run = if (i > 0 && free[i - 1] == x - 1) run + 1 else 1
            if (run > best) { best = run; end = x }
        }
        return if (best >= 4) end - best / 2f else null
    }

    private fun split(ink: Ink, region: List<Point>, depth: Int): List<List<Point>> {
        val r = trim(ink, region) ?: return emptyList()
        if (depth > 8) return listOf(r)
        // Les bandes d'abord, puis les colonnes : une grille se lit rangée par rangée
        val cut = bestCut(ink, r, true) ?: bestCut(ink, r, false) ?: return listOf(r)
        val (first, second) = divide(r, cut)
        return split(ink, first, depth + 1) + split(ink, second, depth + 1)
    }

    /** Réduit [region] à ce qui est dessiné ; null si elle est vide. */
    private fun trim(ink: Ink, region: List<Point>): List<Point>? {
        var x0 = Int.MAX_VALUE
        var x1 = -1
        var y0 = Int.MAX_VALUE
        var y1 = -1
        for (y in region.minOf { it.y }.toInt().coerceAtLeast(0) until min(ink.height, region.maxOf { it.y }.toInt() + 1)) {
            val (a, b) = span(region, y.toFloat(), 0f, 0f, true) ?: continue
            for (x in max(0, a.toInt())..min(ink.width - 1, b.toInt())) if (ink.ink[y * ink.width + x]) {
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
            }
        }
        if (x1 < 0) return null
        var out = region
        out = clip(out) { it.x - (x0 - 2) }
        out = clip(out) { (x1 + 3) - it.x }
        out = clip(out) { it.y - (y0 - 2) }
        out = clip(out) { (y1 + 3) - it.y }
        return out.takeIf { it.size >= 3 }
    }

    /** Partie de [polygon] où [side] est positif. */
    private fun clip(polygon: List<Point>, side: (Point) -> Float): List<Point> {
        val out = mutableListOf<Point>()
        for (i in polygon.indices) {
            val p = polygon[i]
            val q = polygon[(i + 1) % polygon.size]
            val a = side(p)
            val b = side(q)
            if (a >= 0) out += p
            if ((a >= 0) != (b >= 0)) {
                val t = a / (a - b)
                out += Point(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)
            }
        }
        return out
    }

    /** Les deux moitiés, dans l'ordre de lecture : haut puis bas, ou droite puis gauche. */
    private fun divide(region: List<Point>, c: Cut): Pair<List<Point>, List<Point>> {
        // Positif à droite du segment a -> b en coordonnées d'image : au-dessous si horizontal, à gauche si vertical
        val side = { p: Point -> (c.b.x - c.a.x) * (p.y - c.a.y) - (c.b.y - c.a.y) * (p.x - c.a.x) }
        return clip(region) { -side(it) } to clip(region) { side(it) }
    }

    /** Partie de la droite v = c + s (u - m) comprise dans [region] : u de début et de fin. */
    private fun span(region: List<Point>, c: Float, s: Float, m: Float, horizontal: Boolean): Pair<Float, Float>? {
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (i in region.indices) {
            val p = region[i]
            val q = region[(i + 1) % region.size]
            val pu = if (horizontal) p.x else p.y
            val pv = if (horizontal) p.y else p.x
            val qu = if (horizontal) q.x else q.y
            val qv = if (horizontal) q.y else q.x
            val a = pv - c - s * (pu - m)
            val b = qv - c - s * (qu - m)
            if ((a >= 0) == (b >= 0)) continue
            val u = pu + (qu - pu) * a / (a - b)
            lo = min(lo, u)
            hi = max(hi, u)
        }
        return if (hi > lo) lo to hi else null
    }

    private const val MAX_SLOPE = 0.36f
    private const val SLOPE_STEP = 0.01f

    private fun bestCut(ink: Ink, region: List<Point>, horizontal: Boolean): Cut? {
        val us = region.map { if (horizontal) it.x else it.y }
        val vs = region.map { if (horizontal) it.y else it.x }
        val u0 = us.min()
        val u1 = us.max()
        val v0 = vs.min()
        val v1 = vs.max()
        val mid = (u0 + u1) / 2
        // Une case fait au moins 4 % de la page
        val smallest = ink.size * 0.04f
        if (v1 - v0 < 2 * smallest) return null
        val clean = IntArray((v1 - v0).toInt() + 1)
        var best: Cut? = null
        val steps = (MAX_SLOPE / SLOPE_STEP).toInt()
        for (k in (0..steps).flatMap { if (it == 0) listOf(0) else listOf(it, -it) }) {
            // Gouttière droite bien nette : inutile d'essayer les obliques
            if (abs(k) > 3 && (best?.score ?: 0f) > 1.4f) break
            val slope = k * SLOPE_STEP
            for (i in clean.indices) {
                val s = span(region, v0 + i, slope, mid, horizontal)
                clean[i] = if (s == null || s.second - s.first < (u1 - u0) * 0.7f) BLOCKED
                    else crossing(ink, s.first, s.second, v0 + i, slope, mid, horizontal)
            }
            var i = 0
            while (i < clean.size) {
                if (clean[i] == BLOCKED) { i++; continue }
                val start = i
                var broken = 0
                while (i < clean.size && clean[i] != BLOCKED) { if (clean[i] == BROKEN) broken++; i++ }
                val end = i - 1
                if (start < smallest || clean.size - 1 - end < smallest) continue
                val before = border(ink, region, v0 + start, -1, slope, mid, horizontal)
                val after = border(ink, region, v0 + end, 1, slope, mid, horizontal)
                val lo = min(before, after)
                val hi = max(before, after)
                val thick = end - start + 1
                val ok = when {
                    // Un dessin ou une bulle déborde sur la gouttière : il faut deux bords bien nets
                    broken > thick / 2 -> lo >= 0.6f && thick >= 3
                    thick < 3 -> lo >= 0.85f
                    // Case sans cadre d'un côté : l'autre bord doit être franc
                    else -> hi >= 0.7f && lo >= 0.2f || lo >= 0.5f || hi >= 0.9f && thick >= 4
                }
                if (!ok) continue
                val score = lo + hi - abs(slope) * 0.2f - if (broken > thick / 2) 0.5f else 0f
                if (score > (best?.score ?: 0f)) {
                    val c = v0 + (start + end) / 2f
                    val from = c + slope * (u0 - mid)
                    val to = c + slope * (u1 - mid)
                    best = if (horizontal) Cut(score, Point(u0, from), Point(u1, to), true) else Cut(score, Point(from, u0), Point(to, u1), false)
                }
            }
        }
        return best
    }

    private const val BLOCKED = 0
    private const val BROKEN = 1
    private const val CLEAN = 2

    /**
     * La droite traverse-t-elle la région sans rencontrer de trait ? Les zones de texte ne comptent
     * pas. Sont tolérés (BROKEN) une bulle à cheval sur deux cases et un personnage qui sort de la
     * sienne : un obstacle large. Un filet, lui, est un cadre : la droite entre dans une case.
     */
    private fun crossing(ink: Ink, from: Float, to: Float, c: Float, slope: Float, mid: Float, horizontal: Boolean): Int {
        val length = to - from
        var through = 0
        var hidden = 0
        var blocked = 0
        var thin = 0
        var atStart = false
        var atEnd = false
        val margin = max(length * 0.04f, ink.size * 0.02f)
        var first = -1
        var last = -1
        for (u in from.toInt()..to.toInt()) {
            val p = index(ink, u, c + slope * (u - mid), horizontal)
            if (p < 0) continue
            if (ink.core[p]) through++
            if (!ink.ink[p]) continue
            if (ink.text[p]) {
                hidden++
                // Une bulle collée au bord de la case n'en efface pas le cadre
                if (u - from < margin && !atStart) atStart = frame(ink, u, c + slope * (u - mid), horizontal)
                if (to - u < margin && !atEnd) atEnd = frame(ink, u, c + slope * (u - mid), horizontal)
                continue
            }
            // Les deux bords d'une patte ou d'une manche ne font qu'un obstacle
            if (first < 0 || u - last > length * 0.05f) {
                if (first >= 0) { blocked += last - first + 1; if (last - first < THIN) thin++ } else if (u - from < margin) atStart = true
                first = u
            }
            last = u
            if (blocked + last - first > length * 0.15f) return BLOCKED
        }
        if (first >= 0 && last - first < THIN) thin++
        // Un obstacle à chaque bout : le cadre, même si un dessin l'épaissit
        if (first >= 0 && to - last < margin) atEnd = true
        if (atStart && atEnd) return BLOCKED
        // Beaucoup de traits sous les bulles : on suit un dessin, pas une gouttière
        if (thin > 0 || through > length * 0.5f || hidden > length * 0.15f) return BLOCKED
        return if (first < 0 && through == 0) CLEAN else BROKEN
    }

    /** Un trait passe-t-il en [u], en travers de la droite, et se prolonge-t-il de part et d'autre ? */
    private fun frame(ink: Ink, u: Int, v: Float, horizontal: Boolean): Boolean =
        (-FRAME_REACH..FRAME_REACH).all { d ->
            (-1..1).any { k -> index(ink, u + k, v + d, horizontal).let { it >= 0 && ink.ink[it] } }
        }

    private const val FRAME_REACH = 12

    /** Un filet de cadre, même traversé de biais, est plus fin que cela. */
    private const val THIN = 6

    /**
     * Part de la gouttière longée par un trait, juste au-delà de [c] du côté [side]. Le trait doit
     * rester à la même distance (à 3 px près) : c'est ce qui distingue un cadre d'un dessin chargé.
     */
    private fun border(ink: Ink, region: List<Point>, c: Float, side: Int, slope: Float, mid: Float, horizontal: Boolean): Float {
        val (from, to) = span(region, c, slope, mid, horizontal) ?: return 0f
        val drawn = IntArray(BORDER_DEPTH - 2)
        var n = 0
        var covered = 0
        val near = BooleanArray(BORDER_DEPTH)
        for (u in from.toInt()..to.toInt()) {
            var text = false
            for (d in 0 until BORDER_DEPTH) {
                val p = index(ink, u, c + side * (d + 1) + slope * (u - mid), horizontal)
                near[d] = p >= 0 && ink.ink[p]
                if (p >= 0 && ink.text[p]) text = true
            }
            if (text && near.none { it }) { covered++; continue }
            n++
            for (d in drawn.indices) if (near[d] || near[d + 1] || near[d + 2]) drawn[d]++
        }
        // Sous une bulle, le bord ne se voit pas : ni preuve, ni tout à fait absence de preuve
        return drawn.max() / (n + covered * 0.5f)
    }

    private const val BORDER_DEPTH = 6

    private fun index(ink: Ink, u: Int, v: Float, horizontal: Boolean): Int {
        val w = (v + 0.5f).toInt()
        val x = if (horizontal) u else w
        val y = if (horizontal) w else u
        return if (x in 0 until ink.width && y in 0 until ink.height) y * ink.width + x else -1
    }

    // ---------------- Zones de texte ----------------

    private fun bounds(p: List<Point>) = Box(p.minOf { it.x }, p.minOf { it.y }, p.maxOf { it.x }, p.maxOf { it.y })

    private fun area(p: List<Point>): Float {
        var s = 0f
        for (i in p.indices) {
            val q = p[(i + 1) % p.size]
            s += p[i].x * q.y - q.x * p[i].y
        }
        return abs(s) / 2
    }

    /** Partie de [b] comprise dans [outline], en pixels. */
    private fun shared(outline: List<Point>, b: Box): Float {
        var p = outline
        p = clip(p) { it.x - b.left }
        p = clip(p) { b.right - it.x }
        p = clip(p) { it.y - b.top }
        p = clip(p) { b.bottom - it.y }
        return if (p.size < 3) 0f else area(p)
    }

    private fun distance(a: Box, b: Box): Float =
        max(0f, max(a.left - b.right, b.left - a.right)) + max(0f, max(a.top - b.bottom, b.top - a.bottom))

    /** Donne chaque texte à la case qui en contient le plus, et écarte les miettes sans texte (numéro de page). */
    private fun assign(regions: List<List<Point>>, texts: List<Box>, page: GrayImage): List<Panel> {
        val whole = listOf(Point(0f, 0f), Point(page.width.toFloat(), 0f), Point(page.width.toFloat(), page.height.toFloat()), Point(0f, page.height.toFloat()))
        val total = page.width.toFloat() * page.height
        val isPanel = { r: List<Point> ->
            val b = bounds(r)
            area(r) > total * 0.012f && min(b.width, b.height) > max(page.width, page.height) * 0.045f
        }
        val panels = regions.filter(isPanel).ifEmpty { listOf(whole) }
        val own = List(panels.size) { mutableListOf<Int>() }
        texts.forEachIndexed { t, box ->
            val most = panels.indices.maxBy { shared(panels[it], box) }
            val target = if (shared(panels[most], box) > 0) most else panels.indices.minBy { distance(bounds(panels[it]), box) }
            own[target] += t
        }
        return panels.mapIndexed { i, outline ->
            val box = own[i].fold(bounds(outline)) { b, t ->
                Box(min(b.left, texts[t].left), min(b.top, texts[t].top), max(b.right, texts[t].right), max(b.bottom, texts[t].bottom))
            }
            Panel(outline, box, readingOrder(own[i], texts))
        }
    }

    /**
     * Ordre des bulles d'une case : l'une nettement au-dessus de l'autre d'abord, sinon de droite à
     * gauche. Les boîtes se chevauchent souvent un peu ; un léger recouvrement ne compte pas.
     */
    fun readingOrder(items: List<Int>, texts: List<Box>): List<Int> {
        if (items.size < 2) return items
        gap(items.sortedBy { texts[it].top }, { texts[it].top }, { texts[it].bottom })
            ?.let { (a, b) -> return readingOrder(a, texts) + readingOrder(b, texts) }
        gap(items.sortedByDescending { texts[it].right }, { -texts[it].right }, { -texts[it].left })
            ?.let { (a, b) -> return readingOrder(a, texts) + readingOrder(b, texts) }
        return items.sortedWith(compareBy({ -texts[it].right }, { texts[it].top }))
    }

    /** Coupe [sorted] au premier endroit où ce qui précède finit avant ce qui suit, à 15 % près. */
    private fun gap(sorted: List<Int>, start: (Int) -> Float, end: (Int) -> Float): Pair<List<Int>, List<Int>>? {
        for (i in 1 until sorted.size) {
            val before = sorted.subList(0, i)
            val after = sorted.subList(i, sorted.size)
            val slack = 0.15f * min(before.minOf { end(it) - start(it) }, after.minOf { end(it) - start(it) })
            if (before.maxOf(end) - after.minOf(start) <= slack) return before to after
        }
        return null
    }
}
