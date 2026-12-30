package de.optibooth.ui.components

import de.optibooth.settings.Occasion
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import de.optibooth.camera.CameraLooks
import de.optibooth.settings.CameraLook
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.SkinSmoothing
import de.optibooth.settings.OptiboothSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookQuickControlStateTest {

    private companion object {
        const val NONE = "None"
        const val RANDOM = "Random"
    }

    private val frames = listOf(
        FrameOption("none", "No frame", null),
        FrameOption("random", "Random", null),
        FrameOption("custom_2.svg", "Custom #2", null),
        FrameOption("custom_3.svg", "Custom #3", null)
    )

    @Test
    fun pillSummaryDefaultsAreInactive() {
        val summary = LookQuickControlState.pillSummary(OptiboothSettings(selectedFrameId = "none"), frames, RANDOM)
        assertNull(summary.lookLabel)
        assertNull(summary.frameLabel)
        assertFalse(summary.hasActiveCustomisation)
    }

    @Test
    fun pillSummaryFlagsCustomisationWhenAnyFieldChanged() {
        val s1 = OptiboothSettings(selectedFrameId = "none", photoLook = PhotoLook.VINTAGE_FILM)
        val s2 = OptiboothSettings(selectedFrameId = "custom_3.svg")
        val s4 = OptiboothSettings(selectedFrameId = "random")

        assertEquals(PhotoLook.VINTAGE_FILM.labelRes, LookQuickControlState.pillSummary(s1, frames, RANDOM).lookLabel)
        assertEquals("Custom #3", LookQuickControlState.pillSummary(s2, frames, RANDOM).frameLabel)
        assertEquals("Random", LookQuickControlState.pillSummary(s4, frames, RANDOM).frameLabel)
    }

    @Test
    fun templateBelongsToThePillAboveTheShutterOnly() {
        val collage = OptiboothSettings(selectedFrameId = "none", captureMode = CaptureMode.STRIP_3)
        assertFalse(
            "the look pill must not repeat the template",
            LookQuickControlState.pillSummary(collage, frames, RANDOM).hasActiveCustomisation
        )
        assertEquals("resetting the look must keep the template", CaptureMode.STRIP_3, LookQuickControlState.resetSettings(collage).captureMode)
    }

    @Test
    fun pillSummaryUsesUnknownFrameFallbackWhenIdMissing() {
        val s = OptiboothSettings(selectedFrameId = "custom_12345.png")
        val summary = LookQuickControlState.pillSummary(s, frames, RANDOM)
        assertNull("unknown frame id yields no label", summary.frameLabel)
        assertTrue("still flagged active via selection != none", summary.hasActiveCustomisation)
    }

    @Test
    fun pillEndsLeftOfTheCenteredShutter() {
        val start = 24
        val clearance = 60 // half a 96 dp shutter + 12 dp gap
        for (screen in listOf(600, 768, 1200)) {
            val width = LookQuickControlState.pillMaxWidth(available = screen - start, start = start, clearance = clearance)
            assertEquals("$screen dp: right edge must keep clear of the shutter", screen / 2 - clearance, start + width)
        }
        assertEquals("never negative on tiny widths", 0, LookQuickControlState.pillMaxWidth(80, start, clearance))
    }

    @Test
    fun quickControlFramesPrependsNoneAndRandomInOrder() {
        val reordered = frames.filter { it.id != "none" && it.id != "random" }
        val ordered = LookQuickControlState.quickControlFrames(reordered, OptiboothSettings(), NONE, RANDOM)
        assertEquals("none", ordered[0].id)
        assertEquals("random", ordered[1].id)
        assertEquals(
            "preserves rest",
            listOf("custom_2.svg", "custom_3.svg"),
            ordered.drop(2).map { it.id }
        )
    }

    @Test
    fun quickControlFramesKeepsExistingNoneRandomOptions() {
        val ordered = LookQuickControlState.quickControlFrames(frames, OptiboothSettings(), NONE, RANDOM)
        assertEquals("none", ordered.first().id)
        assertEquals("random", ordered[1].id)
        assertEquals(frames.size, ordered.size)
    }

    @Test
    fun guestsSeeTheFramesOfTheEvent() {
        val all = frames + FrameOption("design_star", "Star", null, listOf(Occasion.CHRISTMAS)) + FrameOption("design_rings", "Rings", null, listOf(Occasion.WEDDING))
        fun offered(s: OptiboothSettings) = LookQuickControlState.quickControlFrames(all, s, NONE, RANDOM).map { it.id }.filter { it.startsWith("design_") }
        assertEquals(listOf("design_rings"), offered(OptiboothSettings(occasion = Occasion.WEDDING)))
        assertEquals("the chosen one stays visible", listOf("design_star", "design_rings"), offered(OptiboothSettings(occasion = Occasion.WEDDING, selectedFrameId = "design_star")))
    }

    @Test
    fun quickControlFramesProvidesFallbackWhenEmpty() {
        val ordered = LookQuickControlState.quickControlFrames(emptyList(), OptiboothSettings(), NONE, RANDOM)
        assertEquals(listOf("none", "random"), ordered.map { it.id })
        assertEquals(listOf(NONE, RANDOM), ordered.map { it.label })
    }

    @Test
    fun resetSettingsClearsLookAndFrame() {
        val before = OptiboothSettings(
            photoLook = PhotoLook.WARM_GOLD,
            selectedFrameId = "custom_3.svg",
            captureMode = CaptureMode.STRIP_3,
            frameText = "keep me"
        )
        val after = LookQuickControlState.resetSettings(before)
        assertEquals(PhotoLook.NONE, after.photoLook)
        assertEquals("none", after.selectedFrameId)
        assertEquals(CaptureMode.STRIP_3, after.captureMode)
        assertEquals("other fields preserved", "keep me", after.frameText)
    }

    private val camera = CameraLooks(listOf(CameraLook.STANDARD, CameraLook.FILM), SkinSmoothing.entries)

    @Test
    fun thereIsOneLookAtATime() {
        val film = LookQuickControlState.withCameraLook(OptiboothSettings(photoLook = PhotoLook.WARM_GOLD), CameraLook.FILM)
        assertEquals("a look of the app on top of the camera's would tint the photo twice", PhotoLook.NONE, film.photoLook)
        val gold = LookQuickControlState.withPhotoLook(film, PhotoLook.WARM_GOLD)
        assertEquals(CameraLook.STANDARD, gold.cameraLook)
        assertEquals("a camera never touched from here keeps its own look", null, LookQuickControlState.withPhotoLook(OptiboothSettings(), PhotoLook.WARM_GOLD).cameraLook)
    }

    @Test
    fun cameraLooksShowOnlyWithACameraThatHasThem() {
        val settings = OptiboothSettings(cameraLook = CameraLook.FILM)
        assertEquals(CameraLook.FILM.labelRes, LookQuickControlState.pillSummary(settings, emptyList(), RANDOM, camera).lookLabel)
        assertEquals(null, LookQuickControlState.pillSummary(settings, emptyList(), RANDOM).lookLabel)
        assertEquals(listOf(CameraLook.FILM), LookQuickControlState.cameraLookChoices(camera))
    }

    @Test
    fun resetAlsoClearsWhatTheCameraDoes() {
        val after = LookQuickControlState.resetSettings(OptiboothSettings(cameraLook = CameraLook.FILM, skinSmoothing = SkinSmoothing.HIGH))
        assertEquals(CameraLook.STANDARD to SkinSmoothing.OFF, after.cameraLook to after.skinSmoothing)
    }
}
