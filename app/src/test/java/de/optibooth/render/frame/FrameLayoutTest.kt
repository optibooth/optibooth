package de.optibooth.render.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FrameLayoutTest {

    // 6000x4000 source (3:2), S = 4000
    private fun piece(f: String, l: Int, t: Int, r: Int, b: Int) = FramePiece(f, l, t, r, b)

    private fun part(id: String, anchor: FrameAnchor, fit: FrameFit, bounds: IntArray, pieces: List<FramePiece>, endCap: Float = 0.25f) =
        FramePart(id, id, anchor, fit, bounds[0], bounds[1], bounds[2], bounds[3], pieces, endCap)

    private val corner = part("fig", FrameAnchor.BOTTOM_RIGHT, FrameFit.FIXED, intArrayOf(4800, 2800, 5800, 3900), listOf(piece("fig.png", 4800, 2800, 5800, 3900)))
    private val topBand = part("band", FrameAnchor.TOP, FrameFit.STRETCH, intArrayOf(0, 0, 6000, 500), listOf(piece("band.png", 0, 0, 6000, 500)))
    private val rightStrip = part("strip", FrameAnchor.RIGHT, FrameFit.REPEAT, intArrayOf(5700, 0, 6000, 4000), listOf(piece("tile.png", 5700, 0, 6000, 1000)))
    private val row = part(
        "row", FrameAnchor.BOTTOM, FrameFit.DISTRIBUTE, intArrayOf(0, 3600, 6000, 4000),
        (0 until 10).map { piece("t$it.png", 100 + it * 600, 3600, 500 + it * 600, 4000) }
    )

    private fun frame(vararg parts: FramePart) = AdaptiveFrame(sourceW = 6000, sourceH = 4000, parts = parts.toList())

    private fun undistorted(op: FrameDrawOp) = abs(op.scaleX / op.scaleY - 1f) < 0.01f

    @Test
    fun sourceRatioReproducesTheOriginal() {
        val ops = FrameLayout.layout(frame(corner, topBand), 6000f, 4000f)
        val fig = ops.first { it.partId == "fig" }
        assertEquals(4800f, fig.dstL, 0.5f)
        assertEquals(3900f, fig.dstB, 0.5f)
        val band = ops.single { it.partId == "band" }
        assertEquals(0f, band.dstL, 0.5f)
        assertEquals(6000f, band.dstR, 0.5f)
        assertTrue(ops.all(::undistorted))
    }

    @Test
    fun fixedMotifsStayInTheirCornerAndKeepProportions() {
        for ((w, h) in listOf(1000f to 1000f, 750f to 1000f, 562f to 1000f, 1500f to 1000f)) {
            val op = FrameLayout.layout(frame(corner), w, h).single()
            assertTrue("undistorted at ${w}x$h", undistorted(op))
            val k = minOf(w, h) / 4000f
            assertEquals("right inset at ${w}x$h", 200f * k, w - op.dstR, 0.6f)
            assertEquals("bottom inset at ${w}x$h", 100f * k, h - op.dstB, 0.6f)
        }
    }

    @Test
    fun bandStretchesOnlyWithinTolerance() {
        // 3:2 → 16:10: band length 1.6 vs natural 1.5 (in short-side units) → 6.7 % stretch, allowed
        val ops = FrameLayout.layout(frame(topBand), 1600f, 1000f)
        assertEquals(1, ops.size)
        val stretch = ops.single().scaleX / ops.single().scaleY
        assertTrue(stretch in 1f..1.15f)
        // 3:2 → 1:1: 33 % shorter → ends fixed, middle cropped/tiled; every op undistorted
        val square = FrameLayout.layout(frame(topBand), 1000f, 1000f)
        assertTrue(square.size >= 3)
        assertTrue(square.all(::undistorted))
        assertEquals(0f, square.minOf { it.dstL }, 0.5f)
        assertEquals(1000f, square.maxOf { it.dstR }, 0.5f)
    }

    @Test
    fun endsTileKeepsBothEndsAtNaturalScale() {
        val ops = FrameLayout.layout(frame(topBand), 750f, 1000f) // portrait: short side 750
        val k = 750f / 4000f
        val first = ops.minByOrNull { it.dstL }!!
        val last = ops.maxByOrNull { it.dstR }!!
        assertEquals(0f, first.srcL, 0.5f)
        assertEquals(6000f, last.srcR, 0.5f)
        assertEquals(0.25f * 6000f * k, first.dstR - first.dstL, 0.6f)
        assertTrue(ops.all(::undistorted))
    }

    @Test
    fun repeatFillsTheEdgeWithUniformlyScaledTiles() {
        val ops = FrameLayout.layout(frame(rightStrip), 562f, 1000f) // 9:16
        assertTrue(ops.size >= 2)
        assertTrue(ops.all(::undistorted))
        assertEquals(0f, ops.minOf { it.dstT }, 0.5f)
        assertEquals(1000f, ops.maxOf { it.dstB }, 0.5f)
        assertTrue("strip hugs the right edge", ops.all { abs(it.dstR - 562f) < 0.6f })
    }

    @Test
    fun distributeKeepsSpacingAndShrinksInsteadOfOverlapping() {
        val wide = FrameLayout.layout(frame(row), 1500f, 1000f)
        assertEquals(10, wide.size)
        val narrow = FrameLayout.layout(frame(row), 750f, 1000f)
        assertTrue("fewer motifs on a narrow edge", narrow.size in 5..9)
        assertTrue(narrow.all(::undistorted))
        val sorted = narrow.sortedBy { it.dstL }
        for (i in 0 until sorted.size - 1) assertTrue("no extra overlap", sorted[i].dstR <= sorted[i + 1].dstL + 0.5f)
    }

    @Test
    fun cornersNeverGetEdgeBehaviour() {
        val wrong = corner.copy(fit = FrameFit.REPEAT)
        val ops = FrameLayout.layout(frame(wrong), 1000f, 1000f)
        assertEquals(1, ops.size)
        assertTrue(undistorted(ops.single()))
    }
}
