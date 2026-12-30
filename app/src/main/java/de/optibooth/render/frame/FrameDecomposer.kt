package de.optibooth.render.frame

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Automatic import: splits a transparent overlay into anchored parts.
 *
 * Works on a downscaled alpha grid (pure Kotlin, JVM-testable):
 * 1. connected opaque components (tiny specks merged into their nearest neighbour)
 * 2. long components touching an edge → bands; protruding motifs on a band (e.g. a figure on a
 *    paper strip) are split off as fixed parts and the band is tiled from its clean segment
 * 3. ≥3 separate motifs along the same edge → one distributable row
 * 4. a frame closed all around → four fixed corners and four sides between them
 * 5. everything else → fixed motif anchored to its nearest corner / edge / center
 */
object FrameDecomposer {

    /** Bump when detection rules change → existing frames are re-decomposed on next use. */
    const val VERSION = 5

    private const val ALPHA_THRESHOLD = 24
    private const val BAND_MIN_SPAN = 0.6f
    private const val ROW_MIN_ITEMS = 3

    /** Both corners of a side together, as a share of the short side of the frame: they must not meet. */
    private const val MAX_CORNERS = 0.8f

    private class Comp(var x0: Int, var y0: Int, var x1: Int, var y1: Int, var count: Int, val label: Int) {
        val w get() = x1 - x0 + 1
        val h get() = y1 - y0 + 1
        fun absorb(o: Comp) {
            x0 = min(x0, o.x0); y0 = min(y0, o.y0); x1 = max(x1, o.x1); y1 = max(y1, o.y1); count += o.count
        }
    }

