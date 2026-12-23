package de.optibooth.render

import de.optibooth.settings.isSingleFrame
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_DEFAULT
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isMosaic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayRendererSlotsTest {

    private val classic3by2 = listOf(
        CaptureMode.COLLAGE_2, CaptureMode.COLLAGE_3, CaptureMode.STRIP_3, CaptureMode.FILMSTRIP_3,
        CaptureMode.COLLAGE_4, CaptureMode.POLAROID_4, CaptureMode.STORY_3, CaptureMode.COLLAGE_5
    )

    @Test
    fun decorationReservesKeepSlotsOutsideReservedBands() {
        for (mode in CaptureMode.entries.filter { !it.isSingleFrame }) {
            val (outW, outH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.LOW)
            val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH)
            assertTrue("reserves non-negative for $mode", reserves.top >= 0 && reserves.bottom >= 0)
            if (CollageTemplates.isComposed(mode)) continue
            for (slot in CollageLayout.computeCollageSlots(mode, outW, outH, reserves)) {
                assertTrue("top reserve for $mode", slot.top >= reserves.top - 1)
                assertTrue("bottom reserve for $mode", slot.bottom <= outH - reserves.bottom + 1)
            }
        }
    }

    @Test
    fun templatesWithoutDecorationBandsHaveNoReserves() {
        for (mode in listOf(CaptureMode.COLLAGE_3, CaptureMode.STRIP_DOUBLE, CaptureMode.COLLAGE_5, CaptureMode.GRID_4_GOLD, CaptureMode.SHAPE_STAR)) {
            val r = CollageLayout.computeDecorationReserves(mode, 1920, 1280)
            assertEquals("$mode top", 0, r.top)
            assertEquals("$mode bottom", 0, r.bottom)
        }
    }

    @Test
    fun everyTemplateHasSlotsForEveryShotWithinCanvas() {
        for (mode in CaptureMode.entries.filter { !it.isSingleFrame }) {
            val (outW, outH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val slots = CollageLayout.computeCollageSlots(mode, outW, outH, CollageLayout.computeDecorationReserves(mode, outW, outH))
            assertEquals("every shot is placed for $mode", (0 until mode.photoCount(MOSAIC_GRID_DEFAULT)).toSet(), slots.map { it.shotIndex }.toSet())
            for (slot in slots) {
                assertTrue("$mode inside canvas", slot.left >= 0 && slot.top >= 0 && slot.right <= outW && slot.bottom <= outH)
                assertTrue("$mode non-empty", slot.width > 0 && slot.height > 0)
            }
        }
    }

    @Test
    fun classicTemplatesKeepCameraRatio() {
        for (mode in classic3by2) {
            for (slot in OverlayRenderer.computeCollageSlots(mode, 1920, 1280)) {
                assertEquals("3:2 ratio for ${mode.name}", 1.5f, slot.width.toFloat() / slot.height, 0.05f)
            }
        }
        assertEquals(6, OverlayRenderer.computeCollageSlots(CaptureMode.STRIP_DOUBLE, 1920, 1280).size)
    }

    @Test
    fun referenceTemplatesUseTheirOwnSlotRatios() {
        assertEquals(3f / 4f, CollageLayout.slotAspectRatioForShot(CaptureMode.GRID_4_GOLD, 0)!!, 0.01f)
        assertEquals(1f, CollageLayout.slotAspectRatioForShot(CaptureMode.HERO_POLAROIDS_4, 2)!!, 0.01f)
        assertEquals(1f, CollageLayout.slotAspectRatioForShot(CaptureMode.POLAROID_FAN_3, 1)!!, 0.01f)
        assertTrue(CollageLayout.slotAspectRatioForShot(CaptureMode.HERO_POLAROIDS_4, 0)!! > 1.4f)
        for (mode in listOf(CaptureMode.SHAPE_HEART, CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR)) {
            assertEquals("$mode square tiles", 1f, CollageLayout.slotAspectRatioForShot(mode, 0)!!, 0.02f)
        }
        assertEquals(null, CollageLayout.slotAspectRatioForShot(CaptureMode.SINGLE, 0))
    }

    @Test
    fun shapeMosaicsRepeatShotsWithoutIdenticalNeighbours() {
        for (shape in ShapeGeometry.Shape.entries) {
            val tiles = ShapeGeometry.tiles(shape, 2560, 2560, 5, 4)
            assertTrue("$shape has a real mosaic (${tiles.size} tiles)", tiles.size >= 10)
            val byCell = tiles.associateBy { it.left to it.top }
            for (t in tiles) {
                val right = tiles.firstOrNull { it.top == t.top && it.left > t.left && it.left - t.right < t.width / 2 }
                val below = tiles.firstOrNull { it.left == t.left && it.top > t.top && it.top - t.bottom < t.height / 2 }
                right?.let { assertNotEquals("$shape horizontal neighbours differ", t.shotIndex, it.shotIndex) }
                below?.let { assertNotEquals("$shape vertical neighbours differ", t.shotIndex, it.shotIndex) }
            }
            assertEquals("no duplicate cells for $shape", tiles.size, byCell.size)
        }
    }

    @Test
    fun shapePolygonsAreClosedAndContainTheirCenter() {
        for (shape in ShapeGeometry.Shape.entries) {
            val poly = ShapeGeometry.polygon(shape)
            assertTrue(poly.size >= 6 && poly.size % 2 == 0)
            assertTrue("$shape contains center", ShapeGeometry.contains(poly, 0.5f, 0.6f))
            assertTrue("$shape excludes corner", !ShapeGeometry.contains(poly, 0.01f, 0.01f))
        }
    }

    @Test
    fun everyTemplateHasALook() {
        for (mode in CaptureMode.entries) {
            val look = CollageTemplates.look(mode)
            assertTrue(look.mottleAlpha in 0..255)
        }
    }

    @Test
    fun framesApplyRules() {
        assertTrue(CollageTemplates.framesApply(CaptureMode.SINGLE, framesOnCollages = false))
        assertTrue(CollageTemplates.framesApply(CaptureMode.HERO_POLAROIDS_4, framesOnCollages = true))
        assertTrue(!CollageTemplates.framesApply(CaptureMode.COLLAGE_4, framesOnCollages = false))
        assertTrue(!CollageTemplates.framesApply(CaptureMode.SHAPE_HEART, framesOnCollages = true))
    }

    @Test
    fun liveFrameMatchesWhatTheResultWillContain() {
        val ids = setOf("custom_a.png", "custom_b.png")
        fun live(mode: CaptureMode, sel: String = "custom_a.png", on: Boolean = true, pool: Set<String> = emptySet()) =
            CollageTemplates.liveFrameId(mode, sel, on, pool, ids)
        assertEquals("custom_a.png", live(CaptureMode.SINGLE, on = false))
        assertEquals("custom_a.png", live(CaptureMode.GRID_4_GOLD))
        assertEquals(null, live(CaptureMode.GRID_4_GOLD, on = false))
        assertEquals(null, live(CaptureMode.SHAPE_STAR))
        assertEquals(null, live(CaptureMode.COLLAGE_4, pool = ids)) // random mix per photo
        assertEquals("custom_a.png", live(CaptureMode.SINGLE, pool = ids))
        assertEquals(null, live(CaptureMode.SINGLE, sel = "random"))
        assertEquals(null, live(CaptureMode.SINGLE, sel = "custom_gone.png"))
    }

    @Test
    fun mosaicGridLevelsSetTileSizeAndPhotoCount() {
        // expected tiles per level (columns 1..5) — reference proportions sit at level 3–4
        val expected = mapOf(
            CaptureMode.SHAPE_HEART to listOf(1, 4, 9, 14, 19),
            CaptureMode.SHAPE_TREE to listOf(1, 4, 9, 14, 21),
            CaptureMode.SHAPE_BAUBLE to listOf(1, 4, 9, 16, 23),
            CaptureMode.SHAPE_STAR to listOf(1, 4, 7, 14, 17)
        )
        for (mode in CaptureMode.entries.filter { it.isMosaic }) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            var lastTile = Int.MAX_VALUE
            for (grid in 1..5) {
                val tiles = CollageLayout.computeCollageSlots(mode, w, h, CollageLayout.DecorationReserves(0, 0), grid)
                val photos = mode.photoCount(grid)
                assertEquals("$mode/$grid tiles", expected.getValue(mode)[grid - 1], tiles.size)
                assertEquals("$mode/$grid photos", if (grid == 1) 1 else 4, photos)
                assertEquals("$mode/$grid uses every photo", (0 until photos).toSet(), tiles.map { it.shotIndex }.toSet())
                assertTrue("$mode/$grid tiles get smaller", tiles.first().width < lastTile || grid == 1)
                lastTile = tiles.first().width
                for (t in tiles) {
                    assertEquals("square tiles", t.width.toFloat(), t.height.toFloat(), 1f)
                    if (photos < 2) continue
                    val right = tiles.firstOrNull { it.top == t.top && it.left > t.left && it.left - t.right < t.width / 2 }
                    val below = tiles.firstOrNull { it.left == t.left && it.top > t.top && it.top - t.bottom < t.height / 2 }
                    right?.let { assertNotEquals("$mode/$grid horizontal", t.shotIndex, it.shotIndex) }
                    below?.let { assertNotEquals("$mode/$grid vertical", t.shotIndex, it.shotIndex) }
                }
            }
        }
    }

    @Test
    fun tileShotPatterns() {
        assertEquals(setOf(0), (0 until 25).map { ShapeGeometry.tileShot(it % 5, it / 5, 1) }.toSet())
        // 2 photos: checkerboard (old (c+2r) mod 2 stacked identical photos vertically)
        assertNotEquals(ShapeGeometry.tileShot(0, 0, 2), ShapeGeometry.tileShot(0, 1, 2))
        assertNotEquals(ShapeGeometry.tileShot(0, 0, 2), ShapeGeometry.tileShot(1, 0, 2))
    }

    @Test
    fun photoCountFollowsGridForMosaicsOnly() {
        assertEquals(1, CaptureMode.SHAPE_STAR.photoCount(1))
        for (g in 2..5) assertEquals(4, CaptureMode.SHAPE_TREE.photoCount(g))
        assertEquals(4, CaptureMode.SHAPE_TREE.photoCount(42))
        assertEquals(1, CaptureMode.SHAPE_TREE.photoCount(0))
        assertEquals(4, CaptureMode.COLLAGE_4.photoCount(1))
        assertEquals(3, CaptureMode.FILMSTRIP_3.photoCount(5))
        assertEquals(4, de.optibooth.settings.OptiboothSettings(captureMode = CaptureMode.SHAPE_HEART).photoCount())
        assertEquals(1f, CollageLayout.slotAspectRatioForShot(CaptureMode.SHAPE_HEART, 0, 1)!!, 0.02f)
    }
}
