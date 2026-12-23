package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoQuality
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForestSceneTest {

    @Test
    fun frontTreesNeverCoverAPolaroidPhoto() {
        val mode = CaptureMode.POLAROID_FAN_3
        val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
        val n = 40
        for (slot in CollageLayout.computeCollageSlots(mode, w, h)) for (i in 0..n) for (j in 0..n) {
            val dx = slot.width * (i / n.toFloat() - 0.5f)
            val dy = slot.height * (j / n.toFloat() - 0.5f)
            val a = Math.toRadians(slot.rotationDeg.toDouble())
            val x = ((slot.left + slot.right) / 2f + dx * cos(a) - dy * sin(a)).toFloat()
            val y = ((slot.top + slot.bottom) / 2f + dx * sin(a) + dy * cos(a)).toFloat()
            val hit = ForestScene.POLAROIDS.front.firstOrNull { ForestScene.covers(it, w, h, x, y) }
            assertTrue(
                "$hit covers photo ${slot.shotIndex} at ($x, $y) of ${w}x$h. Trees in ForestScene.POLAROIDS.front may only " +
                    "touch the white card: move or shrink the tree, or put it into `back`.",
                hit == null
            )
        }
    }

    @Test
    fun coversMatchesTheTreeSilhouette() {
        val tree = ForestScene.Tree(ForestScene.Palette.GREEN, x = 0.5f, base = 1f, height = 1f, slim = 1f)
        assertTrue(ForestScene.covers(tree, 1000, 1000, 500f, 100f))
        assertTrue(ForestScene.covers(tree, 1000, 1000, 80f, 860f))
        assertFalse(ForestScene.covers(tree, 1000, 1000, 80f, 300f))
    }

    @Test
    fun mosaicDecorationKeepsOffThePhotos() {
        val box = ShapeGeometry.shapeBox(1000, 1000)
        assertTrue(ShapeGeometry.near(ShapeGeometry.Shape.HEART, box, 800f, 270f, 20f))
        assertFalse(ShapeGeometry.near(ShapeGeometry.Shape.HEART, box, 60f, 300f, 20f))
    }

    @Test
    fun mosaicTilesFillTheWholeSilhouette() {
        val size = 1000
        val box = ShapeGeometry.shapeBox(size, size)
        val gutter = 7
        for (shape in ShapeGeometry.Shape.entries) for (grid in 1..5) {
            val poly = ShapeGeometry.polygon(shape)
            val tiles = ShapeGeometry.tiles(shape, size, size, grid, 4)
            var inside = 0
            var missing = 0
            for (x in 0 until size step 4) for (y in 0 until size step 4) {
                if (!ShapeGeometry.contains(poly, (x - box[0]) / (box[2] - box[0]), (y - box[1]) / (box[3] - box[1]))) continue
                inside++
                if (tiles.none { x >= it.left - gutter && x <= it.right + gutter && y >= it.top - gutter && y <= it.bottom + gutter }) missing++
            }
            assertTrue(
                "$shape grid $grid: ${missing * 100f / inside} % of the shape has no photo. ShapeGeometry.cellTouchesShape " +
                    "drops too many edge cells (was the case for the tree's second tier).",
                missing <= inside * 0.003f
            )
        }
    }
}
