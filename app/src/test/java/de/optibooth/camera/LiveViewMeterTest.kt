package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveViewMeterTest {
    private val meter = LiveViewMeter()

    /** One window at [fps]; true if the last frame completed it. */
    private fun run(fps: Int, delayMs: Long): Boolean {
        var done = false
        repeat(LiveViewMeter.WINDOW) { i ->
            assertFalse(done)
            val taken = 5_000_000_000L + i * 1_000_000_000L / fps
            done = meter.add(taken, taken + delayMs * 1_000_000)
        }
        return done
    }

    @Test
    fun `measures rate and delay`() {
        assertTrue(run(fps = 15, delayMs = 90))
        assertEquals(15.0, meter.latest!!.framesPerSecond, 0.01)
        assertEquals(90L, meter.latest!!.delayMs)
    }

    @Test
    fun `starts over with every window`() {
        run(fps = 15, delayMs = 90)
        run(fps = 30, delayMs = 40)
        assertEquals(30.0, meter.latest!!.framesPerSecond, 0.01)
        assertEquals(40L, meter.latest!!.delayMs)
    }

    @Test
    fun `no delay if the camera uses another clock`() {
        run(fps = 30, delayMs = 3_600_000)
        assertEquals(30.0, meter.latest!!.framesPerSecond, 0.01)
        assertNull(meter.latest!!.delayMs)
    }
}
