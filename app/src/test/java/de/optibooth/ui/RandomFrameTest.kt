package de.optibooth.ui

import de.optibooth.render.frame.FrameOption
import org.junit.Assert.assertEquals
import org.junit.Test

class RandomFrameTest {
    private val frames = listOf(
        FrameOption("none", "", null), FrameOption("random", "", null),
        FrameOption("custom_own.png", "", null), FrameOption("custom_bundled_santa.png", "", null),
        FrameOption("custom_bundled_fireworks.png", "", null, inRandom = false)
    )

    @Test
    fun framesOfAnotherEventNeverTurnUpByChance() {
        assertEquals(setOf("custom_own.png", "custom_bundled_santa.png"), CaptureSessionController.randomFramePool(emptySet(), frames))
    }

    @Test
    fun theMixDecidesAlsoForSinglePhotos() {
        val mix = setOf("custom_bundled_fireworks.png")
        val pool = CaptureSessionController.randomFramePool(mix, frames)
        assertEquals(mix, pool)
        assertEquals("custom_bundled_fireworks.png", CaptureSessionController.resolveActiveFrameId("random", pool))
        assertEquals("a chosen frame stays", "custom_own.png", CaptureSessionController.resolveActiveFrameId("custom_own.png", pool))
    }
}
