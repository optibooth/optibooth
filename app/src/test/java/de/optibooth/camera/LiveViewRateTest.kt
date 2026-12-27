package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveViewRateTest {

    @Test
    fun `does not let the camera slow down in a dim room`() {
        assertEquals(30..30, LiveViewRate.choose(listOf(10..10, 15..15, 24..24, 10..30, 15..30, 30..30, 60..60)))
    }

    @Test
    fun `takes the range with more light if it is still fluent`() {
        assertEquals(24..30, LiveViewRate.choose(listOf(15..30, 24..30, 30..30)))
    }

    @Test
    fun `leaves it to the camera if nothing fits`() {
        assertNull(LiveViewRate.choose(listOf(7..15, 15..30)))
        assertNull(LiveViewRate.choose(emptyList()))
    }

    @Test
    fun `notices when the rate cuts the exposure short`() {
        assertTrue(LiveViewRate.isLimiting(33_279_997, 30..30))
        assertFalse(LiveViewRate.isLimiting(16_666_667, 30..30))
        assertFalse(LiveViewRate.isLimiting(33_279_997, 24..30))
        assertTrue(LiveViewRate.fits(33_279_997, 30..30))
        assertFalse(LiveViewRate.fits(79_999_995, 30..30))
    }

    @Test
    fun `knows cameras that never expose longer`() {
        assertTrue(LiveViewRate.allowsLongerExposure(listOf(15..15, 10..30, 30..30)))
        assertFalse(LiveViewRate.allowsLongerExposure(listOf(15..15, 24..24, 30..30)))
    }

    @Test
    fun `an exposure is steady once it stops changing`() {
        val steady = listOf(33_000_000L, 60_000_000L, 80_000_000L, 80_100_000L, 79_900_000L)
            .fold(null as LiveExposure?) { before, time -> LiveExposure.next(before, time) }
        assertEquals(LiveExposure(79_900_000L, 3), steady)
    }
}
