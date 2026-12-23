package de.optibooth.render

import de.optibooth.render.SmartCropProcessor.CropBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiGpuPrototypesTest {

    @Test
    fun smartCropWithoutFacesFallsBackToCenter() {
        val crop = SmartCropProcessor.computeFaceAwareCropBounds(
            srcW = 1500,
            srcH = 1000,
            dstW = 500,
            dstH = 1000,
            faceBoxes = emptyList()
        )
        assertEquals(500, crop.width)
        assertEquals(1000, crop.height)
        assertEquals(500, crop.left)
        assertEquals(1000, crop.right)
    }

    @Test
    fun smartCropHorizontalShiftsTowardFace() {
        val leftFace = CropBounds(left = 100, top = 200, right = 300, bottom = 450)
        val crop = SmartCropProcessor.computeFaceAwareCropBounds(
            srcW = 1500,
            srcH = 1000,
            dstW = 500,
            dstH = 1000,
            faceBoxes = listOf(leftFace)
        )
        assertEquals(500, crop.width)
        assertTrue(crop.left <= leftFace.left)
        assertTrue(crop.right >= leftFace.right)
    }

    @Test
    fun smartCropVerticalPreservesHeadroomForHighFace() {
        val topFace = CropBounds(left = 400, top = 80, right = 600, bottom = 280)
        val crop = SmartCropProcessor.computeFaceAwareCropBounds(
            srcW = 1000,
            srcH = 1500,
            dstW = 1000,
            dstH = 500,
            faceBoxes = listOf(topFace)
        )
        assertEquals(500, crop.height)
        assertEquals(0, crop.top)
        assertTrue(crop.bottom >= topFace.bottom)
    }
}
