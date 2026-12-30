package de.optibooth.ui.components

import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.Occasion
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.settings.FrameMix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FrameChoiceTest {
    private val single = OptiboothSettings(captureMode = CaptureMode.SINGLE, selectedFrameId = "design_a", frameColor = CollageColor.NIGHT)
    private val frames = listOf(
        FrameOption("none", "", null), FrameOption("random", "", null), FrameOption("design_a", "", null, listOf(Occasion.PARTY), paper = 1),
        FrameOption("design_b", "", null, listOf(Occasion.PARTY)), FrameOption("custom_c.png", "", File("custom_c.png"))
    )

    @Test
    fun aCollageCanGoWithoutTheFrameOfTheSinglePhotos() {
        val collage = single.copy(captureMode = CaptureMode.STORY_3)
        assertEquals("off until somebody wants it", "none", FrameChoice.shown(collage))
        val framed = FrameChoice.select(collage, "design_b")
        assertEquals("design_b", FrameChoice.shown(framed))
        val without = FrameChoice.select(framed, "none")
        assertEquals("none", FrameChoice.shown(without))
        assertEquals("the single photo keeps its frame", "design_b", FrameChoice.shown(without.copy(captureMode = CaptureMode.SINGLE)))
    }

    @Test
    fun aSinglePhotoDoesNotDecideAboutCollages() {
        assertFalse(FrameChoice.select(single, "design_b").framesOnCollages)
        assertEquals("none", FrameChoice.shown(FrameChoice.select(single, "none")))
        val collagesFramed = single.copy(framesOnCollages = true)
        assertTrue(FrameChoice.select(collagesFramed, "none").framesOnCollages)
    }

    @Test
    fun aMotifHasNoPlaceForAFrame() {
        assertFalse(FrameChoice.isPossible(CaptureMode.SHAPE_HEART))
        assertTrue(FrameChoice.isPossible(CaptureMode.STORY_3))
        assertEquals(null, nextFrameId(single.copy(framesOnCollages = true), frames, CaptureMode.SHAPE_HEART, 1L, 0))
    }

    @Test
    fun theNextPhotoWearsTheChosenColor() {
        assertEquals("design_a@NIGHT", nextFrameId(single, frames, CaptureMode.SINGLE, 1L, 0))
        assertEquals("uploads have no color to change", "custom_c.png", nextFrameId(single.copy(selectedFrameId = "custom_c.png"), frames, CaptureMode.SINGLE, 1L, 0))
        assertEquals("a deleted frame", null, nextFrameId(single.copy(selectedFrameId = "design_gone"), frames, CaptureMode.SINGLE, 1L, 0))
        val random = nextFrameId(single.copy(selectedFrameId = "random"), frames, CaptureMode.SINGLE, 1L, 0)
        assertTrue("$random", random in setOf("design_a@NIGHT", "design_b@NIGHT", "custom_c.png"))
        assertEquals(listOf("design_a@NIGHT"), framesOnShow(single, frames))
    }

    @Test
    fun onlyFramesWithPaperOfferColors() {
        assertTrue(FrameChoice.wearsColor("design_a@NIGHT", frames))
        assertTrue(FrameChoice.wearsColor("random", frames))
        for (id in listOf("none", "design_b", "custom_c.png")) assertFalse(id, FrameChoice.wearsColor(id, frames))
    }

    @Test
    fun theMixFollowsTheEventUntilItIsChanged() {
        val event = setOf("a", "b")
        assertEquals(setOf("b"), FrameMix.toggled(event, "a", event))
        assertEquals("all of the event again", emptySet<String>(), FrameMix.toggled(setOf("b"), "a", event))
        assertEquals("the last one stays", setOf("b"), FrameMix.toggled(setOf("b"), "b", event))
        assertEquals("one of another event", setOf("a", "b", "c"), FrameMix.toggled(event, "c", event))
    }
}
