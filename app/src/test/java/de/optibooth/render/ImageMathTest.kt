package de.optibooth.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ImageMathTest {

    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun lum(p: Int) = p and 0xFF

    @Test
    fun coverSampleNeverUndershootsTarget() {
        // 6000x4000 source into a 1016x813 slot → 4000/813 = 4.9 → sample 4 (1500x1000 ≥ target)
        assertEquals(4, ImageMath.coverSampleSize(6000, 4000, 1016, 813))
        // equal size → no sampling
        assertEquals(1, ImageMath.coverSampleSize(1000, 800, 1000, 800))
        // smaller source → no sampling (upscale handled by final resample)
        assertEquals(1, ImageMath.coverSampleSize(800, 600, 1600, 1200))
        for ((sw, sh, tw, th) in listOf(listOf(5760, 3840, 2832, 1888), listOf(3000, 2000, 640, 640), listOf(4000, 3000, 999, 997))) {
            val s = ImageMath.coverSampleSize(sw, sh, tw, th)
            assertTrue(sw / s >= tw && sh / s >= th)
        }
    }

    @Test
    fun halvingStepsStopBeforeUndershoot() {
        assertEquals(2, ImageMath.halvingSteps(4000, 3000, 1000, 700)) // 4000→2000→1000
        assertEquals(0, ImageMath.halvingSteps(1500, 1000, 1000, 700))
        assertEquals(0, ImageMath.halvingSteps(100, 100, 200, 200))
    }

    @Test
    fun unsharpMaskKeepsFlatAreasAndAlpha() {
        val w = 40
        val h = 30
        val src = IntArray(w * h) { (0x80 shl 24) or (120 shl 16) or (60 shl 8) or 200 }
        val out = ImageMath.unsharpMask(src, w, h)
        assertArrayEquals(src, out)
    }

    @Test
    fun unsharpMaskIncreasesEdgeContrast() {
        val w = 32
        val h = 16
        val src = IntArray(w * h) { i -> if (i % w < w / 2) gray(80) else gray(170) }
        val out = ImageMath.unsharpMask(src, w, h, amount = 0.8f)
        val row = 8 * w
        // dark side next to the edge gets darker, bright side brighter (overshoot = acutance)
        assertTrue(lum(out[row + w / 2 - 1]) < 80)
        assertTrue(lum(out[row + w / 2]) > 170)
        // far from the edge: unchanged
        assertEquals(80, lum(out[row + 2]))
        assertEquals(170, lum(out[row + w - 3]))
    }

    @Test
    fun bandedProcessingMatchesSingleFrame() {
        val w = 57
        val h = 301
        val rnd = Random(42)
        val src = IntArray(w * h) { (0xFF shl 24) or rnd.nextInt(0x1000000) }
        val single = ImageMath.unsharpMask(src, w, h, radius = 1, amount = 0.6f, threshold = 2, bandHeight = h, parallel = false)
        val banded = ImageMath.unsharpMask(src, w, h, radius = 1, amount = 0.6f, threshold = 2, bandHeight = 16, parallel = true)
        assertArrayEquals(single, banded)
        val bandedR2 = ImageMath.unsharpMask(src, w, h, radius = 2, amount = 0.6f, threshold = 2, bandHeight = 7, parallel = true)
        val singleR2 = ImageMath.unsharpMask(src, w, h, radius = 2, amount = 0.6f, threshold = 2, bandHeight = h, parallel = false)
        assertArrayEquals(singleR2, bandedR2)
    }
}
