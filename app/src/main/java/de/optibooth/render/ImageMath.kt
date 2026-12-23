package de.optibooth.render

import java.util.stream.IntStream
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin pixel math for the print pipeline (no Android dependencies → JVM unit-testable).
 */
internal object ImageMath {

    /**
     * Largest power-of-two decoder sample size that keeps the cover-cropped source
     * at least [targetW]x[targetH] px (never forces an upscale).
     */
    fun coverSampleSize(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        if (srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0) return 1
        val cover = min(srcW.toFloat() / targetW, srcH.toFloat() / targetH)
        var sample = 1
        while (cover / (sample * 2) >= 1f) sample *= 2
        return sample
    }

    /**
     * Largest power-of-two decoder sample size whose result still has a long side ≥ [maxLongSide]
     * (so the final exact downscale is always < 2x and never an upscale). 1 when the source
     * already fits. Note: the sampled result can still hold up to ~4x the target's pixels; to
     * land at the target during decode, combine with [densityScaling].
     */
    fun capSampleSize(srcW: Int, srcH: Int, maxLongSide: Int): Int {
        if (srcW <= 0 || srcH <= 0 || maxLongSide <= 0) return 1
        val long = max(srcW, srcH)
        var sample = 1
        while (long / (sample * 2) >= maxLongSide) sample *= 2
        return sample
    }

    /**
     * BitmapFactory `inDensity`/`inTargetDensity` pair that scales a decode whose long side is
     * [sampledLong] down to [maxLongSide] inside the decoder; null when no scaling is needed.
     */
    fun densityScaling(sampledLong: Int, maxLongSide: Int): Pair<Int, Int>? {
        if (sampledLong <= 0 || maxLongSide <= 0 || sampledLong <= maxLongSide) return null
        return sampledLong to maxLongSide
    }

    /** [w]x[h] scaled to fit [maxLongSide] (never upscaled, each side ≥ 1). */
    fun fitSize(w: Int, h: Int, maxLongSide: Int): Pair<Int, Int> {
        val s = fitScale(w, h, maxLongSide)
        if (s >= 1f) return w to h
        return max(1, kotlin.math.round(w * s).toInt()) to max(1, kotlin.math.round(h * s).toInt())
    }

    /** Uniform scale (≤ 1) that fits the long side of [w]x[h] into [maxLongSide]. */
    fun fitScale(w: Int, h: Int, maxLongSide: Int): Float {
        val long = max(w, h)
        if (long <= 0 || maxLongSide <= 0 || long <= maxLongSide) return 1f
        return maxLongSide.toFloat() / long
    }

    /** EXIF orientations that swap width and height (5..8). */
    fun swapsAxes(exifOrientation: Int): Boolean = exifOrientation in 5..8

    /**
     * Single affine transform (EXIF orientation → optional horizontal mirror → uniform scale) that
     * maps stored pixels of a [w]x[h] image onto the upright output. Returned as
     * `[scaleX, skewX, transX, skewY, scaleY, transY]` (android.graphics.Matrix value order) plus
     * the output size, so decode + rotate + mirror + resize is one draw instead of three copies.
     *
     * EXIF values: 1 normal, 2 flip-H, 3 rot-180, 4 flip-V, 5 transpose, 6 rot-90, 7 transverse, 8 rot-270.
     */
    data class Affine(val values: FloatArray, val outW: Int, val outH: Int) {
        fun mapX(x: Float, y: Float) = values[0] * x + values[1] * y + values[2]
        fun mapY(x: Float, y: Float) = values[3] * x + values[4] * y + values[5]
    }

