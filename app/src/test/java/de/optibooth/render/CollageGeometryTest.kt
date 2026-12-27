package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CollageGeometryTest {

    private val recaps = listOf(CaptureMode.RECAP_HERO_4, CaptureMode.RECAP_YEAR_6, CaptureMode.RECAP_GRID_9)

    private fun headline(mode: CaptureMode) = CollageTemplates.of(mode).front.filterIsInstance<Layer.Headline>().single().kind

    @Test
    fun recapHeadlineNeverOverlapsPhotosWithOrWithoutFooter() {
        for (mode in recaps) for (q in PhotoQuality.entries) for (footer in listOf(false, true)) for (final in listOf(false, true)) {
            val (outW, outH) = CollageLayout.computeCanvasSize(mode, q)
            val footerH = CollageLayout.footerHeight(mode, outH, footer, final)
            val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH - footerH)
            val slots = CollageLayout.computeCollageSlots(mode, outW, outH - footerH, reserves)
            val g = RecapHeadline.layout(headline(mode), outW, outH, reserves.top.toFloat())!!
            val topMost = slots.minOf { it.top }
            assertTrue("$mode q=$q footer=$footer final=$final headline ${g.bottom} vs slot $topMost", g.bottom <= topMost)
            assertTrue(g.bottom > 0f)
        }
    }

    @Test
    fun oldHeadlineGeometryWouldHaveOverlappedWithFooter() {
        // regression guard: the band used to be outH * 0.18 regardless of the footer
        val mode = CaptureMode.RECAP_YEAR_6
        val (outW, outH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
        val footerH = CollageLayout.footerHeight(mode, outH, hasTitle = true, final = true)
        val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH - footerH)
        val slotTop = CollageLayout.computeCollageSlots(mode, outW, outH - footerH, reserves).minOf { it.top }
        val oldRuleY = outH * 0.18f * 0.96f
        assertTrue(oldRuleY > slotTop)
    }

    @Test
    fun footerSlotsStayAboveTheFooterForEveryGenericTemplate() {
        for (mode in CaptureMode.entries.filter { it != CaptureMode.SINGLE }) {
            val (outW, outH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val footerH = CollageLayout.footerHeight(mode, outH, hasTitle = true, final = true)
            if (footerH == 0) continue
            val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH - footerH)
            for (s in CollageLayout.computeCollageSlots(mode, outW, outH - footerH, reserves)) {
                assertTrue("$mode slot in footer", s.bottom <= outH - footerH)
            }
        }
    }

    @Test
    fun footerOnlyForGenericTemplates() {
        assertEquals(0, CollageLayout.footerHeight(CaptureMode.GRID_4_GOLD, 1000, true, true))
        assertEquals(0, CollageLayout.footerHeight(CaptureMode.FILMSTRIP_3, 1000, true, true))
        assertEquals(0, CollageLayout.footerHeight(CaptureMode.SHAPE_HEART, 1000, true, true))
        assertEquals(0, CollageLayout.footerHeight(CaptureMode.COLLAGE_4, 1000, false, true))
        assertEquals(85, CollageLayout.footerHeight(CaptureMode.COLLAGE_4, 1000, true, true))
        assertEquals(48, CollageLayout.footerHeight(CaptureMode.COLLAGE_4, 100, true, true))
        assertEquals(12, CollageLayout.footerHeight(CaptureMode.COLLAGE_4, 100, true, false))
    }

    // ---------------------------------------------------------------- hit-testing

    private fun rotate(cx: Float, cy: Float, x: Float, y: Float, deg: Float): Pair<Float, Float> {
        val r = Math.toRadians(deg.toDouble())
        val dx = x - cx
        val dy = y - cy
        return (cx + dx * cos(r) - dy * sin(r)).toFloat() to (cy + dx * sin(r) + dy * cos(r)).toFloat()
    }

    @Test
    fun hitTestHonoursRotation() {
        val s = OverlayRenderer.SlotRect(100, 100, 300, 200, 0, rotationDeg = 30f)
        // a point near the slot's top-right corner in slot space, rotated onto the canvas
        val (x, y) = rotate(200f, 150f, 290f, 110f, 30f)
        assertEquals(0, CollageLayout.hitTest(CaptureMode.COLLAGE_4, listOf(s), x, y)?.shotIndex)
        // the unrotated corner itself is outside the rotated slot
        assertNull(CollageLayout.hitTest(CaptureMode.COLLAGE_4, listOf(s), 299f, 101f))
    }

    @Test
    fun hitTestIncludesPolaroidCardMargin() {
        val s = OverlayRenderer.SlotRect(100, 100, 200, 200, 2, polaroidStyle = true)
        // the deep bottom margin of the card belongs to the slot
        assertEquals(2, CollageLayout.hitTest(CaptureMode.POLAROID_4, listOf(s), 150f, 215f)?.shotIndex)
        val plain = s.copy(polaroidStyle = false)
        assertNull(CollageLayout.hitTest(CaptureMode.COLLAGE_4, listOf(plain), 150f, 215f))
    }

    @Test
    fun hitTestPicksTopmostInPaintOrder() {
        val (w, h) = CollageLayout.computeCanvasSize(CaptureMode.POLAROID_FAN_3, PhotoQuality.LOW)
        val slots = CollageLayout.computeCollageSlots(CaptureMode.POLAROID_FAN_3, w, h)
        val order = CollageLayout.paintOrder(CaptureMode.POLAROID_FAN_3, slots).map { it.shotIndex }
        assertEquals(listOf(0, 2, 1), order)
        // point inside both the left card and the centre card: centre card is painted last → wins
        val left = slots[0]
        val center = slots[1]
        val x = (left.right + center.left) / 2f
        val y = (center.top + center.bottom) / 2f
        val inLeft = CollageLayout.hitTest(CaptureMode.POLAROID_FAN_3, listOf(left), x, y) != null
        val inCenter = CollageLayout.hitTest(CaptureMode.POLAROID_FAN_3, listOf(center), x, y) != null
        if (inLeft && inCenter) {
            assertEquals(1, CollageLayout.hitTest(CaptureMode.POLAROID_FAN_3, slots, x, y)?.shotIndex)
        }
        // hero + overlapping polaroids: polaroid (painted after the hero) wins
        val (hw, hh) = CollageLayout.computeCanvasSize(CaptureMode.HERO_POLAROIDS_4, PhotoQuality.LOW)
        val hero = CollageLayout.computeCollageSlots(CaptureMode.HERO_POLAROIDS_4, hw, hh)
        val p = hero[2]
        val hit = CollageLayout.hitTest(CaptureMode.HERO_POLAROIDS_4, hero, (p.left + p.right) / 2f, p.top + 2f)
        assertEquals(2, hit?.shotIndex)
    }

    // ---------------------------------------------------------------- stickers

    @Test
    fun stickerLayerBoundsContainRotatedStickerAndShadow() {
        val b = PrintRender.stickerLayerBounds(100f, 100f, 200f, 160f, 30f, 10f)
        for ((x, y) in listOf(100f to 100f, 200f to 100f, 100f to 160f, 200f to 160f)) {
            val (rx, ry) = rotate(150f, 130f, x, y, 30f)
            assertTrue(rx - 10f >= b[0] && rx + 10f <= b[2] && ry - 10f >= b[1] && ry + 10f <= b[3])
        }
        // bounded: far smaller than a 6000×4000 canvas layer
        assertTrue((b[2] - b[0]) * (b[3] - b[1]) < 200f * 200f)
    }
}