    /**
     * @param alpha grid alpha values (0..255), row-major, size [gw]*[gh]
     * @param sourceW/sourceH full-resolution size the crops refer to
     */
    fun decompose(alpha: IntArray, gw: Int, gh: Int, sourceW: Int, sourceH: Int, sourceKey: String = ""): AdaptiveFrame {
        require(alpha.size == gw * gh)
        val mask = BooleanArray(alpha.size) { alpha[it] > ALPHA_THRESHOLD }
        val labels = IntArray(alpha.size)
        val comps = label(mask, labels, gw, gh)
        val merged = mergeSpecks(comps, gw, gh)
        val sx = sourceW.toFloat() / gw
        val sy = sourceH.toFloat() / gh
        val edgeTol = max(1, (min(gw, gh) * 0.012f).toInt())

        val parts = ArrayList<FramePart>()
        val loose = ArrayList<Comp>()
        var pieceIdx = 0
        fun crop(x0: Int, y0: Int, x1: Int, y1: Int): FramePiece {
            val l = floor(x0 * sx).toInt().coerceIn(0, sourceW - 1)
            val t = floor(y0 * sy).toInt().coerceIn(0, sourceH - 1)
            val r = ceil((x1 + 1) * sx).toInt().coerceIn(l + 1, sourceW)
            val b = ceil((y1 + 1) * sy).toInt().coerceIn(t + 1, sourceH)
            return FramePiece("p${pieceIdx++}.png", l, t, r, b)
        }
        fun part(label: String, anchor: FrameAnchor, fit: FrameFit, bounds: FramePiece, pieces: List<FramePiece>) =
            FramePart("part${parts.size}", label, anchor, fit, bounds.srcL, bounds.srcT, bounds.srcR, bounds.srcB, pieces)

        val ring = merged.firstOrNull { it.x0 <= edgeTol && it.y0 <= edgeTol && it.x1 >= gw - 1 - edgeTol && it.y1 >= gh - 1 - edgeTol }
        // The rectangles of the split take everything along that lies in them: nothing else is left to place.
        val sides = ring?.let { split(alpha, gw, gh) }
        if (sides != null) {
            val (x0, y0, x1, y1) = sides.clear
            val (l, t, r, b) = sides.hole
            fun side(edge: FrameAnchor, bounds: FramePiece) {
                parts += part("Band ${edge.slug}", edge, FrameFit.STRETCH, bounds, listOf(bounds)).copy(betweenCorners = true)
            }
            side(FrameAnchor.TOP, crop(x0, 0, x1, t))
            side(FrameAnchor.BOTTOM, crop(x0, b, x1, gh - 1))
            side(FrameAnchor.LEFT, crop(0, y0, l, y1))
            side(FrameAnchor.RIGHT, crop(r, y0, gw - 1, y1))
            fun corner(anchor: FrameAnchor, bounds: FramePiece) {
                parts += part("Motif ${anchor.slug}", anchor, FrameFit.FIXED, bounds, listOf(bounds))
            }
            corner(FrameAnchor.TOP_LEFT, crop(0, 0, x0 - 1, y0 - 1))
            corner(FrameAnchor.TOP_RIGHT, crop(x1 + 1, 0, gw - 1, y0 - 1))
            corner(FrameAnchor.BOTTOM_LEFT, crop(0, y1 + 1, x0 - 1, gh - 1))
            corner(FrameAnchor.BOTTOM_RIGHT, crop(x1 + 1, y1 + 1, gw - 1, gh - 1))
        } else for (c in merged) {
            val touchL = c.x0 <= edgeTol
            val touchR = c.x1 >= gw - 1 - edgeTol
            val touchT = c.y0 <= edgeTol
            val touchB = c.y1 >= gh - 1 - edgeTol
            val hSpan = c.w / gw.toFloat()
            val vSpan = c.h / gh.toFloat()
            val horizontalBand = (touchT || touchB) && hSpan >= BAND_MIN_SPAN
            val verticalBand = (touchL || touchR) && vSpan >= BAND_MIN_SPAN
            when {
                horizontalBand && (!verticalBand || hSpan >= vSpan) ->
                    band(c, labels, gw, gh, if (touchT) FrameAnchor.TOP else FrameAnchor.BOTTOM, ::crop, ::part, parts)
                verticalBand ->
                    band(c, labels, gw, gh, if (touchL) FrameAnchor.LEFT else FrameAnchor.RIGHT, ::crop, ::part, parts)
                else -> loose += c
            }
        }

        // rows: ≥3 loose motifs hugging the same edge
        val used = HashSet<Comp>()
        for (edge in listOf(FrameAnchor.BOTTOM, FrameAnchor.TOP, FrameAnchor.LEFT, FrameAnchor.RIGHT)) {
            val near = max(edgeTol, (min(gw, gh) * 0.04f).toInt())
            val members = loose.filter { it !in used }.filter { c ->
                when (edge) {
                    FrameAnchor.BOTTOM -> c.y1 >= gh - 1 - near && c.w < gw * 0.35f
                    FrameAnchor.TOP -> c.y0 <= near && c.w < gw * 0.35f
                    FrameAnchor.LEFT -> c.x0 <= near && c.h < gh * 0.35f
                    else -> c.x1 >= gw - 1 - near && c.h < gh * 0.35f
                }
            }
            if (members.size < ROW_MIN_ITEMS) continue
            val horizontal = edge.isHorizontalEdge
            val spanLo = members.minOf { if (horizontal) it.x0 else it.y0 }
            val spanHi = members.maxOf { if (horizontal) it.x1 else it.y1 }
            val extent = (spanHi - spanLo + 1).toFloat() / (if (horizontal) gw else gh)
            if (extent < 0.35f) continue
            // only evenly spaced motifs form a row (e.g. a tree border); clustered pairs stay put
            val centers = members.map { if (horizontal) (it.x0 + it.x1) / 2f else (it.y0 + it.y1) / 2f }.sorted()
            val gaps = centers.zipWithNext { a, b -> b - a }
            val mean = gaps.average().toFloat()
            val cv = if (mean > 0f) kotlin.math.sqrt(gaps.map { (it - mean) * (it - mean) }.average().toFloat()) / mean else 1f
            if (cv > 0.35f) continue
            used += members
            val pieces = members.sortedBy { if (horizontal) it.x0 else it.y0 }.map { crop(it.x0, it.y0, it.x1, it.y1) }
            val bounds = crop(
                if (horizontal) spanLo else members.minOf { it.x0 },
                if (horizontal) members.minOf { it.y0 } else spanLo,
                if (horizontal) spanHi else members.maxOf { it.x1 },
                if (horizontal) members.maxOf { it.y1 } else spanHi
            )
            pieceIdx-- // bounds is not a file
            parts += part("Row ${edge.slug} (${pieces.size} motifs)", edge, FrameFit.DISTRIBUTE, bounds.copy(file = ""), pieces)
        }

        for (c in loose) {
            if (c in used) continue
            val cx = (c.x0 + c.x1) / 2f / gw
            val cy = (c.y0 + c.y1) / 2f / gh
            val anchor = anchorFor(cx, cy)
            val piece = crop(c.x0, c.y0, c.x1, c.y1)
            parts += part("Motif ${anchor.slug}", anchor, FrameFit.FIXED, piece, listOf(piece))
        }
        // bands first, then rows, then motifs on top
        val ordered = parts.sortedBy { order(it) }.mapIndexed { i, p -> p.copy(id = "part$i") }
        return AdaptiveFrame(sourceW = sourceW, sourceH = sourceH, parts = ordered, sourceKey = sourceKey, opening = OpeningFinder.find(alpha, gw, gh))
    }

