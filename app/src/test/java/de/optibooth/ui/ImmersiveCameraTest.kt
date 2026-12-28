package de.optibooth.ui

import de.optibooth.camera.CameraRepository
import de.optibooth.render.CollageLayout
import de.optibooth.render.SlotLayout
import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.INTER_SHOT_RANGE_SEC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveCameraTest {
    private val viewW = 2560f
    private val viewH = 1600f
    private val canvasW = 3000f
    private val canvasH = 2000f

    /** 3×3 recap-like grid: one slot is far smaller than the view. */
    private val grid = (0 until 9).map { i ->
        val x = (i % 3) * 1000
        val y = (i / 3) * 666
        SlotRect(x + 20, y + 20, x + 980, y + 646, i)
    }

    @Test
    fun focusCentersTheSlotAndFillsTheView() {
        val p = ImmersiveCamera.focus(grid, 4, canvasW, canvasH, viewW, viewH)
        assertEquals(1500f, p.cx, 0.01f)
        assertEquals((686f + 1312f) / 2f, p.cy, 0.01f)
        val onScreenH = 626f * p.scale
        val onScreenW = 960f * p.scale
        assertTrue("slot must fill one view dimension to its limit", onScreenH <= viewH * ImmersiveCamera.SLOT_FILL_H + 0.5f && onScreenW <= viewW * ImmersiveCamera.SLOT_FILL_W + 0.5f)
        assertTrue(onScreenH >= viewH * ImmersiveCamera.SLOT_FILL_H - 0.5f || onScreenW >= viewW * ImmersiveCamera.SLOT_FILL_W - 0.5f)
    }

    @Test
    fun focusCounterRotatesATiltedSlot() {
        val tilted = listOf(SlotRect(100, 100, 600, 500, 0, rotationDeg = -7f))
        val p = ImmersiveCamera.focus(tilted, 0, 2000f, 2000f, viewW, viewH)
        assertEquals("live view must stand upright", 7f, p.rotationDeg, 0.001f)
    }

    @Test
    fun hugeSlotsKeepTheOverview() {
        val duo = listOf(SlotRect(0, 0, 1490, 2000, 0), SlotRect(1510, 0, 3000, 2000, 1))
        val p = ImmersiveCamera.focus(duo, 1, canvasW, canvasH, viewW, viewH)
        assertEquals(ImmersiveCamera.overview(canvasW, canvasH, viewW, viewH), p)
    }

    @Test
    fun repeatedShotFramesTheUnionUnrotated() {
        val strips = listOf(SlotRect(0, 0, 400, 300, 0, rotationDeg = 3f), SlotRect(2600, 0, 3000, 300, 0, rotationDeg = 3f))
        val p = ImmersiveCamera.focus(strips, 0, canvasW, canvasH, viewW, viewH)
        assertEquals(1500f, p.cx, 0.01f)
        assertEquals(0f, p.rotationDeg, 0f)
    }

    @Test
    fun mosaicFramesTheCentralTileOfAShotNotTheWholeShape() {
        // 4×4 tiles, shot = (c + 2r) % 4 like ShapeGeometry: every shot is spread over the shape
        val tiles = (0 until 16).map { i ->
            val c = i % 4
            val r = i / 4
            SlotRect(c * 500, r * 500, c * 500 + 480, r * 500 + 480, (c + 2 * r) % 4)
        }
        for (shot in 0 until 4) {
            val hero = ImmersiveCamera.heroSlot(tiles, shot)!!
            assertEquals(shot, hero.shotIndex)
            // central 2×2 block holds one tile of every shot
            assertTrue("shot $shot hero must be central", hero.left in 500..1000 && hero.top in 500..1000)
            val p = ImmersiveCamera.focus(tiles, shot, 2000f, 2000f, viewW, viewH, heroOnly = true)
            assertEquals((hero.left + hero.right) / 2f, p.cx, 0.01f)
            assertEquals("same zoom for every shot", ImmersiveCamera.focus(tiles, 0, 2000f, 2000f, viewW, viewH, heroOnly = true).scale, p.scale, 0.001f)
        }
    }

    @Test
    fun mosaicHeroPrefersTilesFullyInsideTheShape() {
        // two tiles of one shot: the central one only half inside, the outer one fully
        val half = SlotRect(900, 900, 1100, 1100, 0)
        val full = SlotRect(100, 100, 300, 300, 0)
        val cov = mapOf(half to 0.5f, full to 1f)
        assertEquals(full, ImmersiveCamera.heroSlot(listOf(half, full), 0) { cov.getValue(it) })
        assertEquals("without coverage the central one wins", half, ImmersiveCamera.heroSlot(listOf(half, full, SlotRect(1800, 1800, 2000, 2000, 1)), 0))
    }

    @Test
    fun baubleEdgeTilesHaveLowCoverage() {
        val shape = de.optibooth.render.ShapeGeometry.Shape.BAUBLE
        val box = de.optibooth.render.ShapeGeometry.shapeBox(2000, 2000)
        val cx = ((box[0] + box[2]) / 2f).toInt()
        val cy = (box[1] + 0.56f * (box[3] - box[1])).toInt()
        val center = SlotRect(cx - 100, cy - 100, cx + 100, cy + 100, 0)
        val corner = SlotRect(box[0].toInt(), box[1].toInt(), box[0].toInt() + 200, box[1].toInt() + 200, 0)
        assertEquals(1f, de.optibooth.render.ShapeGeometry.coverage(shape, 2000, 2000, center), 0f)
        assertEquals(0f, de.optibooth.render.ShapeGeometry.coverage(shape, 2000, 2000, corner), 0f)
    }

    @Test
    fun spotlightIsGoneExactlyAtMidFlight() {
        assertEquals(1f, ImmersiveCamera.spotlightFade(0f), 1e-4f)
        assertEquals(0f, ImmersiveCamera.spotlightFade(0.5f), 1e-4f)
        assertEquals(1f, ImmersiveCamera.spotlightFade(1f), 1e-4f)
    }

    @Test
    fun introMatchesTheFullScreenViewfinder() {
        // live 3:2 fill-cropped to a 2560×1600 view: one live pixel row of height 1 → 1706.67 px
        val p = ImmersiveCamera.intro(grid, 0, 1.5f, canvasW, canvasH, viewW, viewH)
        val slot = grid[0]
        val liveScaleInSlot = maxOf(slot.width / 1.5f, slot.height.toFloat())
        val liveScaleOnScreen = maxOf(viewW / 1.5f, viewH)
        assertEquals(liveScaleOnScreen, liveScaleInSlot * p.scale, 0.01f)
        assertEquals((slot.left + slot.right) / 2f, p.cx, 0.01f)
    }

    @Test
    fun lerpHitsBothEndsAndTakesTheShortRotation() {
        val a = CameraPose(0f, 0f, 1f, 170f)
        val b = CameraPose(100f, 50f, 4f, -170f)
        assertEquals(a, ImmersiveCamera.lerp(a, b, 0f, 0.3f))
        val end = ImmersiveCamera.lerp(a, b, 1f, 0.3f)
        assertEquals(100f, end.cx, 0.001f)
        assertEquals(4f, end.scale, 0.001f)
        assertEquals(190f, end.rotationDeg, 0.001f) // ≡ -170°, via 180° not via 0°
        val mid = ImmersiveCamera.lerp(a, b, 0.5f, 0.3f)
        assertEquals("geometric zoom, pulled back at mid-flight", 2f * 0.7f, mid.scale, 0.001f)
    }

    @Test
    fun toViewMapsThePoseCenterToTheViewCenter() {
        val p = CameraPose(700f, 300f, 2.5f, 12f)
        val (x, y) = ImmersiveCamera.toView(p, 700f, 300f, viewW, viewH)
        assertEquals(viewW / 2f, x, 0.001f)
        assertEquals(viewH / 2f, y, 0.001f)
    }

    @Test
    fun filmstripVisualSlotsCarryTheStripTilt() {
        val slots = listOf(SlotRect(400, 100, 600, 250, 0), SlotRect(400, 750, 600, 900, 1))
        val visual = CollageLayout.visualSlots(CaptureMode.FILMSTRIP_3, slots, 1000, 1000)
        assertEquals(SlotLayout.Filmstrip.TILT_DEG, visual[0].rotationDeg, 0f)
        assertEquals(200, visual[0].width)
        assertEquals(150, visual[0].height)
        // above the pivot, a negative (counter-clockwise) tilt moves the slot to the left
        assertTrue((visual[0].left + visual[0].right) / 2f < 500f)
        assertTrue((visual[1].left + visual[1].right) / 2f > 500f)
        assertEquals(slots, CollageLayout.visualSlots(CaptureMode.COLLAGE_4, slots, 1000, 1000))
    }

    @Test
    fun theViewArrivesBeforeTheNextShutterForEveryPause() {
        for (sec in INTER_SHOT_RANGE_SEC) {
            val pause = sec * CameraRepository.INTER_SHOT_SECOND_MS
            val t = ImmersiveTiming.forPause(pause)
            assertTrue("pause of $sec s: hold ${t.holdMs} + travel ${t.travelMs} ms leave no rest before the next photo", t.holdMs + t.travelMs <= pause * 9 / 10)
            assertTrue("pause of $sec s: the flash hides the frozen photo", t.flashMs < t.holdMs / 2)
            assertTrue("pause of $sec s: the photo still settles while the view leaves", t.snapMs <= t.holdMs)
        }
    }

    @Test
    fun longPausesDoNotSlowTheMoveDown() {
        val full = ImmersiveTiming()
        for (sec in 2..INTER_SHOT_RANGE_SEC.last) assertEquals(full, ImmersiveTiming.forPause(sec * CameraRepository.INTER_SHOT_SECOND_MS))
    }
}
