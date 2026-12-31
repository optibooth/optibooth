package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import java.io.File
import kotlin.math.hypot

/** A photo in a saved collage. [x], [y]: middle of its place, [w], [h]: size, all as parts of the width and height of the collage. */
class CollageShot(
    /** As the camera took it. */
    val file: File,
    val mirrored: Boolean,
    val look: PhotoLook,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    /** Width by height of the place. */
    val aspect: Float,
    val degrees: Float
) {
    companion object {
        /**
         * Where the photos of a collage are, in the order they were taken; [photo] gives file and mirroring for the
         * index of a shot, null if it is gone. Of a photo that repeats itself (mosaic) the place next to the middle.
         */
        fun of(mode: CaptureMode, look: CollageLook, photoLook: PhotoLook, hasTitle: Boolean, photo: (Int) -> Pair<File, Boolean>?): List<CollageShot> {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            return CollageLayout.slots(mode, look.style, w, h, hasTitle, look.mosaicColumns)
                .groupBy { it.shotIndex }.toSortedMap()
                .mapNotNull { (index, places) ->
                    val (file, mirrored) = photo(index) ?: return@mapNotNull null
                    val s = places.minBy { hypot((it.left + it.right - w) / 2.0, (it.top + it.bottom - h) / 2.0) }
                    CollageShot(
                        file, mirrored, photoLook,
                        x = (s.left + s.right) / 2f / w, y = (s.top + s.bottom) / 2f / h,
                        w = s.width / w.toFloat(), h = s.height / h.toFloat(),
                        aspect = s.width / s.height.coerceAtLeast(1).toFloat(), degrees = s.rotationDeg
                    )
                }
        }
    }
}
