package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isComposite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageSpotTest {

    @Test
    fun everyTemplateSaysWhereItsPhotosAre() {
        for (mode in CaptureMode.entries.filter { it.isComposite }) for (style in CollageStyle.entries) for (hasTitle in listOf(true, false)) {
            val spots = CollageSpot.of(mode, CollageLook(style), hasTitle)
            assertEquals("$mode, $style: one spot for each photo", mode.photoCount, spots.size)
            for (s in spots) assertTrue("$mode, $style: a photo lies outside of the collage", s.x in 0f..1f && s.y in 0f..1f && s.w in 0.01f..1.2f && s.h in 0.01f..1.2f)
        }
    }

    @Test
    fun theWholeStarIsInItsSpot() {
        val (w, h) = CollageLayout.computeCanvasSize(CaptureMode.SHAPE_STAR, PhotoQuality.MEDIUM)
        val stars = CollageLayout.slots(CaptureMode.SHAPE_STAR, CollageStyle.FESTIVE, w, h, hasTitle = true).sortedBy { it.shotIndex }
        CollageSpot.of(CaptureMode.SHAPE_STAR, CollageLook(CollageStyle.FESTIVE), hasTitle = true).zip(stars).forEach { (spot, star) ->
            star.outline().toList().chunked(2).forEach { (x, y) ->
                assertTrue("a tip of the star is cut off", x / w > spot.x - spot.w / 2 && x / w < spot.x + spot.w / 2 && y / h > spot.y - spot.h / 2 && y / h < spot.y + spot.h / 2)
            }
        }
    }
}
