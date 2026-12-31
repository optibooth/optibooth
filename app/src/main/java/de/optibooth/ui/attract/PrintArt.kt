package de.optibooth.ui.attract

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import de.optibooth.render.ImageMath
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A photo as a paper print: white border and shadow are drawn into the picture once, so that dozens
 * of them can move without any effect being computed per frame.
 */
internal object PrintArt {
    /** Transparent room for the shadow around the paper, part of its long side. */
    private const val ROOM = 0.07f
    const val BORDER = 0.022f
    private const val SOFT_PX = 120
    private const val SOFT_RADIUS = 3

    /** [photo] on paper whose long side has [longSide] pixels. [forGpu]: for one that is drawn in about this size, without a copy in main memory. */
    fun bake(photo: Bitmap, longSide: Int, forGpu: Boolean = false, mirrored: Boolean = false): ImageBitmap {
        val scale = longSide / max(photo.width, photo.height).toFloat()
        val w = photo.width * scale
        val h = photo.height * scale
        val room = longSide * ROOM
        val border = longSide * BORDER
        val out = Bitmap.createBitmap((w + 2 * room).roundToInt(), (h + 2 * room).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(room * 0.62f, 0f, room * 0.26f, Color.argb(150, 0, 0, 0))
        }
        canvas.drawRect(room, room, room + w, room + h, paper)
        if (mirrored) canvas.scale(-1f, 1f, room + w / 2, 0f)
        canvas.drawBitmap(
            photo, null, RectF(room + border, room + border, room + w - border, room + h - border),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        )
        // Uploaded here and now: the first frame that shows it does not have to wait for it.
        if (forGpu) out.copy(Bitmap.Config.HARDWARE, false)?.let {
            out.recycle()
            return it.asImageBitmap()
        }
        // Drawn much smaller than it is: without these it glitters while it moves.
        out.setHasMipMap(true)
        out.prepareToDraw()
        return out.asImageBitmap()
    }

    /** The same print out of focus, tiny: it is only drawn enlarged. */
    fun soften(print: Bitmap): ImageBitmap {
        val scale = SOFT_PX / max(print.width, print.height).toFloat()
        val w = (print.width * scale).roundToInt().coerceAtLeast(1)
        val h = (print.height * scale).roundToInt().coerceAtLeast(1)
        // Halved step by step: one large step would skip pixels.
        var small = print
        while (small.width / 2 >= w * 2) {
            val half = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
            if (small !== print) small.recycle()
            small = half
        }
        val tiny = Bitmap.createScaledBitmap(small, w, h, true)
        if (small !== print && small !== tiny) small.recycle()
        val pixels = IntArray(w * h).also { tiny.getPixels(it, 0, w, 0, 0, w, h) }
        // Premultiplied, or the transparent edge would bleed dark into the paper.
        val alpha = IntArray(pixels.size) { pixels[it] ushr 24 }
        val channels = intArrayOf(16, 8, 0).map { shift -> IntArray(pixels.size) { (pixels[it] shr shift and 0xFF) * alpha[it] / 255 } }
        val tmp = IntArray(pixels.size)
        repeat(2) { (channels + listOf(alpha)).forEach { ImageMath.boxBlur(it, tmp, w, h, SOFT_RADIUS) } }
        for (i in pixels.indices) {
            val a = alpha[i]
            fun channel(c: Int) = if (a == 0) 0 else (channels[c][i] * 255 / a).coerceAtMost(255)
            pixels[i] = (a shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out.asImageBitmap()
    }

    fun colorsOf(photo: Bitmap): PhotoColors {
        val small = Bitmap.createScaledBitmap(photo, 32, 32, true)
        val pixels = IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
        return PhotoColors.of(pixels)
    }

    /** Draws a [bake]d print of [aspect] whose paper has the long side [side], in px, around [center]. */
    fun DrawScope.drawPrint(print: ImageBitmap, aspect: Float, center: Offset, side: Float, degrees: Float, alpha: Float = 1f) {
        if (alpha <= 0.004f || side < 1f) return
        val w = (if (aspect >= 1f) side else side * aspect) + 2 * ROOM * side
        val h = (if (aspect >= 1f) side / aspect else side) + 2 * ROOM * side
        // The picture keeps its size in whole pixels, the matrix does the rest: no jitter in slow moves.
        withTransform({
            translate(center.x, center.y)
            rotate(degrees, Offset.Zero)
            scale(w / print.width, h / print.height, Offset.Zero)
            translate(-print.width / 2f, -print.height / 2f)
        }) {
            drawImage(print, dstOffset = IntOffset.Zero, dstSize = IntSize(print.width, print.height), alpha = alpha.coerceAtMost(1f), filterQuality = FilterQuality.Medium)
        }
    }
}
