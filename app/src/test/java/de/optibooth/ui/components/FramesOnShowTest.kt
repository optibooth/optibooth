package de.optibooth.ui.components

import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.Occasion
import de.optibooth.settings.OptiboothSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FramesOnShowTest {

    private val frames = listOf(
        FrameOption("none", "No frame", null),
        FrameOption("random", "Random", null),
        FrameOption("leaves", "Leaves", File("leaves.png")),
        FrameOption("santa", "Santa", File("santa.png"), listOf(Occasion.CHRISTMAS))
    )

    private fun shown(frame: String, mix: Set<String> = emptySet(), mode: CaptureMode = CaptureMode.SINGLE) =
        framesOnShow(OptiboothSettings(selectedFrameId = frame, collageFramePool = mix, captureMode = mode), frames)

    @Test
    fun showsWhatThePhotosWillGet() {
        assertEquals(listOf("leaves"), shown("leaves"))
        assertEquals("the mix of the event takes turns", listOf("santa"), shown("random", setOf("santa")))
        assertEquals("without a mix only what fits any event", listOf("leaves"), shown("random"))
        assertEquals(emptyList<String>(), shown("none"))
        assertEquals("a deleted frame", emptyList<String>(), shown("gone"))
        assertEquals("shapes have no frame", emptyList<String>(), shown("leaves", mode = CaptureMode.SHAPE_HEART))
    }
}