    fun orientationAffine(w: Int, h: Int, exifOrientation: Int, mirror: Boolean, scale: Float = 1f): Affine {
        val fw = w.toFloat()
        val fh = h.toFloat()
        // x' = a*x + b*y + c ; y' = d*x + e*y + f (upright, unscaled)
        val m = when (exifOrientation) {
            2 -> floatArrayOf(-1f, 0f, fw, 0f, 1f, 0f)
            3 -> floatArrayOf(-1f, 0f, fw, 0f, -1f, fh)
            4 -> floatArrayOf(1f, 0f, 0f, 0f, -1f, fh)
            5 -> floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f)
            6 -> floatArrayOf(0f, -1f, fh, 1f, 0f, 0f)
            7 -> floatArrayOf(0f, -1f, fh, -1f, 0f, fw)
            8 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, fw)
            else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        }
        val uprightW = if (swapsAxes(exifOrientation)) fh else fw
        if (mirror) {
            m[0] = -m[0]; m[1] = -m[1]; m[2] = uprightW - m[2]
        }
        val s = if (scale > 0f) scale else 1f
        for (i in m.indices) m[i] *= s
        val outW = max(1, Math.round((if (swapsAxes(exifOrientation)) h else w) * s))
        val outH = max(1, Math.round((if (swapsAxes(exifOrientation)) w else h) * s))
        return Affine(m, outW, outH)
    }

    /**
     * Cheap, stable content fingerprint (size + CRC32 of the first and last 64 KB). Identical for
     * the same file whether read from disk or from memory; used as seed / cache key, not for security.
     */
    fun fingerprint(bytes: ByteArray): Long = fingerprint(bytes.size.toLong(), headTail(bytes))

    fun fingerprint(size: Long, headTail: ByteArray): Long {
        val crc = CRC32().apply { update(headTail) }.value
        return (size shl 32) xor crc
    }

    const val FINGERPRINT_CHUNK = 64 * 1024

    private fun headTail(bytes: ByteArray): ByteArray {
        if (bytes.size <= 2 * FINGERPRINT_CHUNK) return bytes
        val out = ByteArray(2 * FINGERPRINT_CHUNK)
        System.arraycopy(bytes, 0, out, 0, FINGERPRINT_CHUNK)
        System.arraycopy(bytes, bytes.size - FINGERPRINT_CHUNK, out, FINGERPRINT_CHUNK, FINGERPRINT_CHUNK)
        return out
    }

    /** File variant of [fingerprint]: reads only head and tail. */
    fun fingerprint(file: java.io.File): Long? = runCatching {
        val size = file.length()
        if (size <= 0L) return null
        java.io.RandomAccessFile(file, "r").use { raf ->
            val buf = if (size <= 2L * FINGERPRINT_CHUNK) {
                ByteArray(size.toInt()).also { raf.readFully(it) }
            } else {
                ByteArray(2 * FINGERPRINT_CHUNK).also {
                    raf.readFully(it, 0, FINGERPRINT_CHUNK)
                    raf.seek(size - FINGERPRINT_CHUNK)
                    raf.readFully(it, FINGERPRINT_CHUNK, FINGERPRINT_CHUNK)
                }
            }
            fingerprint(size, buf)
        }
    }.getOrNull()

    /**
     * Number of exact 2x halvings before the final (<2x) resample step.
     * Each halving is a 2x2 box average, so no source pixel is skipped (no aliasing).
     */
    fun halvingSteps(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        var w = srcW
        var h = srcH
        var steps = 0
        while (w / 2 >= targetW && h / 2 >= targetH && w >= 2 && h >= 2) {
            w /= 2
            h /= 2
            steps++
        }
        return steps
    }

    /**
     * Unsharp mask on packed ARGB pixels. Gaussian approximated by 3 box-blur passes per axis.
     * Processed in horizontal bands with a halo of `3*radius+1` rows, so results are identical
     * to a full-frame pass while temp memory stays O(width * bandHeight). Bands run in parallel.
     */
    fun unsharpMask(
        src: IntArray,
        w: Int,
        h: Int,
        radius: Int = 1,
        amount: Float = 0.5f,
        threshold: Int = 2,
        bandHeight: Int = 128,
        parallel: Boolean = true
    ): IntArray {
        require(src.size == w * h) { "pixel count mismatch" }
        val out = IntArray(src.size)
        if (w == 0 || h == 0) return out
        val r = radius.coerceAtLeast(1)
        val band = bandHeight.coerceAtLeast(1)
        val bandCount = (h + band - 1) / band
        val work = { b: Int ->
            val y0 = b * band
            processBand(src, out, w, h, y0, min(h, y0 + band), r, amount, threshold)
        }
        if (parallel && bandCount > 1) {
            IntStream.range(0, bandCount).parallel().forEach { work(it) }
        } else {
            for (b in 0 until bandCount) work(b)
        }
        return out
    }

    private fun processBand(
        src: IntArray,
        out: IntArray,
        w: Int,
        h: Int,
        y0: Int,
        y1: Int,
        r: Int,
        amount: Float,
        threshold: Int
    ) {
        val halo = 3 * r + 1
        val by0 = max(0, y0 - halo)
        val by1 = min(h, y1 + halo)
        val bh = by1 - by0
        val n = w * bh
        val ch = IntArray(n)
        val blur = IntArray(n)
        val tmp = IntArray(n)
        val base = by0 * w
        for (y in y0 until y1) {
            val row = y * w
            for (x in 0 until w) out[row + x] = src[row + x] and 0xFF000000.toInt()
        }
        for (shift in intArrayOf(16, 8, 0)) {
            for (i in 0 until n) ch[i] = (src[base + i] ushr shift) and 0xFF
            ch.copyInto(blur)
            repeat(3) { boxBlur(blur, tmp, w, bh, r) }
            for (y in y0 until y1) {
                val local = (y - by0) * w
                val row = y * w
                for (x in 0 until w) {
                    val o = ch[local + x]
                    val d = o - blur[local + x]
                    val v = if (abs(d) < threshold) o else (o + d * amount + 0.5f).toInt().coerceIn(0, 255)
                    out[row + x] = out[row + x] or (v shl shift)
                }
            }
        }
    }

    /** Separable box blur (horizontal then vertical), edges clamped. Result written back into [ch]. */
    internal fun boxBlur(ch: IntArray, tmp: IntArray, w: Int, h: Int, r: Int) {
        val div = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (k in -r..r) sum += ch[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / div
                sum += ch[row + (x + r + 1).coerceAtMost(w - 1)] - ch[row + (x - r).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (k in -r..r) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                ch[y * w + x] = sum / div
                sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
            }
        }
    }
}
