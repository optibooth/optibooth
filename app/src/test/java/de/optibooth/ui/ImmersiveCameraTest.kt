package de.optibooth.ui

import de.optibooth.camera.CameraRepository
import de.optibooth.render.OverlayRenderer.SlotRect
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
