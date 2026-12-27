package de.optibooth.camera

import de.optibooth.settings.LiveViewQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveViewSizeTest {

    @Test
    fun aSlowDeviceGetsSmallerStepByStepAndNeverNothing() {
        for (quality in LiveViewQuality.entries) {
            val sizes = (0..8).map { LiveViewSize.of(quality, it) }
            assertEquals("$quality must only get smaller", sizes.sortedByDescending { it.first }, sizes)
            assertEquals("$quality ends at a size every camera has", 640 to 480, sizes.last())
        }
        assertFalse("nothing below the smallest", LiveViewSize.canStepDown(LiveViewQuality.LOW, 0))
        assertTrue(LiveViewSize.canStepDown(LiveViewQuality.MEDIUM, 0))
        assertFalse(LiveViewSize.canStepDown(LiveViewQuality.MEDIUM, 3))
    }

    @Test
    fun onlyTheWorkPerFrameDecides() {
        assertFalse(LiveViewSize.isTooSlow(totalMs = 60 * 20L, frames = 60))
        assertTrue(LiveViewSize.isTooSlow(totalMs = 60 * 70L, frames = 60))
        assertFalse("no frames, no verdict", LiveViewSize.isTooSlow(0, 0))
    }
}
