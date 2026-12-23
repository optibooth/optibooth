package de.optibooth.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMathDecodeSizeTest {

    @Test
    fun sampledDecodeAloneCanHoldAlmostFourTimesTheTargetPixels() {
        // why decodeUpright scales inside the decoder: 33 MP Sony JPEG into a 3000 px output
        val sample = ImageMath.capSampleSize(7008, 4672, 3000)
        assertEquals(2, sample)
        val sampledPixels = (7008L / sample) * (4672L / sample)
        val targetPixels = 3000L * 2000L
        assertTrue(sampledPixels > 1.3 * targetPixels)
    }

    @Test
    fun densityScalingLandsTheDecodeOnTheTarget() {
        val sample = ImageMath.capSampleSize(7008, 4672, 3000)
        val (from, to) = ImageMath.densityScaling(7008 / sample, 3000)!!
        val decodedLong = Math.round(7008.0 / sample * to / from)
        assertEquals(3000L, decodedLong)
    }

    @Test
    fun noDensityScalingWhenTheSampledDecodeAlreadyFits() {
        assertNull(ImageMath.densityScaling(1024, 1024))
        assertNull(ImageMath.densityScaling(800, 1024))
        assertNull(ImageMath.densityScaling(0, 1024))
    }

    @Test
    fun fitSizeNeverUpscalesAndKeepsAspect() {
        assertEquals(3000 to 2000, ImageMath.fitSize(6000, 4000, 3000))
        assertEquals(2000 to 3000, ImageMath.fitSize(4000, 6000, 3000))
        assertEquals(800 to 600, ImageMath.fitSize(800, 600, 3000))
        assertEquals(3000 to 1, ImageMath.fitSize(30000, 3, 3000))
    }
}
