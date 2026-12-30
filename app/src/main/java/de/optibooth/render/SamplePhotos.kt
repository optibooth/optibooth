package de.optibooth.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import kotlin.math.max

/** Two guests in several poses, for collages without photos of their own (`assets/samples`). */
internal class SamplePhotos(private val assets: () -> AssetManager) {

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** Pose [index] cropped to [w] x [h]. The caller owns the bitmap. */
    fun photo(index: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val pose = pose(index % COUNT, max(out.width, out.height))
        val scale = max(out.width / pose.width.toFloat(), out.height / pose.height.toFloat())
        val left = (out.width - pose.width * scale) / 2f
        val top = (out.height - pose.height * scale) / 2f
        Canvas(out).drawBitmap(pose, null, RectF(left, top, left + pose.width * scale, top + pose.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun pose(index: Int, needed: Int): Bitmap {
        val sample = if (needed * 2 <= SOURCE_HEIGHT) 2 else 1
        return cache["$index/$sample"] ?: assets().open("samples/pose_${index + 1}.webp").use { input ->
            checkNotNull(BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sample })) { "sample photo $index" }
        }.also { cache.put("$index/$sample", it) }
    }

    companion object {
        const val COUNT = 6
        private const val SOURCE_HEIGHT = 1006
        private const val CACHE_BYTES = 12 * 1024 * 1024
    }
}
