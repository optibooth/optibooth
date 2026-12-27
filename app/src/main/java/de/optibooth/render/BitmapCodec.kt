package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.settings.OutputFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.sqrt
import de.optibooth.io.MediaFiles

/**
 * Pure bitmap decoding, mirroring, center-crop, and size-bounded JPEG/WebP compression helpers.
 */
object BitmapCodec {

    private const val TAG = LogTags.APP

    fun mirrorBitmapIfNeeded(src: Bitmap, mirror: Boolean): Bitmap {
        if (!mirror) return src
        return transformOwned(src, ImageMath.orientationAffine(src.width, src.height, ExifInterface.ORIENTATION_NORMAL, mirror = true))
    }

    fun drawCenterCrop(canvas: Canvas, src: Bitmap, dst: Rect, paint: Paint) {
        drawSmartCrop(canvas, src, dst, paint, emptyList())
    }

    fun drawSmartCrop(
        canvas: Canvas,
        src: Bitmap,
        dst: Rect,
        paint: Paint,
        faceBoxes: List<Rect>
    ) {
        val srcRect = SmartCropProcessor.computeFaceAwareSrcRect(
            srcW = src.width,
            srcH = src.height,
            dstW = dst.width(),
            dstH = dst.height(),
            faceBoxes = faceBoxes
        )
        canvas.drawBitmap(src, srcRect, dst, paint)
    }

    fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap =
        transformOwned(src, ImageMath.orientationAffine(src.width, src.height, orientation, mirror = false))

    /**
     * Applies [affine] in ONE draw into a new mutable ARGB_8888 bitmap and recycles [src]
     * (which the caller must own). Returns [src] itself when the transform is the identity.
     */
    private fun transformOwned(src: Bitmap, affine: ImageMath.Affine, keepGainMap: Boolean = false): Bitmap {
        val v = affine.values
        val identity = v[0] == 1f && v[1] == 0f && v[2] == 0f && v[3] == 0f && v[4] == 1f && v[5] == 0f &&
            affine.outW == src.width && affine.outH == src.height
        if (identity && src.isMutable && src.config == Bitmap.Config.ARGB_8888) return src
        val out = Bitmap.createBitmap(affine.outW, affine.outH, Bitmap.Config.ARGB_8888)
        try {
            val m = Matrix().apply { setValues(floatArrayOf(v[0], v[1], v[2], v[3], v[4], v[5], 0f, 0f, 1f)) }
            Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            if (keepGainMap) GainMaps.carryOver(src, m, out)
        } catch (t: Throwable) {
            out.recycle()
            throw t
        }
        src.recycle()
        return out
    }

    fun readExifOrientation(bytes: ByteArray): Int = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    fun readExifOrientation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun bounds(bytes: ByteArray): BitmapFactory.Options? {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
        return b.takeIf { it.outWidth > 0 && it.outHeight > 0 }
    }

    private fun decodeOpts(sample: Int) = BitmapFactory.Options().apply {
        inSampleSize = sample.coerceAtLeast(1)
        inMutable = true
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    /** OOM fallbacks per decode: each retry halves the target (degraded photo beats a crash). */
    private const val OOM_RETRIES = 2
    private const val MIN_OOM_LONG_SIDE = 640

    /** Width and height as shown (EXIF orientation applied); null if [bytes] is no picture. */
    fun orientedSize(bytes: ByteArray): Pair<Int, Int>? = bounds(bytes)?.let { b ->
        val out = ImageMath.orientationAffine(b.outWidth, b.outHeight, readExifOrientation(bytes), mirror = false)
        out.outW to out.outH
    }

    /** Quick small preview as the sensor sees it, like a live-view frame. */
    fun decodeUnrotated(bytes: ByteArray, minShortSide: Int): Bitmap? {
        val b = bounds(bytes) ?: return null
        var sample = 1
        while (minOf(b.outWidth, b.outHeight) / (sample * 2) >= minShortSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts(sample))
    }

    /**
     * Legacy contract: sampled so the short side stays ≥ [maxDim] ([Int.MAX_VALUE] = full size),
     * EXIF-oriented. Orientation is applied in a single pass (no intermediate copies).
     */
    fun decodeSampledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val b = bounds(bytes) ?: return null
        var inSample = 1
        if (maxDim != Int.MAX_VALUE) {
            while (b.outWidth / (inSample * 2) >= maxDim && b.outHeight / (inSample * 2) >= maxDim) inSample *= 2
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts(inSample)) ?: return null
        return transformOwned(bmp, ImageMath.orientationAffine(bmp.width, bmp.height, readExifOrientation(bytes), mirror = false))
    }

