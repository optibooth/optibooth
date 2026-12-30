package de.optibooth.render.frame

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FramePlanTest {
    private val card = FramePlan(1.5f, FrameWindow(0.1f, 0.1f, 0.9f, 0.7f))

    @Test
    fun thePictureIsAsLongAsThePhoto() {
        assertEquals(6000 to 4000, card.pictureSize(6000, 4000))
        assertEquals("a 4:3 photo in a 3:2 frame", 4000 to 2667, card.pictureSize(4000, 3000))
        assertEquals("a tall photo in a tall frame", 2667 to 4000, FramePlan(2 / 3f).pictureSize(3000, 4000))
    }

    @Test
    fun thePhotoLiesInTheOpening() {
        assertArrayEquals(floatArrayOf(250f, 150f, 1450f, 750f), card.photoRect(100f, 50f, 1600f, 1050f), 0.01f)
        assertEquals(2f, card.photoAspect, 0.001f)
    }

    @Test
    fun framesTakeTheClosestFormat() {
        assertEquals(FrameFormat.WIDE, FrameFormat.closest(16 / 9f))
        assertEquals(FrameFormat.WIDE, FrameFormat.closest(4 / 3f))
        assertEquals(FrameFormat.SQUARE, FrameFormat.closest(1.1f))
        assertEquals(FrameFormat.TALL, FrameFormat.closest(9 / 16f))
    }

    @Test
    fun aPrintFitsIntoItsSlot() {
        assertArrayEquals(floatArrayOf(0f, 25f, 150f, 125f), FramePlan.fit(150f, 150f, 1.5f), 0.01f)
    }

    /** 40 x 30 cells, opaque outside of [hole] (l, t, r, b). */
    private fun alpha(l: Int, t: Int, r: Int, b: Int) = IntArray(40 * 30) { i -> if (i % 40 in l until r && i / 40 in t until b) 0 else 255 }

    @Test
    fun aClosedFrameHasAnOpening() {
        val w = OpeningFinder.find(alpha(4, 3, 36, 24), 40, 30)!!
        assertArrayEquals(floatArrayOf(3 / 40f, 2 / 30f, 37 / 40f, 25 / 30f), floatArrayOf(w.left, w.top, w.right, w.bottom), 0.001f)
    }

    @Test
    fun otherUploadsLieOnThePhoto() {
        assertNull("motifs in the corners", OpeningFinder.find(alpha(0, 0, 40, 24), 40, 30))
        assertNull("covered middle", OpeningFinder.find(alpha(4, 3, 10, 10), 40, 30))
        assertNull("a small hole", OpeningFinder.find(alpha(15, 10, 25, 20), 40, 30))
        assertNull("a thin line around the photo", OpeningFinder.find(alpha(1, 1, 39, 29), 40, 30))
    }
}
