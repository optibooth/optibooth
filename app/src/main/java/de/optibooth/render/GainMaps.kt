package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Ultra HDR: a photo carries a small second picture that tells HDR screens how much brighter each spot
 * is. Android keeps it on a decoded bitmap and writes it into the JPEG again, but not through a [Canvas].
 */
internal object GainMaps {

    /** Same turn, mirroring and crop for the gain map of [src] as [matrix] did for the picture, on [out]. */
    fun carryOver(src: Bitmap, matrix: Matrix, out: Bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val from = src.gainmap ?: return
        val contents = from.gainmapContents
        // Picture pixels -> map pixels; the map is smaller, by the same factor before and after.
        val sx = contents.width.toFloat() / src.width
        val sy = contents.height.toFloat() / src.height
        val turned = FloatArray(9).also(matrix::getValues)[Matrix.MSCALE_X] == 0f
        val outX = if (turned) sy else sx
        val outY = if (turned) sx else sy
        val target = Bitmap.createBitmap(
            (out.width * outX).toInt().coerceAtLeast(1), (out.height * outY).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        val m = Matrix().apply {
            setScale(1f / sx, 1f / sy)
            postConcat(matrix)
            postScale(target.width.toFloat() / out.width, target.height.toFloat() / out.height)
        }
        draw(contents, m, target)
        out.gainmap = withParameters(from, target)
    }

    /**
     * Paints [overlay] (a frame) onto [picture]. Android drops the gain map of a bitmap as soon as a
     * [Canvas] is made for it, so it is put back, dark where the overlay lies: that is no light of the scene.
     */
    fun drawOnto(picture: Bitmap, overlay: (Canvas, width: Int, height: Int) -> Unit) {
        val map = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) picture.gainmap else null
        overlay(Canvas(picture), picture.width, picture.height)
        if (map == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        // A copy: the decoded map may be read-only.
        val contents = map.gainmapContents.let { from ->
            Bitmap.createBitmap(from.width, from.height, Bitmap.Config.ARGB_8888).also { draw(from, Matrix(), it) }
        }
        val canvas = Canvas(contents)
        val black = Paint().apply { colorFilter = PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN) }
        val layer = canvas.saveLayer(null, black)
        overlay(canvas, contents.width, contents.height)
        canvas.restoreToCount(layer)
        picture.gainmap = withParameters(map, contents)
    }

    fun remove(picture: Bitmap) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) picture.gainmap = null
    }

    /** Single-channel maps are stored as transparency: white on black gives the same values as a picture. */
    private fun draw(contents: Bitmap, m: Matrix, target: Bitmap) {
        val canvas = Canvas(target)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(contents, m, Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE })
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun withParameters(from: Gainmap, contents: Bitmap) = Gainmap(contents).apply {
        from.ratioMin.let { setRatioMin(it[0], it[1], it[2]) }
        from.ratioMax.let { setRatioMax(it[0], it[1], it[2]) }
        from.gamma.let { setGamma(it[0], it[1], it[2]) }
        from.epsilonSdr.let { setEpsilonSdr(it[0], it[1], it[2]) }
        from.epsilonHdr.let { setEpsilonHdr(it[0], it[1], it[2]) }
        displayRatioForFullHdr = from.displayRatioForFullHdr
        minDisplayRatioForHdrTransition = from.minDisplayRatioForHdrTransition
    }
}