    /** [hole]: the opening; [clear]: its columns and rows without any drawing, so that all of it belongs to a corner. */
    private class Sides(val hole: IntArray, val clear: IntArray)

    /** null: not closed, or a drawing in the middle of a side leaves no corners that fit into every format. */
    private fun split(alpha: IntArray, gw: Int, gh: Int): Sides? {
        val hole = OpeningFinder.hole(alpha, gw, gh) ?: return null
        val (l, t, r, b) = hole
        fun clear(x: Int, y: Int) = alpha[y * gw + x] <= ALPHA_THRESHOLD
        fun longest(flags: BooleanArray) = runs(flags, gap = 0).maxByOrNull { (s, e) -> e - s }
        val (cs, ce) = longest(BooleanArray(r - l + 1) { i -> (t..b).all { y -> clear(l + i, y) } }) ?: return null
        val (rs, re) = longest(BooleanArray(b - t + 1) { i -> (l..r).all { x -> clear(x, t + i) } }) ?: return null
        val clear = intArrayOf(l + cs, t + rs, l + ce, t + re)
        val room = min(gw, gh) * MAX_CORNERS
        val fits = gw - (clear[2] - clear[0] + 1) <= room && gh - (clear[3] - clear[1] + 1) <= room
        return if (fits) Sides(hole, clear) else null
    }

    private fun order(p: FramePart): Int = when (p.fit) {
        FrameFit.STRETCH, FrameFit.REPEAT, FrameFit.ENDS_TILE -> 0
        FrameFit.DISTRIBUTE -> 1
        FrameFit.FIXED -> 2
    }

    fun anchorFor(cx: Float, cy: Float): FrameAnchor {
        val col = when {
            cx < 0.36f -> 0
            cx > 0.64f -> 2
            else -> 1
        }
        val row = when {
            cy < 0.36f -> 0
            cy > 0.64f -> 2
            else -> 1
        }
        return FrameAnchor.entries[row * 3 + col]
    }

