package de.optibooth.render.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDecomposerTest {

    private val gw = 300
    private val gh = 200

    private fun grid() = IntArray(gw * gh)
    private fun IntArray.fill(x0: Int, y0: Int, x1: Int, y1: Int) {
        for (y in y0..y1) for (x in x0..x1) this[y * gw + x] = 255
    }

    private fun decompose(a: IntArray) = FrameDecomposer.decompose(a, gw, gh, 6000, 4000)

    @Test
    fun cornerMotifBecomesFixedCornerPart() {
        val a = grid().apply { fill(240, 140, 280, 190) } // bottom-right figure
        val parts = decompose(a).parts
        assertEquals(1, parts.size)
        assertEquals(FrameAnchor.BOTTOM_RIGHT, parts[0].anchor)
        assertEquals(FrameFit.FIXED, parts[0].fit)
        assertTrue(parts[0].pieces.single().srcL in 4700..4820)
    }

    @Test
    fun fullWidthTopGarlandBecomesStretchBand() {
        val a = grid().apply { fill(0, 0, 299, 12) }
        val p = decompose(a).parts.single()
        assertEquals(FrameAnchor.TOP, p.anchor)
        assertEquals(FrameFit.STRETCH, p.fit)
    }

    @Test
    fun separateMotifsAlongBottomBecomeDistributedRow() {
        val a = grid()
        for (i in 0 until 8) a.fill(10 + i * 36, 175, 30 + i * 36, 199) // 8 trees
        val p = decompose(a).parts.single()
        assertEquals(FrameAnchor.BOTTOM, p.anchor)
        assertEquals(FrameFit.DISTRIBUTE, p.fit)
        assertEquals(8, p.pieces.size)
    }

    @Test
    fun figureOnAStripIsSplitFromTheTiledBand() {
        val a = grid()
        a.fill(285, 0, 299, 199)     // paper strip on the right edge (15 px)
        a.fill(220, 40, 299, 199)    // figure covering 80 % of the strip, touching the bottom
        val parts = decompose(a).parts
        val band = parts.single { it.fit == FrameFit.REPEAT }
        assertEquals(FrameAnchor.RIGHT, band.anchor)
        assertTrue("band spans the whole edge", band.boundsT == 0 && band.boundsB == 4000)
        val tile = band.pieces.single()
        assertTrue("tile comes from the bare strip above the figure", tile.srcB <= 40 * 20 + 40)
        assertTrue("tile is only as thick as the strip", tile.w <= 20 * 20 + 40)
        val fig = parts.single { it.fit == FrameFit.FIXED }
        assertEquals(FrameAnchor.BOTTOM_RIGHT, fig.anchor)
        assertTrue("band drawn before figure", parts.indexOf(band) < parts.indexOf(fig))
    }

    @Test
    fun hangingOrnamentsAtTopCornersStayInTheirCorners() {
        val a = grid().apply { fill(10, 0, 30, 40); fill(270, 0, 290, 40) }
        val anchors = decompose(a).parts.map { it.anchor }.toSet()
        assertEquals(setOf(FrameAnchor.TOP_LEFT, FrameAnchor.TOP_RIGHT), anchors)
    }

    @Test
    fun specksAreMergedIntoNearbyMotifs() {
        val a = grid().apply { fill(240, 140, 280, 190); fill(284, 150, 285, 151) }
        assertEquals(1, decompose(a).parts.size)
    }

    @Test
    fun everyPieceHasAFileAndValidCrop() {
        val a = grid().apply { fill(0, 0, 299, 12); fill(240, 140, 280, 190); fill(285, 0, 299, 199) }
        val f = decompose(a)
        for (p in f.parts.flatMap { it.pieces }) {
            assertTrue(p.file.endsWith(".png"))
            assertTrue(p.w > 0 && p.h > 0 && p.srcR <= 6000 && p.srcB <= 4000)
        }
        assertEquals(f.parts.flatMap { it.pieces }.size, f.parts.flatMap { it.pieces }.map { it.file }.toSet().size)
    }

    @Test
    fun clusteredOrnamentPairsAreNotTurnedIntoARow() {
        // two baubles hanging in each top corner (uneven spacing) → stay anchored, no redistribution
        val a = grid().apply { fill(10, 0, 22, 40); fill(34, 0, 46, 50); fill(254, 0, 266, 50); fill(278, 0, 290, 40) }
        val parts = decompose(a).parts
        assertTrue(parts.none { it.fit == FrameFit.DISTRIBUTE })
        assertEquals(setOf(FrameAnchor.TOP_LEFT, FrameAnchor.TOP_RIGHT), parts.map { it.anchor }.toSet())
    }

    /** A border all around, thicker in the corners. */
    private fun ring() = grid().apply {
        fill(0, 0, 299, 9); fill(0, 185, 299, 199); fill(0, 0, 9, 199); fill(290, 0, 299, 199)
        fill(0, 0, 29, 24); fill(270, 175, 299, 199)
    }

    @Test
    fun aClosedFrameIsTakenApartIntoCornersAndSides() {
        val frame = decompose(ring())
        assertTrue(frame.adapts)
        assertEquals(FrameAnchor.entries.toSet() - FrameAnchor.CENTER, frame.parts.map { it.anchor }.toSet())
        assertEquals(8, frame.parts.size)
        assertTrue("corners lie on top", frame.parts.take(4).all { it.betweenCorners })
    }

    @Test
    fun aClosedFrameStaysClosedInEveryFormat() {
        val frame = decompose(ring())
        for ((w, h) in listOf(1500f to 1000f, 1000f to 1000f, 750f to 1000f, 1000f to 1500f, 562f to 1000f, 1000f to 562f)) {
            val ops = FrameLayout.layout(frame, w, h)
            fun covered(x: Float, y: Float) = ops.any { x >= it.dstL - 0.5f && x <= it.dstR + 0.5f && y >= it.dstT - 0.5f && y <= it.dstB + 0.5f }
            for (i in 0..200) {
                val x = w * i / 200
                val y = h * i / 200
                assertTrue("${w}x$h: gap in the border at $x/$y", covered(x, 1f) && covered(x, h - 1f) && covered(1f, y) && covered(w - 1f, y))
            }
            assertTrue("${w}x$h: the frame lies on the photo", ops.none { w / 2 in it.dstL..it.dstR && h / 2 in it.dstT..it.dstB })
            assertTrue("${w}x$h: distorted", ops.all { kotlin.math.abs(it.scaleX / it.scaleY - 1f) < 0.16f })
        }
    }

    @Test
    fun aTitleInTheMiddleOfTheBorderStaysWhole() {
        val bottom = FrameLayout.layout(decompose(ring()), 750f, 1000f).single { it.dstB > 999f && it.dstL > 60f && it.dstR < 690f }
        assertEquals("shortened at both ends alike", 375f, (bottom.dstL + bottom.dstR) / 2f, 8f)
        assertEquals(bottom.scaleX, bottom.scaleY, 0.01f)
    }

    @Test
    fun aClosedFrameWithAMotifInTheWayKeepsItsFormat() {
        val a = ring().apply { fill(120, 0, 180, 60) }
        assertTrue("it can only be shown as a whole", !decompose(a).adapts)
    }
}
