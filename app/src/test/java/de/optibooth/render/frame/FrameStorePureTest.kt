package de.optibooth.render.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameStorePureTest {

    private fun part(id: String, l: Int, t: Int, r: Int, b: Int, anchor: FrameAnchor, fit: FrameFit) =
        FramePart(id, id, anchor, fit, l, t, r, b, listOf(FramePiece("$id.png", l, t, r, b)))

    private fun frame(vararg parts: FramePart) = AdaptiveFrame(sourceW = 1000, sourceH = 600, parts = parts.toList(), sourceKey = "k")

    @Test
    fun correctionsSurviveAChangedPartCountAndOrder() {
        val corrected = frame(
            part("part0", 0, 0, 1000, 80, FrameAnchor.TOP, FrameFit.REPEAT), // user: REPEAT instead of auto
            part("part1", 20, 500, 140, 590, FrameAnchor.BOTTOM_LEFT, FrameFit.FIXED),
            part("part2", 860, 20, 980, 140, FrameAnchor.CENTER, FrameFit.FIXED) // user: CENTER
        )
        val corrections = FrameCorrections.fromFrame(corrected)
        // rebuild produced an extra part and a different order; bounds shifted slightly
        val rebuilt = frame(
            part("part0", 0, 0, 1000, 84, FrameAnchor.TOP, FrameFit.ENDS_TILE),
            part("part1", 400, 250, 600, 350, FrameAnchor.CENTER, FrameFit.FIXED),
            part("part2", 858, 18, 982, 142, FrameAnchor.TOP_RIGHT, FrameFit.FIXED),
            part("part3", 22, 502, 140, 590, FrameAnchor.BOTTOM_LEFT, FrameFit.FIXED)
        )
        val merged = FrameCorrections.apply(rebuilt, corrections)
        assertEquals(FrameFit.REPEAT, merged.parts[0].fit)
        assertEquals("new part keeps auto values", FrameAnchor.CENTER, merged.parts[1].anchor)
        assertEquals(FrameAnchor.CENTER, merged.parts[2].anchor)
        assertEquals(FrameAnchor.BOTTOM_LEFT, merged.parts[3].anchor)
        assertEquals("ids and pieces untouched", rebuilt.parts.map { it.id to it.pieces }, merged.parts.map { it.id to it.pieces })
    }

    @Test
    fun correctionsDoNotApplyToUnrelatedRegions() {
        val c = FrameCorrections.fromFrame(frame(part("a", 0, 0, 100, 100, FrameAnchor.CENTER, FrameFit.FIXED)))
        val other = frame(part("a", 600, 300, 700, 400, FrameAnchor.BOTTOM_RIGHT, FrameFit.FIXED))
        assertEquals(other, FrameCorrections.apply(other, c))
    }

    @Test
    fun iou() {
        assertEquals(1f, FrameCorrections.iou(0f, 0f, 1f, 1f, 0f, 0f, 1f, 1f), 1e-6f)
        assertEquals(0f, FrameCorrections.iou(0f, 0f, 1f, 1f, 2f, 2f, 3f, 3f), 0f)
        assertEquals(1f / 3f, FrameCorrections.iou(0f, 0f, 2f, 1f, 1f, 0f, 3f, 1f), 1e-6f)
    }

    @Test
    fun versionDirsAreStablePerSourceKey() {
        val a = FrameStore.versionName("v2:svg:10:20:111")
        assertEquals(a, FrameStore.versionName("v2:svg:10:20:111"))
        assertNotEquals(a, FrameStore.versionName("v2:svg:10:20:222"))
        assertTrue(a.matches(Regex("v_[0-9a-f]{16}")))
    }

    @Test
    fun rasterImportLimits() {
        assertNull(ImportLimits.rejectRaster(6000, 4000))
        assertNull(ImportLimits.rejectRaster(10_000, 4000))
        assertNotNull(ImportLimits.rejectRaster(10_001, 100))
        assertNotNull("40 MP cap", ImportLimits.rejectRaster(8000, 8000))
        assertNotNull(ImportLimits.rejectRaster(0, 10))
        assertEquals(1, ImportLimits.sampleSize(4800, 3200))
        assertEquals(2, ImportLimits.sampleSize(10_000, 4000))
    }

    @Test
    fun svgImportRejectsEntitiesAndHugeFiles() {
        val ok = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="10" height="10"/></svg>"""
        assertNull(ImportLimits.rejectSvg(ok.length, ok))
        val bomb = """<?xml version="1.0"?><!DOCTYPE svg [<!ENTITY a "aaaa">]><svg>&a;</svg>"""
        assertNotNull(ImportLimits.rejectSvg(bomb.length, bomb))
        assertNotNull(ImportLimits.rejectSvg(3 * 1024 * 1024, ok))
    }
}

class FrameCorrectionsDiffTest {

    private fun part(id: String, l: Int, t: Int, r: Int, b: Int, anchor: FrameAnchor, fit: FrameFit) =
        FramePart(id, id, anchor, fit, l, t, r, b, listOf(FramePiece("$id.png", l, t, r, b)))

    private fun frame(vararg parts: FramePart) = AdaptiveFrame(sourceW = 1000, sourceH = 600, parts = parts.toList(), sourceKey = "k")

    @Test
    fun diffStoresOnlyUserDeviations() {
        val auto = frame(
            part("part0", 0, 0, 1000, 80, FrameAnchor.TOP, FrameFit.ENDS_TILE),
            part("part1", 860, 20, 980, 140, FrameAnchor.TOP_RIGHT, FrameFit.FIXED)
        )
        val edited = auto.copy(parts = listOf(auto.parts[0], auto.parts[1].copy(anchor = FrameAnchor.CENTER)))
        val diff = FrameCorrections.diff(auto, edited)
        org.junit.Assert.assertEquals(1, diff.size)
        org.junit.Assert.assertEquals(FrameAnchor.CENTER, diff.single().anchor)
        org.junit.Assert.assertEquals("without auto result everything counts", 2, FrameCorrections.diff(null, edited).size)
    }

    @Test
    fun unrelatedKeepsOtherVariantsCorrections() {
        val other = FrameCorrections.fromFrame(frame(part("x", 0, 500, 100, 600, FrameAnchor.BOTTOM_LEFT, FrameFit.FIXED)))
        val same = FrameCorrections.fromFrame(frame(part("y", 0, 0, 1000, 80, FrameAnchor.TOP, FrameFit.REPEAT)))
        val f = frame(part("part0", 0, 0, 1000, 82, FrameAnchor.TOP, FrameFit.ENDS_TILE))
        org.junit.Assert.assertEquals(other, FrameCorrections.unrelated(other + same, f))
    }
}
