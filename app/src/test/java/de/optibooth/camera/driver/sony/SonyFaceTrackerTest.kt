package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonyFaceTrackerTest {
    private val tracker = SonyFaceTracker()

    private fun face(x: Float, y: Float) = FocusArea(x, y, 0.08f, 0.12f)
    private fun eye(x: Float, y: Float, size: Float = 0.025f) = FocusArea(x, y, size, size * 1.5f, sharp = true)

    @Test
    fun theFrameKeepsTheSizeOfTheFaceWhenTheBodySwitchesToTheEye() {
        tracker.update(listOf(face(0.5f, 0.5f)))
        val sharp = tracker.update(listOf(eye(0.51f, 0.48f))).single()
        assertEquals("only the colour may change, not the frame", FocusArea(0.5f, 0.5f, 0.08f, 0.12f, sharp = true), sharp)

        val moved = tracker.update(listOf(eye(0.55f, 0.48f))).single()
        assertEquals(0.54f, moved.x, 0.001f)
        assertEquals(0.08f, moved.width, 0.001f)
    }

    @Test
    fun theFrameGrowsWithAGuestWhoComesCloser() {
        tracker.update(listOf(face(0.5f, 0.5f)))
        tracker.update(listOf(eye(0.5f, 0.5f)))
        tracker.update(listOf(eye(0.5f, 0.5f, size = 0.035f)))
        assertEquals(0.16f, tracker.update(listOf(eye(0.5f, 0.5f, size = 0.05f))).single().width, 0.001f)
    }

    @Test
    fun theWholeFaceReplacesTheEyeAgainWhenTheFocusIsLost() {
        tracker.update(listOf(face(0.5f, 0.5f)))
        tracker.update(listOf(eye(0.5f, 0.5f)))
        assertEquals(face(0.52f, 0.5f), tracker.update(listOf(face(0.52f, 0.5f))).single())
    }

    @Test
    fun everyGuestKeepsTheOwnFrameAndState() {
        tracker.update(listOf(face(0.3f, 0.5f), face(0.7f, 0.4f)))
        val (right, left) = tracker.update(listOf(eye(0.7f, 0.39f), face(0.31f, 0.5f)))
        assertTrue(right.sharp)
        assertEquals(0.7f, right.x, 0.001f)
        assertEquals(0.08f, right.width, 0.001f)
        assertFalse("the camera reports sharpness per person", left.sharp)
        assertEquals(0.31f, left.x, 0.001f)
    }

    @Test
    fun aNewFarFaceIsNotTakenForAnEye() {
        tracker.update(listOf(face(0.2f, 0.5f)))
        assertEquals(0.03f, tracker.update(listOf(FocusArea(0.8f, 0.5f, 0.03f, 0.045f))).single().width, 0.001f)
    }
}