    /**
     * Band along [edge]. Measures the band thickness per row/column; where it bulges well beyond
     * the typical (core) thickness, a motif sits on the band → split it off as a fixed part and tile
     * the band from its longest clean stretch.
     */
    private fun band(
        c: Comp,
        labels: IntArray,
        gw: Int,
        gh: Int,
        edge: FrameAnchor,
        crop: (Int, Int, Int, Int) -> FramePiece,
        part: (String, FrameAnchor, FrameFit, FramePiece, List<FramePiece>) -> FramePart,
        parts: MutableList<FramePart>
    ) {
        val horizontal = edge.isHorizontalEdge
        val a0 = if (horizontal) c.x0 else c.y0
        val a1 = if (horizontal) c.x1 else c.y1
        val thickness = IntArray(a1 - a0 + 1)
        for (a in a0..a1) {
            var t = 0
            if (horizontal) {
                for (y in 0 until gh) {
                    if (labels[y * gw + a] != c.label) continue
                    t = max(t, if (edge == FrameAnchor.TOP) y + 1 else gh - y)
                }
            } else {
                for (x in 0 until gw) {
                    if (labels[a * gw + x] != c.label) continue
                    t = max(t, if (edge == FrameAnchor.LEFT) x + 1 else gw - x)
                }
            }
            thickness[a - a0] = t
        }
        val present = thickness.filter { it > 0 }.sorted()
        // thin end of the distribution = bare band; a motif may cover most of the band's length
        val core = if (present.isEmpty()) 1 else present[(present.size * 0.1f).toInt().coerceAtMost(present.size - 1)]
        val cross = if (horizontal) gh else gw
        val bulge = core * 1.6f + cross * 0.02f
        val isBulge = BooleanArray(thickness.size) { thickness[it] > bulge }
        // close small gaps inside bulges
        val runs = runs(isBulge, gap = max(2, thickness.size / 60))
        // tile source = longest stretch where the band is (almost) bare
        val clean = runs(BooleanArray(thickness.size) { thickness[it] in 1..(core * 1.3f + 1).toInt() }, gap = 0)
            .maxByOrNull { (s, e) -> e - s } ?: (0 to thickness.size - 1)
        // only split off motifs if (a) they are substantial and (b) enough clean band remains to tile
        val figureRuns = runs.filter { (s, e) ->
            (e - s + 1) >= thickness.size * 0.08f && (s..e).maxOf { thickness[it] } >= core * 2
        }.takeIf { (clean.second - clean.first + 1) >= thickness.size * 0.15f }.orEmpty()

        val coreCross = min(cross, (core * 1.15f).toInt() + 1)
        fun bandRect(s: Int, e: Int): FramePiece = when (edge) {
            FrameAnchor.TOP -> crop(a0 + s, 0, a0 + e, coreCross - 1)
            FrameAnchor.BOTTOM -> crop(a0 + s, gh - coreCross, a0 + e, gh - 1)
            FrameAnchor.LEFT -> crop(0, a0 + s, coreCross - 1, a0 + e)
            else -> crop(gw - coreCross, a0 + s, gw - 1, a0 + e)
        }

        if (figureRuns.isEmpty()) {
            val piece = when (edge) {
                FrameAnchor.TOP -> crop(c.x0, 0, c.x1, c.y1)
                FrameAnchor.BOTTOM -> crop(c.x0, c.y0, c.x1, gh - 1)
                FrameAnchor.LEFT -> crop(0, c.y0, c.x1, c.y1)
                else -> crop(c.x0, c.y0, gw - 1, c.y1)
            }
            parts += part("Band ${edge.slug}", edge, FrameFit.STRETCH, piece, listOf(piece))
            return
        }

        // tile from the longest clean stretch (no motifs on it)
        val tile = bandRect(clean.first, clean.second)
        val boundsPiece = bandRect(0, thickness.size - 1)
        parts += part("Band ${edge.slug}", edge, FrameFit.REPEAT, boundsPiece.copy(file = ""), listOf(tile))

        for ((s, e) in figureRuns) {
            val maxT = (s..e).maxOf { thickness[it] }
            val fig = when (edge) {
                FrameAnchor.TOP -> crop(a0 + s, 0, a0 + e, maxT - 1)
                FrameAnchor.BOTTOM -> crop(a0 + s, gh - maxT, a0 + e, gh - 1)
                FrameAnchor.LEFT -> crop(0, a0 + s, maxT - 1, a0 + e)
                else -> crop(gw - maxT, a0 + s, gw - 1, a0 + e)
            }
            // figure touching an end of the edge → corner anchor keeps it in the corner
            val atStart = s <= max(2, thickness.size / 40) && a0 <= 2
            val atEnd = e >= thickness.size - 1 - max(2, thickness.size / 40) && a1 >= (if (horizontal) gw else gh) - 3
            val anchor = when (edge) {
                FrameAnchor.TOP -> if (atStart) FrameAnchor.TOP_LEFT else if (atEnd) FrameAnchor.TOP_RIGHT else FrameAnchor.TOP
                FrameAnchor.BOTTOM -> if (atStart) FrameAnchor.BOTTOM_LEFT else if (atEnd) FrameAnchor.BOTTOM_RIGHT else FrameAnchor.BOTTOM
                FrameAnchor.LEFT -> if (atStart) FrameAnchor.TOP_LEFT else if (atEnd) FrameAnchor.BOTTOM_LEFT else FrameAnchor.LEFT
                else -> if (atStart) FrameAnchor.TOP_RIGHT else if (atEnd) FrameAnchor.BOTTOM_RIGHT else FrameAnchor.RIGHT
            }
            parts += part("Figure ${anchor.slug}", anchor, FrameFit.FIXED, fig, listOf(fig))
        }
    }

