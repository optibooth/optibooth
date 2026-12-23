package de.optibooth.render

import de.optibooth.settings.PhotoLook
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

class ImagingPipelineMathTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun capSampleSizeKeepsLongSideAtOrAboveCap() {
        // Sony A7 IV 33 MP → FULL cap 6000: full decode, then < 2x exact downscale
        assertEquals(1, ImageMath.capSampleSize(7008, 4672, 6000))
        // 60 MP → still ≥ 6000 after sampling
        assertEquals(1, ImageMath.capSampleSize(9504, 6336, 6000))
        assertEquals(2, ImageMath.capSampleSize(14000, 9000, 6000))
        assertEquals(4, ImageMath.capSampleSize(8000, 6000, 1920))
        assertEquals(1, ImageMath.capSampleSize(1000, 800, 1920))
        for ((w, h, cap) in listOf(Triple(7008, 4672, 6000), Triple(6000, 4000, 1920), Triple(20000, 100, 3840))) {
            val s = ImageMath.capSampleSize(w, h, cap)
            assertTrue(maxOf(w, h) / s >= cap)
            assertTrue(maxOf(w, h) / (s * 2) < cap)
        }
    }

    @Test
    fun fitScaleNeverUpscales() {
        assertEquals(1f, ImageMath.fitScale(4000, 3000, 6000), 0f)
        assertEquals(6000f / 7008f, ImageMath.fitScale(7008, 4672, 6000), 1e-6f)
    }

    /** Reference: where does stored pixel corner (x, y) of a w×h image land for each EXIF value? */
    private fun expected(o: Int, x: Float, y: Float, w: Float, h: Float): Pair<Float, Float> = when (o) {
        2 -> (w - x) to y
        3 -> (w - x) to (h - y)
        4 -> x to (h - y)
        5 -> y to x
        6 -> (h - y) to x
        7 -> (h - y) to (w - x)
        8 -> y to (w - x)
        else -> x to y
    }

    @Test
    fun orientationAffineMatchesExifSemanticsAndMirror() {
        val w = 40
        val h = 30
        for (o in 1..8) {
            for (mirror in listOf(false, true)) {
                for (scale in listOf(1f, 0.5f)) {
                    val a = ImageMath.orientationAffine(w, h, o, mirror, scale)
                    val swapped = o in 5..8
                    assertEquals((if (swapped) h else w) * scale, a.outW.toFloat(), 0.51f)
                    assertEquals((if (swapped) w else h) * scale, a.outH.toFloat(), 0.51f)
                    val uprightW = if (swapped) h.toFloat() else w.toFloat()
                    for ((x, y) in listOf(0f to 0f, 40f to 0f, 0f to 30f, 13f to 7f)) {
                        var (ex, ey) = expected(o, x, y, w.toFloat(), h.toFloat())
                        if (mirror) ex = uprightW - ex
                        assertEquals("o=$o m=$mirror x", ex * scale, a.mapX(x, y), 1e-3f)
                        assertEquals("o=$o m=$mirror y", ey * scale, a.mapY(x, y), 1e-3f)
                    }
                }
            }
        }
    }

    @Test
    fun fingerprintOfBytesAndFileAgree() {
        val small = ByteArray(1000) { it.toByte() }
        val big = ByteArray(300_000) { (it * 31).toByte() }
        for (bytes in listOf(small, big)) {
            val f = tmp.newFile().apply { writeBytes(bytes) }
            assertEquals(ImageMath.fingerprint(bytes), ImageMath.fingerprint(f))
        }
        val changedMiddleOnly = big.copyOf().also { it[150_000] = 99 }
        // middle bytes are not sampled (cheap); size and head/tail are
        assertEquals(ImageMath.fingerprint(big), ImageMath.fingerprint(changedMiddleOnly))
        val changedTail = big.copyOf().also { it[it.size - 1] = 7 }
        assertTrue(ImageMath.fingerprint(big) != ImageMath.fingerprint(changedTail))
    }

    // ---------------------------------------------------------------- looks

    private fun image(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = (x * 255 / (w - 1))
        val g = (y * 255 / (h - 1))
        val b = ((x + y) * 7) and 0xFF
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun shadeWhole(look: PhotoLook, px: IntArray, w: Int, h: Int, vignette: Boolean): IntArray {
        val out = IntArray(px.size)
        LookMath.shade(look, px, w, h, 0, 0, h, out, vignette, LookMath.bloomOffset(w, h))
        return out
    }

    @Test
    fun lookNoneIsIdentityAndAlphaIsPreserved() {
        val px = image(16, 12)
        assertArrayEquals(px, shadeWhole(PhotoLook.NONE, px, 16, 12, true))
        for (look in PhotoLook.entries) {
            shadeWhole(look, px, 16, 12, true).forEach { assertEquals(0xFF, it ushr 24) }
        }
    }

    @Test
    fun bandedCpuPathEqualsWholeImage() {
        val w = 37
        val h = 53
        val px = image(w, h)
        for (look in PhotoLook.entries) {
            val whole = shadeWhole(look, px, w, h, vignette = true)
            val off = LookMath.bloomOffset(w, h)
            val halo = LookMath.haloRows(look, off)
            val banded = IntArray(px.size)
            var y0 = 0
            while (y0 < h) {
                val y1 = minOf(h, y0 + 8)
                val hy0 = maxOf(0, y0 - halo)
                val hy1 = minOf(h, y1 + halo)
                val src = px.copyOfRange(hy0 * w, hy1 * w)
                val out = IntArray(w * (y1 - y0))
                LookMath.shade(look, src, w, h, hy0, y0, y1, out, true, off)
                out.copyInto(banded, y0 * w)
                y0 = y1
            }
            assertArrayEquals("banded == whole for $look", whole, banded)
        }
    }

    @Test
    fun vignetteCanBeDisabledForCollageSlots() {
        val w = 20
        val h = 20
        val gray = IntArray(w * h) { 0xFF808080.toInt() }
        val on = shadeWhole(PhotoLook.WARM_GOLD, gray, w, h, vignette = true)
        val off = shadeWhole(PhotoLook.WARM_GOLD, gray, w, h, vignette = false)
        // corner darker with vignette, uniform without
        assertTrue((on[0] shr 16 and 0xFF) < (on[w * 10 + 10] shr 16 and 0xFF))
        assertEquals(off[0], off[w * 10 + 10])
    }

    @Test
    fun bloomOffsetScalesWithImageSoPreviewMatchesPrint() {
        assertEquals(6, LookMath.bloomOffset(1500, 1000))
        assertEquals(24, LookMath.bloomOffset(6000, 4000))
        assertEquals(1, LookMath.bloomOffset(80, 60))
        // relative tap distance stays ~constant between a preview and a print decode
        val preview = LookMath.bloomOffset(960, 640) / 640f
        val print = LookMath.bloomOffset(6000, 4000) / 4000f
        assertTrue(abs(preview - print) < 0.0015f)
    }
}
