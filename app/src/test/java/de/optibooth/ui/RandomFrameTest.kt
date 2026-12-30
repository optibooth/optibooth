package de.optibooth.ui

import de.optibooth.render.FrameAssignment
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.randomPool
import de.optibooth.settings.Occasion
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class RandomFrameTest {
    private val frames = listOf(
        FrameOption("none", "", null), FrameOption("random", "", null),
        FrameOption("design_star", "", null, listOf(Occasion.CHRISTMAS)), FrameOption("design_rings", "", null, listOf(Occasion.WEDDING, Occasion.BIRTHDAY)),
        FrameOption("custom_own.png", "", File("custom_own.png"))
    )

    private fun pool(occasion: Occasion, vararg mix: String) = frames.randomPool(mix.toSet(), occasion).map { it.id }

    @Test
    fun framesOfAnotherEventNeverTurnUpByChance() {
        assertEquals(listOf("design_star", "custom_own.png"), pool(Occasion.CHRISTMAS))
        assertEquals(listOf("design_rings", "custom_own.png"), pool(Occasion.BIRTHDAY))
        assertEquals("own frames suit every event", listOf("custom_own.png"), pool(Occasion.PARTY))
    }

    @Test
    fun theMixDecides() {
        assertEquals(listOf("design_star"), pool(Occasion.WEDDING, "design_star"))
        assertEquals("a mix of deleted frames is none", listOf("design_star", "custom_own.png"), pool(Occasion.CHRISTMAS, "custom_gone.png"))
        assertEquals("design_star", FrameAssignment.drawn("random", 0, pool(Occasion.WEDDING, "design_star"), 1L))
        assertEquals("a chosen frame stays", "custom_own.png", FrameAssignment.drawn("custom_own.png", 0, pool(Occasion.PARTY), 1L))
    }
}
