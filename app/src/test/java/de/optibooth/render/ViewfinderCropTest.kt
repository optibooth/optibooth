package de.optibooth.render

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ViewfinderCropTest {

    @Test
    fun sameRatioNeedsNoGuide() {
        assertNull(ViewfinderCrop.keepRect(1500f, 1000f, 1.5f, 1.5f))
    }

    @Test
    fun squareSlotOn3by2CameraKeepsCenteredSquare() {
        // stage 1500x1000 shows the whole 3:2 frame; 1:1 slot keeps the centered 1000x1000
        val r = ViewfinderCrop.keepRect(1500f, 1000f, 1.5f, 1f)
        assertNotNull(r)
        assertEquals(250f, r!![0], 0.5f)
        assertEquals(0f, r[1], 0.5f)
        assertEquals(1250f, r[2], 0.5f)
        assertEquals(1000f, r[3], 0.5f)
    }

    @Test
    fun portraitSlotOnWideTabletStage() {
        // 16:10 stage (1600x1000) center-crops the 3:2 image; a 3:4 slot keeps 750x1000 in the middle
        val r = ViewfinderCrop.keepRect(1600f, 1000f, 1.5f, 0.75f)!!
        assertEquals(1600f / 2 - 375f * (1600f / 1500f), r[0], 1f)
        assertEquals(0f, r[1], 0.5f)
        assertEquals(1000f, r[3], 0.5f)
    }

    @Test
    fun cropOutsideVisibleStageIsNotShown() {
        // 16:10 stage already hides more than a 1.55 slot would cut → no guide
        assertNull(ViewfinderCrop.keepRect(1600f, 1000f, 1.5f, 1.55f))
    }

    @Test
    fun ratioLabels() {
        assertEquals("1:1", ViewfinderCrop.ratioLabel(1f))
        assertEquals("3:4", ViewfinderCrop.ratioLabel(0.75f))
        assertEquals("3:2", ViewfinderCrop.ratioLabel(1.5f))
        assertEquals("1.7:1", ViewfinderCrop.ratioLabel(1.66f))
    }

    @Test
    fun slotRectIsUnclippedAndMatchesSlotRatio() {
        // 16:10 stage, 3:2 image → displayed image 1600x1066.7, centered (overflows top/bottom)
        val img = ViewfinderCrop.imageRect(1600f, 1000f, 1.5f)
        assertEquals(-33.3f, img[1], 0.5f)
        assertEquals(1600f, img[2] - img[0], 0.5f)
        val slot = ViewfinderCrop.slotRect(1600f, 1000f, 1.5f, 1f)
        assertEquals(1f, (slot[2] - slot[0]) / (slot[3] - slot[1]), 0.001f)
        assertEquals(1066.7f, slot[3] - slot[1], 0.5f) // full image height, beyond the stage
    }

    @Test
    fun tapOnCroppedImageMapsThroughDisplayedRect() {
        // 3:2 image on a 16:10 stage with Crop: the image is wider than the stage.
        val rect = ViewfinderCrop.imageRect(1600f, 1000f, 1.5f)
        val (xn, yn) = ViewfinderCrop.stageToImage(800f, 500f, rect)
        assertEquals(0.5f, xn, 1e-4f)
        assertEquals(0.5f, yn, 1e-4f)
        // Stage left edge is not the image's left edge when cropped horizontally.
        val (left, _) = ViewfinderCrop.stageToImage(0f, 500f, rect)
        assertTrue(left > 0f || rect[0] >= 0f)
        val (sx, sy) = ViewfinderCrop.imageToStage(xn, yn, rect)
        assertEquals(800f, sx, 1e-3f)
        assertEquals(500f, sy, 1e-3f)
    }

    @Test
    fun fitRectLetterboxesAndStaysInsideStage() {
        val rect = ViewfinderCrop.fitRect(1600f, 1000f, 1.5f)
        assertTrue(rect[0] >= 0f && rect[1] >= 0f && rect[2] <= 1600f && rect[3] <= 1000f)
        assertEquals(1.5f, (rect[2] - rect[0]) / (rect[3] - rect[1]), 1e-3f)
        val (xn, _) = ViewfinderCrop.stageToImage(-50f, 0f, rect)
        assertEquals(0f, xn, 0f)
    }
}
