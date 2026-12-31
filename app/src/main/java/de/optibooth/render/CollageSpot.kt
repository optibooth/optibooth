package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.PhotoQuality

/**
 * Where a photo is in a finished collage, with its card or the edge of its shape. [x], [y]: middle, [w], [h]: size before
 * it is turned by [degrees], all as parts of the width and height of the collage.
 */
class CollageSpot(val x: Float, val y: Float, val w: Float, val h: Float, val degrees: Float) {
    companion object {
        /** White edge and shadow of a shape, part of its size; it lies outside of the outline. */
        private const val SHAPE_EDGE = 0.04f

        /** One for each photo, in the order they were taken; of a photo that repeats itself (mosaic) the [mainSlot]. */
        fun of(mode: CaptureMode, look: CollageLook, hasTitle: Boolean): List<CollageSpot> {
            // All sizes have the same proportions.
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val slots = CollageLayout.slots(mode, look.style, w, h, hasTitle, look.mosaicColumns)
            return (0 until mode.photoCount).mapNotNull { slots.mainSlot(it) }.map { s ->
                val b = if (s.shape == PhotoShape.RECT) s.cardBounds() else shapeBounds(s.outline())
                // A card is wider at the bottom: its middle turns around the middle of the photo.
                val a = Math.toRadians(s.rotationDeg.toDouble())
                val (cx, cy) = (s.left + s.right) / 2.0 to (s.top + s.bottom) / 2.0
                val (dx, dy) = (b[0] + b[2]) / 2.0 - cx to (b[1] + b[3]) / 2.0 - cy
                CollageSpot(
                    x = ((cx + dx * Math.cos(a) - dy * Math.sin(a)) / w).toFloat(), y = ((cy + dx * Math.sin(a) + dy * Math.cos(a)) / h).toFloat(),
                    w = (b[2] - b[0]) / w, h = (b[3] - b[1]) / h, degrees = s.rotationDeg
                )
            }
        }

        private fun shapeBounds(outline: FloatArray): FloatArray {
            val xs = outline.filterIndexed { i, _ -> i % 2 == 0 }
            val ys = outline.filterIndexed { i, _ -> i % 2 == 1 }
            val edge = SHAPE_EDGE * maxOf(xs.max() - xs.min(), ys.max() - ys.min())
            return floatArrayOf(xs.min() - edge, ys.min() - edge, xs.max() + edge, ys.max() + edge)
        }
    }
}