    /**
     * Memory-bounded decode for outputs (single photos): decodes close to the target size inside
     * the decoder (ImageDecoder target size on API 28+, sample + density scaling before), then
     * EXIF orientation + optional mirror + exact fit to ≤ [maxLongSide] in ONE draw. Result is
     * mutable ARGB_8888.
     *
     * Peak memory ≈ decoder scratch (one sampled buffer, during the decode call only) + decoded
     * bitmap (≈ target) + output (target); on OutOfMemoryError it retries with half the size.
     */
    fun decodeUpright(bytes: ByteArray, maxLongSide: Int, mirror: Boolean): Bitmap? {
        val b = bounds(bytes) ?: return null
        val orientation = readExifOrientation(bytes)
        var limit = maxLongSide
        for (attempt in 0..OOM_RETRIES) {
            try {
                val decoded = decodeNearTarget(bytes, b.outWidth, b.outHeight, orientation, limit) ?: return null
                val bmp = decoded.first
                val pending = if (decoded.second) ExifInterface.ORIENTATION_NORMAL else orientation
                val scale = ImageMath.fitScale(bmp.width, bmp.height, limit)
                return transformOwned(bmp, ImageMath.orientationAffine(bmp.width, bmp.height, pending, mirror, scale), keepGainMap = true)
            } catch (oom: OutOfMemoryError) {
                if (attempt == OOM_RETRIES || limit <= MIN_OOM_LONG_SIDE) throw oom
                Log.w(TAG, "DECODE_OOM_RETRY limit=$limit -> ${limit / 2}")
                limit = (limit / 2).coerceAtLeast(MIN_OOM_LONG_SIDE)
            }
        }
        return null
    }