    /** Runs of `true` (inclusive index pairs), bridging gaps up to [gap]. */
    private fun runs(flags: BooleanArray, gap: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var i = 0
        while (i < flags.size) {
            if (!flags[i]) { i++; continue }
            var e = i
            var j = i + 1
            while (j < flags.size) {
                if (flags[j]) { e = j; j++ }
                else {
                    var g = j
                    while (g < flags.size && !flags[g] && g - j < gap) g++
                    if (g < flags.size && flags[g] && g - j < gap) j = g else break
                }
            }
            out += i to e
            i = e + 1
        }
        return out
    }

    private fun label(mask: BooleanArray, labels: IntArray, gw: Int, gh: Int): List<Comp> {
        val comps = ArrayList<Comp>()
        val queue = IntArray(mask.size)
        var next = 0
        for (start in mask.indices) {
            if (!mask[start] || labels[start] != 0) continue
            next++
            var head = 0
            var tail = 0
            queue[tail++] = start
            labels[start] = next
            val c = Comp(start % gw, start / gw, start % gw, start / gw, 0, next)
            while (head < tail) {
                val idx = queue[head++]
                val x = idx % gw
                val y = idx / gw
                c.count++
                c.x0 = min(c.x0, x); c.x1 = max(c.x1, x); c.y0 = min(c.y0, y); c.y1 = max(c.y1, y)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                    val n = ny * gw + nx
                    if (mask[n] && labels[n] == 0) {
                        labels[n] = next
                        queue[tail++] = n
                    }
                }
            }
            comps += c
        }
        return comps
    }

    /** Merge specks (< 0.05 % of the grid) into the nearest larger component, drop isolated dust. */
    private fun mergeSpecks(comps: List<Comp>, gw: Int, gh: Int): List<Comp> {
        val minCount = max(4, (gw * gh * 0.0005f).toInt())
        val big = comps.filter { it.count >= minCount }.toMutableList()
        if (big.isEmpty()) return comps.filter { it.count >= 4 }
        val reach = min(gw, gh) * 0.04f
        for (s in comps.filter { it.count < minCount }) {
            val nearest = big.minByOrNull { gap(it, s) } ?: continue
            if (gap(nearest, s) <= reach) nearest.absorb(s)
        }
        return big
    }

    private fun gap(a: Comp, b: Comp): Float {
        val dx = max(0, max(a.x0 - b.x1, b.x0 - a.x1)).toFloat()
        val dy = max(0, max(a.y0 - b.y1, b.y0 - a.y1)).toFloat()
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
