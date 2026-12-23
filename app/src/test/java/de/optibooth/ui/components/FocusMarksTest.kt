package de.optibooth.ui.components

import de.optibooth.camera.FocusArea
import de.optibooth.render.ViewfinderCrop
import de.optibooth.ui.AfStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusMarksTest {
    private val area = FocusArea(0.25f, 0.5f, 0.1f, 0.2f)

    @Test
    fun theMarkFollowsTheMirroredAndCroppedPicture() {
        // 3:2 picture in a square slot: 300 px wide, 50 px cut off left and right
        val image = ViewfinderCrop.imageRect(200f, 200f, 1.5f)
        val plain = area.rectOn(image, mirrored = false)
        assertEquals(25f, plain.center.x, 0.01f)
        assertEquals(100f, plain.center.y, 0.01f)
        assertEquals(30f, plain.width, 0.01f)
        assertEquals(40f, plain.height, 0.01f)
        assertEquals("the viewfinder is a mirror, the camera's coordinates are not", 175f, area.rectOn(image, mirrored = true).center.x, 0.01f)
    }

    @Test
    fun nothingIsMarkedWithoutPositionOrFocus() {
        assertTrue(focusMarksVisible(AfStatus.FOCUSING, listOf(area)))
        assertTrue(focusMarksVisible(AfStatus.SUCCESS, listOf(area)))
        assertFalse(focusMarksVisible(AfStatus.SUCCESS, emptyList()))
        assertFalse("a missed focus must not look like a hit", focusMarksVisible(AfStatus.FAILED, listOf(area)))
        assertFalse(focusMarksVisible(null, listOf(area)))
    }
}