    /**
     * @return decoded bitmap and whether the decoder already applied the EXIF orientation.
     */
    private fun decodeNearTarget(bytes: ByteArray, rawW: Int, rawH: Int, orientation: Int, maxLongSide: Int): Pair<Bitmap, Boolean>? {
        // ImageDecoder applies EXIF orientation on its own; use it only where that is detectable
        // from the reported size (no rotation, or a 90° one on a non-square image).
        val detectable = orientation == ExifInterface.ORIENTATION_NORMAL ||
            (ImageMath.swapsAxes(orientation) && rawW != rawH)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && detectable) {
            decodeWithImageDecoder(bytes, rawW, rawH, orientation, maxLongSide)?.let { return it }
        }
        val sample = ImageMath.capSampleSize(rawW, rawH, maxLongSide)
        val opts = decodeOpts(sample)
        ImageMath.densityScaling(max(rawW, rawH) / sample, maxLongSide)?.let { (from, to) ->
            opts.inScaled = true
            opts.inDensity = from
            opts.inTargetDensity = to
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        bmp.density = Bitmap.DENSITY_NONE // never let a Canvas density-scale it again
        return bmp to false
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(bytes: ByteArray, rawW: Int, rawH: Int, orientation: Int, maxLongSide: Int): Pair<Bitmap, Boolean>? {
        var oriented = false
        val bmp = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                oriented = ImageMath.swapsAxes(orientation) && w == rawH && h == rawW
                val (tw, th) = ImageMath.fitSize(w, h, maxLongSide)
                if (tw != w || th != h) decoder.setTargetSize(tw, th)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
            }
        } catch (oom: OutOfMemoryError) {
            throw oom
        } catch (e: Exception) {
            Log.w(TAG, "IMAGE_DECODER_FALLBACK: ${e.message}")
            return null
        }
        if (bmp.config != Bitmap.Config.ARGB_8888) {
            // e.g. RGBA_F16 for HDR sources: one copy into the pipeline's format
            val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
            bmp.recycle()
            return (copy ?: return null) to oriented
        }
        return bmp to oriented
    }

    /**
     * Decodes [bytes] (EXIF-oriented, optionally mirrored in the same pass) with the largest
     * power-of-two sample size that still covers a [targetW]x[targetH] crop without upscaling
     * (see [ImageMath.coverSampleSize]). On OutOfMemoryError it retries with a larger sample.
     */
    fun decodeForCover(bytes: ByteArray, targetW: Int, targetH: Int, mirror: Boolean = false): Bitmap? {
        val b = bounds(bytes) ?: return null
        val orientation = readExifOrientation(bytes)
        val swapped = ImageMath.swapsAxes(orientation)
        val srcW = if (swapped) b.outHeight else b.outWidth
        val srcH = if (swapped) b.outWidth else b.outHeight
        var sample = ImageMath.coverSampleSize(srcW, srcH, targetW, targetH)
        for (attempt in 0..OOM_RETRIES) {
            try {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts(sample)) ?: return null
                return transformOwned(bmp, ImageMath.orientationAffine(bmp.width, bmp.height, orientation, mirror))
            } catch (oom: OutOfMemoryError) {
                if (attempt == OOM_RETRIES) throw oom
                Log.w(TAG, "DECODE_COVER_OOM_RETRY sample=$sample -> ${sample * 2}")
                sample *= 2
            }
        }
        return null
    }

    /** Mirrored/upright copy of a caller-owned (e.g. cached) bitmap; [src] is NOT recycled. */
    fun copyTransformed(src: Bitmap, mirror: Boolean): Bitmap {
        val a = ImageMath.orientationAffine(src.width, src.height, ExifInterface.ORIENTATION_NORMAL, mirror)
        val out = Bitmap.createBitmap(a.outW, a.outH, Bitmap.Config.ARGB_8888)
        val v = a.values
        val m = Matrix().apply { setValues(floatArrayOf(v[0], v[1], v[2], v[3], v[4], v[5], 0f, 0f, 1f)) }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
        // Boomerang clips: their first frame stands in wherever a still is needed (review, thumbs).
        if (MediaFiles.isVideo(file)) return MediaFiles.posterFrame(file, maxDim)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var inSample = 1
        while (w / inSample > maxDim || h / inSample > maxDim) {
            inSample *= 2
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts(inSample)) ?: return null
        return transformOwned(bmp, ImageMath.orientationAffine(bmp.width, bmp.height, readExifOrientation(file), mirror = false))
    }

    /**
     * Default print-grade DPI stamped into JFIF density fields. Standard for photo prints.
     */
    const val PRINT_DPI = 300

    /**
     * Patches a JFIF-wrapped JPEG's x/y density to the given DPI.
     * JFIF APP0 layout (offsets from file start): 0-1 SOI, 2-3 APP0 marker, 4-5 length,
     * 6-10 "JFIF\0", 11-12 version, 13 density units (1 = dots/inch), 14-15 Xdensity, 16-17 Ydensity.
     * Returns the input unchanged if the bytes don't start with SOI + JFIF APP0.
     */
    fun embedJpegDpi(bytes: ByteArray, dpi: Int = PRINT_DPI): ByteArray {
        if (bytes.size < 18) return bytes
        if ((bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) return bytes
        if ((bytes[2].toInt() and 0xFF) != 0xFF || (bytes[3].toInt() and 0xFF) != 0xE0) return bytes
        if (bytes[6].toInt().toChar() != 'J' || bytes[7].toInt().toChar() != 'F' ||
            bytes[8].toInt().toChar() != 'I' || bytes[9].toInt().toChar() != 'F' || bytes[10].toInt() != 0) return bytes
        val d = dpi.coerceIn(1, 0xFFFF)
        val out = bytes.copyOf()
        out[13] = 1 // units: dots per inch
        out[14] = ((d ushr 8) and 0xFF).toByte()
        out[15] = (d and 0xFF).toByte()
        out[16] = ((d ushr 8) and 0xFF).toByte()
        out[17] = (d and 0xFF).toByte()
        return out
    }

    /**
     * Compresses bitmap to JPEG or WebP with binary-search quality optimization and
     * adaptive downscaling if a max file size target is configured.
     */
    fun compressBitmapOptimized(
        bitmap: Bitmap,
        format: OutputFormat,
        baseQuality: Int,
        maxFileSizeBytes: Int
    ): ByteArray {
        val compressFmt = when (format) {
            OutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
            OutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        }
        val isJpeg = format == OutputFormat.JPEG

        fun encode(bmp: Bitmap, q: Int): ByteArray {
            val out = ByteArrayOutputStream(256 * 1024)
            // false = the stream failed (e.g. out of memory): the bytes would be a truncated picture.
            check(bmp.compress(compressFmt, q.coerceIn(30, 100), out)) { "picture could not be encoded" }
            val raw = out.toByteArray()
            return if (isJpeg) embedJpegDpi(raw) else raw
        }

        var bestBytes = encode(bitmap, baseQuality)
        if (maxFileSizeBytes <= 0 || bestBytes.size <= maxFileSizeBytes) {
            return bestBytes
        }

        var lo = 52
        var hi = (baseQuality - 1).coerceAtLeast(lo)
        var foundFit: ByteArray? = null
        for (step in 0 until 5) {
            if (lo > hi) break
            val mid = (lo + hi) / 2
            val candidate = encode(bitmap, mid)
            if (candidate.size <= maxFileSizeBytes) {
                foundFit = candidate
                lo = mid + 1
            } else {
                bestBytes = candidate
                hi = mid - 1
            }
        }
        if (foundFit != null) return foundFit

        var currentBmp = bitmap
        var ownsCurrent = false
        try {
            for (attempt in 0 until 2) {
                val ratio = sqrt(maxFileSizeBytes.toDouble() / bestBytes.size.toDouble()).toFloat() * 0.92f
                val scale = ratio.coerceIn(0.45f, 0.88f)
                val nw = (currentBmp.width * scale).toInt().coerceAtLeast(320)
                val nh = (currentBmp.height * scale).toInt().coerceAtLeast(240)
                val scaled = Bitmap.createScaledBitmap(currentBmp, nw, nh, true)
                if (ownsCurrent) currentBmp.recycle()
                currentBmp = scaled
                ownsCurrent = true
                bestBytes = encode(currentBmp, 78)
                if (bestBytes.size <= maxFileSizeBytes) return bestBytes
            }
            return bestBytes
        } finally {
            if (ownsCurrent && !currentBmp.isRecycled) {
                currentBmp.recycle()
            }
        }
    }
}
