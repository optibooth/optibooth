package de.optibooth.camera

import de.optibooth.camera.driver.sony.SonyBurst
import de.optibooth.settings.BOOMERANG_SEC_RANGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoomerangMathTest {

    @Test
    fun sequenceRunsForwardThenBackwardWithoutDoubleTurningPoints() {
        assertEquals(listOf(0, 1, 2, 3, 2, 1, 0), BoomerangMath.sequence(4, loops = 1))
        assertEquals(listOf(0, 1, 2, 1, 0, 1, 2, 1, 0), BoomerangMath.sequence(3, loops = 2))
        assertEquals(listOf(0, 0, 0), BoomerangMath.sequence(1, loops = 3))
        assertTrue(BoomerangMath.sequence(0).isEmpty())
    }

    @Test
    fun playbackIsFasterThanCaptureWithinBounds() {
        assertEquals(23, BoomerangMath.playbackFps(30, 2000))
        assertEquals(15, BoomerangMath.playbackFps(10, 2000))
        assertEquals(30, BoomerangMath.playbackFps(60, 2000))
    }

    @Test
    fun aBurstIsDenseEnoughWhateverItsLength() {
        assertEquals(listOf(4, 8, 12), BOOMERANG_SEC_RANGE.map { BoomerangMath.minPhotos(it * 1000L) })
        assertTrue("a camera with 10 photos a second reaches its limit of photos before the longest clip ends", BOOMERANG_SEC_RANGE.last * 10 <= SonyBurst.MAX_PHOTOS)
    }

    @Test
    fun videoSizeKeepsAspectOnMacroblockGrid() {
        assertEquals(1024 to 688, BoomerangMath.videoSize(1024, 680))
        assertEquals(1024 to 768, BoomerangMath.videoSize(1920, 1440))
        assertEquals(768 to 1024, BoomerangMath.videoSize(1440, 1920))
        val (w, h) = BoomerangMath.videoSize(640, 480)
        assertEquals(640, w); assertEquals(480, h)
        assertTrue(w % 16 == 0 && h % 16 == 0)
    }
}
