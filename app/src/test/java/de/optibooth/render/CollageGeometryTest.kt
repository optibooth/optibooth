package de.optibooth.render

import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.MOSAIC_COLUMNS_RANGE
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isComposite
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageGeometryTest {

    private val collages = CaptureMode.entries.filter { it.isComposite }

    private fun forEveryCollage(check: (label: String, slots: List<SlotRect>, w: Int, h: Int) -> Unit) {
        for (mode in collages) for (style in CollageStyle.entries) for (title in listOf(true, false)) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            check("$mode/$style title=$title", CollageLayout.slots(mode, style, w, h, title), w, h)
        }
    }

    /** Corners of the card of [s] as it lies on the canvas. */
    private fun corners(s: SlotRect): List<Pair<Float, Float>> {
        val b = s.cardBounds()
        return listOf(b[0] to b[1], b[2] to b[1], b[2] to b[3], b[0] to b[3]).map { (x, y) -> rotate((s.left + s.right) / 2f, (s.top + s.bottom) / 2f, x, y, s.rotationDeg) }
    }

    private fun rotate(cx: Float, cy: Float, x: Float, y: Float, deg: Float): Pair<Float, Float> {
        val r = Math.toRadians(deg.toDouble())
        val dx = x - cx
        val dy = y - cy
        return (cx + dx * cos(r) - dy * sin(r)).toFloat() to (cy + dx * sin(r) + dy * cos(r)).toFloat()
    }

    @Test
    fun everyPhotoHasOnePlaceOnTheCanvas() = forEveryCollage { label, slots, w, h ->
        val shots = slots.map { it.shotIndex }.let { all -> if (slots.any { it.mosaic != null }) all.distinct() else all }
        val mode = CaptureMode.valueOf(label.substringBefore('/'))
        assertEquals("$label: Arrangement.photos and CaptureMode.photoCount must match", (0 until mode.photoCount).toList(), shots.sorted())
        for (s in slots) for ((x, y) in corners(s)) {
            assertTrue("$label: photo ${s.shotIndex} runs over the edge at ($x, $y) of ${w}x$h", x >= 0 && y >= 0 && x <= w && y <= h)
        }
    }

    @Test
    fun photosTakeEnoughOfTheCanvas() = forEveryCollage { label, slots, w, h ->
        if ("title=true" !in label) return@forEveryCollage
        // Before the styles the polaroids covered a fifth of the paper: that looked cheap.
        val needed = if (slots.any { it.shape != PhotoShape.RECT }) 0.17f else 0.35f
        val n = 60
        var hits = 0
        for (i in 0 until n) for (j in 0 until n) {
            if (CollageLayout.hitTest(slots.map { it.copy(cardSide = 0, cardBottom = 0) }, (i + 0.5f) * w / n, (j + 0.5f) * h / n) != null) hits++
        }
        val share = hits / (n * n).toFloat()
        assertTrue("$label: photos cover only ${(share * 100).toInt()} % of the canvas, at least ${(needed * 100).toInt()} % expected. Enlarge them in CollageTemplates.", share >= needed)
    }

    @Test
    fun photosStayClearOfTheTitle() {
        for (mode in collages) for (style in CollageStyle.entries) {
            val arrangement = CollageTemplates.of(mode)
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val unit = w / arrangement.width
            val title = arrangement.titleIn(style)
            val top = (title.baseline - title.size * 0.75f) * unit
            // With the date below.
            val bottom = (title.baseline + title.size * 0.5f) * unit
            for (s in CollageLayout.slots(mode, style, w, h, hasTitle = true)) for (dx in listOf(-0.3f, 0f, 0.3f)) for (y in listOf(top, bottom)) {
                val x = (title.x + dx * title.maxWidth) * unit
                assertFalse("$mode/$style: photo ${s.shotIndex} covers the text at ($x, $y)", CollageLayout.covers(s, x, y, 0f) && s.shape == PhotoShape.RECT)
            }
        }
    }

    @Test
    fun paperShowsBetweenTheEdgesOfThePhotos() {
        for (mode in collages.filterNot { it.isRetired }) for (style in CollageStyle.entries) for (title in listOf(true, false)) {
            val lying = CollageTemplates.of(mode).photosIn(style).filter { it.kind == Place.Kind.PRINT }.map { it.shot }
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val slots = CollageLayout.slots(mode, style, w, h, title).filter { it.shotIndex in lying }
            val needed = minOf(w, h) * 0.015f
            for (a in slots) for (b in slots) {
                if (a.shotIndex >= b.shotIndex) continue
                val p = a.cardBounds()
                val q = b.cardBounds()
                val gap = maxOf(maxOf(p[0], q[0]) - minOf(p[2], q[2]), maxOf(p[1], q[1]) - minOf(p[3], q[3]))
                assertTrue(
                    "$mode/$style title=$title: only $gap px of paper between photos ${a.shotIndex} and ${b.shotIndex}, at least $needed expected. " +
                        "The white edge (printEdge) lies outside the photo: leave room for two of them in CollageTemplates.",
                    gap >= needed
                )
            }
        }
    }

    @Test
    fun withoutATitleThePhotosFillItsPlace() {
        for (mode in listOf(CaptureMode.HERO_POLAROIDS_4, CaptureMode.SHAPE_RINGS)) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val with = CollageLayout.slots(mode, CollageStyle.MAGAZINE, w, h, hasTitle = true)
            val without = CollageLayout.slots(mode, CollageStyle.MAGAZINE, w, h, hasTitle = false)
            assertTrue("$mode grows", without[0].width > with[0].width)
            val above = without.minOf { it.top }
            val below = h - without.maxOf { it.cardBounds()[3].toInt() }
            assertEquals("$mode sits in the middle", above.toFloat(), below.toFloat(), h * 0.02f)
        }
    }

    // ---------------------------------------------------------------- mosaics

    private val mosaics = listOf(CaptureMode.MOSAIC_HEART, CaptureMode.MOSAIC_TREE, CaptureMode.MOSAIC_BAUBLE, CaptureMode.MOSAIC_STAR)

    @Test
    fun mosaicTilesFillTheWholeShape() {
        for (mode in mosaics) for (columns in 1..5) {
            val slots = CollageLayout.slots(mode, CollageStyle.MAGAZINE, 2400, 2400, hasTitle = true, mosaicColumns = columns)
            val m = slots.first().mosaic!!.map(Int::toFloat)
            val whole = ShapeOutline.area(ShapeOutline.of(slots.first().shape, m[0], m[1], m[2], m[3]))
            val tiles = slots.sumOf { ShapeOutline.area(it.outline()).toDouble() }
            assertTrue("$mode with $columns columns: tiles cover ${(tiles / whole * 100).toInt()} % of the shape", tiles / whole > 0.90) // the rest are the joints
        }
    }

    @Test
    fun theSamePhotoNeverStandsNextToItself() {
        for (mode in mosaics) for (columns in 2..5) {
            val slots = CollageLayout.slots(mode, CollageStyle.MAGAZINE, 2400, 2400, hasTitle = true, mosaicColumns = columns)
            for (a in slots) for (b in slots) {
                val beside = a.top == b.top && b.left > a.left && b.left - a.right < a.width / 2
                val below = a.left == b.left && b.top > a.top && b.top - a.bottom < a.height / 2
                if (beside || below) assertTrue("$mode/$columns: photo ${a.shotIndex} twice side by side", a.shotIndex != b.shotIndex)
            }
        }
    }

    @Test
    fun noTileIsJustASliver() {
        for (mode in mosaics) for (columns in MOSAIC_COLUMNS_RANGE) {
            for (slot in CollageLayout.slots(mode, CollageStyle.MAGAZINE, 2400, 2400, hasTitle = true, mosaicColumns = columns)) {
                val corners = slot.outline()
                val share = ShapeOutline.area(corners) / (slot.width * slot.height)
                assertTrue("$mode with $columns columns: a tile shows only ${"%.1f".format(share * 100)} % of its photo, drop it in mosaic()", share > 0.05f)
            }
        }
    }

    @Test
    fun everyPhotoAppearsWithEveryNumberOfTiles() {
        for (mode in mosaics) for (columns in MOSAIC_COLUMNS_RANGE) {
            val slots = CollageLayout.slots(mode, CollageStyle.MAGAZINE, 2400, 2400, hasTitle = true, mosaicColumns = columns)
            for (shot in 0 until mode.photoCount) {
                val main = slots.mainSlot(shot)
                assertTrue("$mode with $columns columns never shows photo $shot", main != null)
                val share = ShapeOutline.area(main!!.outline()) / (main.width * main.height)
                assertTrue("$mode with $columns columns: the best tile of photo $shot shows only ${(share * 100).toInt()} %", share > 0.4f)
            }
        }
    }

    @Test
    fun theMainTileOfAPhotoShowsMostOfIt() {
        for (mode in mosaics) {
            val slots = CollageLayout.slots(mode, CollageStyle.MAGAZINE, 2400, 2400, hasTitle = true)
            for (shot in 0 until mode.photoCount) {
                val main = slots.mainSlot(shot)!!
                val share = ShapeOutline.area(main.outline()) / (main.width * main.height)
                assertTrue("$mode: the best tile of photo $shot shows only ${(share * 100).toInt()} %", share > 0.45f)
            }
        }
    }

    // ---------------------------------------------------------------- hit-testing

    @Test
    fun hitTestHonoursRotation() {
        val s = SlotRect(100, 100, 300, 200, 0, rotationDeg = 30f)
        // a point near the slot's top-right corner in slot space, rotated onto the canvas
        val (x, y) = rotate(200f, 150f, 290f, 110f, 30f)
        assertEquals(0, CollageLayout.hitTest(listOf(s), x, y)?.shotIndex)
        // the unrotated corner itself is outside the rotated slot
        assertNull(CollageLayout.hitTest(listOf(s), 299f, 101f))
    }

    @Test
    fun hitTestIncludesTheCard() {
        val s = SlotRect(100, 100, 200, 200, 2, cardSide = 6, cardBottom = 20)
        assertEquals(2, CollageLayout.hitTest(listOf(s), 150f, 215f)?.shotIndex)
        assertNull(CollageLayout.hitTest(listOf(s.copy(cardSide = 0, cardBottom = 0)), 150f, 215f))
    }

    @Test
    fun hitTestFollowsTheOutline() {
        val s = SlotRect(0, 0, 100, 100, shape = PhotoShape.CIRCLE)
        assertEquals(s, CollageLayout.hitTest(listOf(s), 50f, 50f))
        assertNull("the corner is not part of a round photo", CollageLayout.hitTest(listOf(s), 4f, 4f))
    }

    @Test
    fun hitTestPicksTheTopmostPhoto() {
        val mode = CaptureMode.HERO_POLAROIDS_4
        val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.LOW)
        val slots = CollageLayout.slots(mode, CollageStyle.ANALOG, w, h, hasTitle = true)
        val card = slots.single { it.shotIndex == 2 }
        assertEquals("the card lies on the large photo", 2, CollageLayout.hitTest(slots, (card.left + card.right) / 2f, card.top + 2f)?.shotIndex)
    }

    // ---------------------------------------------------------------- outlines

    @Test
    fun outlinesStayInsideTheirSlotAndHoldTheFaces() {
        // A tree holds no photo of its own, only tiles.
        for (shape in PhotoShape.entries - PhotoShape.TREE) for (tilt in listOf(0f, 10f)) {
            val poly = ShapeOutline.of(shape, 100f, 100f, 300f, 300f, tilt)
            for (i in poly.indices) assertTrue("$shape tilt=$tilt leaves its slot: ${poly[i]}", poly[i] in 90f..310f)
            // Two heads next to each other, a little above the middle.
            for (x in listOf(165f, 200f, 235f)) for (y in listOf(170f, 200f)) {
                assertTrue("$shape tilt=$tilt cuts a face at ($x, $y)", ShapeOutline.contains(poly, x, y))
            }
        }
    }
}
