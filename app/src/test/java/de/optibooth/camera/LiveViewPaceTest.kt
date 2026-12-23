package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveViewPaceTest {
    private var now = 0L
    private val pace = LiveViewPace { now }

    private fun frameAfter(ms: Long): LiveViewPace.Stall? {
        now += ms
        return pace.frame(wallClockMs = now)
    }

    @Test
    fun aVisibleStallNamesWhatTheSessionWasDoing() {
        assertNull("the first frame has no predecessor", frameAfter(5_000))
        assertNull("normal pace", frameAfter(40))
        pace.during("focus")
        val stall = frameAfter(405)!!
        assertEquals(405L, stall.ms)
        assertEquals("focus", stall.during)
        assertEquals("nothing else was going on: late from the body or a busy tablet", "waiting for the frame", frameAfter(300)!!.during)
        assertEquals(listOf(405L, 300L), pace.stalls.map { it.ms })
    }

    @Test
    fun photosAndPausesAreNoStalls() {
        frameAfter(0)
        pace.during("focus")
        pace.during(LiveViewPace.PHOTO)
        assertNull(frameAfter(1_500))
        pace.pause()
        assertNull(frameAfter(60_000))
        assertTrue(pace.stalls.isEmpty())
    }
}
