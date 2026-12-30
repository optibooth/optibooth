package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.Rect
import de.optibooth.core.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device ML Kit face detection and face-aware crop calculation so collage slots
 * center on people instead of cutting off heads with a static geometric center crop.
 */
object SmartCropProcessor {

    private const val TAG = "SmartCropProcessor"

    private val detector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(options)
    }

    /**
     * Detects face bounding boxes in [bitmap] synchronously (call from a background thread).
     * Returns null on error, timeout, or in unit-test environments without Play/MLKit runtime: nobody knows then.
     */
    fun detectFacesBlocking(bitmap: Bitmap, timeoutMs: Long = 1500L): List<Rect>? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val faces = Tasks.await(detector.process(image), timeoutMs, TimeUnit.MILLISECONDS)
            faces.map { it.boundingBox }
        } catch (t: Throwable) {
            Log.w(TAG, "Face detection fallback to center crop: ${t.message}")
            null
        }
    }

    /** Detection runs on a downscale whose long side is at most this (fast, memory-light). */
    const val DETECT_MAX_DIM = 1024

    /** Face boxes normalized to 0..1 of the analysed image (resolution independent). */
    data class NormBox(val l: Float, val t: Float, val r: Float, val b: Float)

    private val jvmFaceCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<NormBox>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<NormBox>>?) = size > 64
        }
    )

    /**
     * Face boxes for [bitmap] in its own pixel space. Detection runs on a ≤ [DETECT_MAX_DIM]
     * downscale (same result for preview- and print-sized decodes of a photo) and is cached per
     * [cacheKey] (e.g. content fingerprint + mirror flag), so re-renders never re-detect.
     */
    fun detectFaces(bitmap: Bitmap, cacheKey: String?): List<Rect> {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return emptyList()
        val cached = cacheKey?.let { jvmFaceCache[it] }
        val norm = cached ?: run {
            val scale = ImageMath.fitScale(bitmap.width, bitmap.height, DETECT_MAX_DIM)
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            try {
                val boxes = detectFacesBlocking(small) ?: return emptyList() // not remembered: the next render asks again
                normalize(boxes.map { CropBounds(it.left, it.top, it.right, it.bottom) }, small.width, small.height)
            } finally {
                if (small !== bitmap) small.recycle()
            }
        }
        if (cacheKey != null && cached == null) jvmFaceCache[cacheKey] = norm
        return denormalize(norm, bitmap.width, bitmap.height).map { Rect(it.left, it.top, it.right, it.bottom) }
    }

    fun normalize(boxes: List<CropBounds>, w: Int, h: Int): List<NormBox> {
        if (w <= 0 || h <= 0) return emptyList()
        return boxes.filter { it.width > 0 && it.height > 0 }.map {
            NormBox(it.left / w.toFloat(), it.top / h.toFloat(), it.right / w.toFloat(), it.bottom / h.toFloat())
        }
    }

    fun denormalize(boxes: List<NormBox>, w: Int, h: Int): List<CropBounds> = boxes.map {
        CropBounds(
            (it.l * w).roundToInt().coerceIn(0, w), (it.t * h).roundToInt().coerceIn(0, h),
            (it.r * w).roundToInt().coerceIn(0, w), (it.b * h).roundToInt().coerceIn(0, h)
        )
    }

    /**
     * Pure-Kotlin bounds representation so crop geometry is unit-testable without Android stubs.
     */
    data class CropBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * Computes a source crop [Rect] within [srcW] x [srcH] matching the aspect ratio of
     * [dstW] x [dstH], shifted so the union of [faceBoxes] is kept inside and centered
     * (with slight headroom bias when cropping vertically).
     */
    fun computeFaceAwareSrcRect(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        faceBoxes: List<Rect>
    ): Rect {
        val bounds = computeFaceAwareCropBounds(
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH,
            faceBoxes = faceBoxes.map { CropBounds(it.left, it.top, it.right, it.bottom) }
        )
        return Rect(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    fun computeFaceAwareCropBounds(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        faceBoxes: List<CropBounds>
    ): CropBounds {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
            return CropBounds(0, 0, max(1, srcW), max(1, srcH))
        }
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val dstRatio = dstW.toFloat() / dstH.toFloat()

        val validFaces = faceBoxes.filter { it.width > 0 && it.height > 0 }

        if (srcRatio > dstRatio) {
            val cropW = (srcH * dstRatio).roundToInt().coerceIn(1, srcW)
            val targetCenterX = if (validFaces.isEmpty()) {
                srcW / 2f
            } else {
                val minX = validFaces.minOf { it.left }
                val maxX = validFaces.maxOf { it.right }
                (minX + maxX) / 2f
            }
            val x0 = (targetCenterX - cropW / 2f).roundToInt().coerceIn(0, srcW - cropW)
            return CropBounds(x0, 0, x0 + cropW, srcH)
        } else {
            val cropH = (srcW / dstRatio).roundToInt().coerceIn(1, srcH)
            val targetCenterY = if (validFaces.isEmpty()) {
                srcH / 2f
            } else {
                val minY = validFaces.minOf { it.top }
                val maxY = validFaces.maxOf { it.bottom }
                val faceUnionH = max(1, maxY - minY)
                // Slight upward bias (0.42 instead of 0.50) preserves hair/headroom above faces.
                minY + faceUnionH * 0.42f
            }
            val y0 = (targetCenterY - cropH / 2f).roundToInt().coerceIn(0, srcH - cropH)
            return CropBounds(0, y0, srcW, y0 + cropH)
        }
    }
}
