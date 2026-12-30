package de.optibooth.render.frame

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Part of a picture, as shares of its width and height. */
@Serializable
data class FrameWindow(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isFull: Boolean get() = this == FULL

    companion object {
        val FULL = FrameWindow(0f, 0f, 1f, 1f)
    }
}

/**
 * How a photo and its frame become one picture: [aspect] of the picture and the [window] the photo is
 * cropped to. Result, viewfinder, collage slot and video all ask this, so they show the same crop.
 */
data class FramePlan(val aspect: Float, val window: FrameWindow = FrameWindow.FULL) {

    /** Shape the photo is cropped to. */
    val photoAspect: Float get() = aspect * window.width / window.height

    /** The picture is as long as the photo: nothing of the photo's sharpness is made up. */
    fun pictureSize(photoW: Int, photoH: Int): Pair<Int, Int> {
        val long = maxOf(photoW, photoH)
        return if (aspect >= 1f) long to (long / aspect).roundToInt().coerceAtLeast(1) else (long * aspect).roundToInt().coerceAtLeast(1) to long
    }

    /** The window inside a picture at ([left], [top], [right], [bottom]). */
    fun photoRect(left: Float, top: Float, right: Float, bottom: Float): FloatArray {
        val w = right - left
        val h = bottom - top
        return floatArrayOf(left + window.left * w, top + window.top * h, left + window.right * w, top + window.bottom * h)
    }

    companion object {
        /** The frame lies on the whole photo and adapts to it. */
        fun over(photoAspect: Float) = FramePlan(photoAspect)

        /** Index of the format closest to [aspect]. */
        fun closest(aspect: Float, formats: List<Float>): Int = formats.indices.minBy { abs(ln(formats[it] / aspect)) }

        /** Largest rect of [aspect] in the middle of a [w] x [h] place: left, top, right, bottom. */
        fun fit(w: Float, h: Float, aspect: Float): FloatArray {
            val fw = minOf(w, h * aspect)
            val fh = fw / aspect
            return floatArrayOf((w - fw) / 2f, (h - fh) / 2f, (w + fw) / 2f, (h + fh) / 2f)
        }
    }
}
