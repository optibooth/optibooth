package de.optibooth.camera

import de.optibooth.core.LocalizedException
import de.optibooth.R
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import de.optibooth.core.Log
import androidx.core.graphics.createBitmap
import java.io.File
import java.nio.ByteBuffer
import java.util.stream.IntStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pure timing/sequence math of a boomerang clip (unit-tested). */
object BoomerangMath {
    const val MAX_CAPTURE_FPS = 15
    const val LOOPS = 3
    const val TARGET_LONG_SIDE = 1024

    /** Clip made of photos instead of live-view frames. */
    const val PHOTO_LONG_SIDE = 1600

    /** Frame indices of the clip: forward, then backward without repeating the turning points. */
    fun sequence(frameCount: Int, loops: Int = LOOPS): List<Int> {
        if (frameCount <= 0) return emptyList()
        if (frameCount == 1) return List(loops) { 0 }
        val one = (0 until frameCount) + (frameCount - 2 downTo 1)
        return List(loops) { one }.flatten() + 0
    }

    /** Playback runs ~1.5× faster than reality: the "boomerang" feel. */
    fun playbackFps(capturedFrames: Int, durationMs: Long): Int {
        if (capturedFrames <= 1 || durationMs <= 0) return 15
        val captureFps = capturedFrames * 1000.0 / durationMs
        return (captureFps * 1.5).roundToInt().coerceIn(15, 30)
    }

    /** Video size for a source aspect: long side [TARGET_LONG_SIDE], both sides multiples of 16. */
    fun videoSize(srcW: Int, srcH: Int, longSide: Int = TARGET_LONG_SIDE): Pair<Int, Int> {
        require(srcW > 0 && srcH > 0)
        val landscape = srcW >= srcH
        val long = min(longSide, max(srcW, srcH)).coerceAtLeast(16) / 16 * 16
        val shortExact = long.toDouble() * min(srcW, srcH) / max(srcW, srcH)
        val short = (shortExact / 16).roundToInt().coerceAtLeast(1) * 16
        return if (landscape) long to short else short to long
    }

    /** Fewer photos in [durationMs] look like a slide show: the live view makes the better clip. */
    fun minPhotos(durationMs: Long): Int = (durationMs / 250L).toInt()

    /** Minimum frame spacing when sampling the live view. */
    val minFrameIntervalMs: Long get() = 1000L / MAX_CAPTURE_FPS
}

/**
 * Time and cancellation budget of one encode (pure, unit-tested): the encoder loop polls it so a
 * wedged codec or an abandoned capture can never keep the booth busy.
 */
internal class EncodeBudget(
    timeoutMs: Long,
    private val checkpoint: () -> Unit = {},
    private val nanoTime: () -> Long = System::nanoTime
) {
    private val deadline = nanoTime() + timeoutMs * 1_000_000

    /** Throws the caller's cancellation (via [checkpoint]) or [EncodeTimeoutException]. */
    fun check() {
        checkpoint()
        if (nanoTime() - deadline > 0) throw EncodeTimeoutException()
    }
}

class EncodeTimeoutException :
    LocalizedException(R.string.capture_error_boomerang_encode, "boomerang encoding exceeded its time budget")

/**
 * Turns live-view frames into a looping MP4 (H.264, no audio). Frames are composed once
 * (crop-to-fill, mirror, look, frame overlay), converted to YUV once and then fed in boomerang
 * order with exact presentation timestamps.
 */
class BoomerangEncoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val photo: RectF = RectF(0f, 0f, width.toFloat(), height.toFloat())
) {
    /**
     * @param frames captured frames (any size/config), taken one at a time
     * @param recycle frees each frame after use; otherwise that is up to the caller
     * @param checkpoint throws to abort (coroutine cancellation); polled per frame and codec step
     * @param timeoutMs upper bound for the whole encode
     * @param decorate draws look and frame overlay onto the composed ARGB frame in place
     */
    fun encode(
        frames: Sequence<Bitmap>,
        mirror: Boolean,
        out: File,
        recycle: Boolean = false,
        checkpoint: () -> Unit = {},
        timeoutMs: Long = ENCODE_TIMEOUT_MS,
        decorate: (Bitmap) -> Bitmap
    ) {
        val started = System.nanoTime()
        val budget = EncodeBudget(timeoutMs, checkpoint)
        val yuv = frames.map { src ->
            budget.check()
            val composed = compose(src, mirror)
            if (recycle) src.recycle()
            val finished = decorate(composed)
            if (finished !== composed) composed.recycle()
            try {
                toI420(finished)
            } finally {
                finished.recycle()
            }
        }.toList()
        require(yuv.isNotEmpty()) { "no frames for the boomerang" }
        val prepared = System.nanoTime()
        val order = BoomerangMath.sequence(yuv.size, loops = 1).dropLast(1).ifEmpty { listOf(0) }
        writeMp4(order.map { yuv[it] }, BoomerangMath.LOOPS, out, budget)
        Log.i(TAG, "ENCODED prepareMs=${(prepared - started) / 1_000_000} codecMs=${(System.nanoTime() - prepared) / 1_000_000} pictures=${order.size}")
    }

    /** [src] fills [photo], the opening of a frame. */
    private fun compose(src: Bitmap, mirror: Boolean): Bitmap {
        val dst = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(dst)
        // Crop-to-fill around the center (source and video aspect may differ slightly).
        val scale = max(photo.width() / src.width, photo.height() / src.height)
        val m = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postScale(if (mirror) -scale else scale, scale)
            postTranslate(photo.centerX(), photo.centerY())
        }
        canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return dst
    }

    /** ARGB → planar I420 (BT.601, limited range). */
    private fun toI420(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 3 / 2)
        // Rows in parallel: 1.7 million pixels per frame of a burst.
        IntStream.range(0, h).parallel().forEach { y ->
            val row = y * w
            var uIndex = w * h + (y / 2) * (w / 2)
            var vIndex = uIndex + w * h / 4
            for (x in 0 until w) {
                val c = argb[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                out[row + x] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte()
                if (y and 1 == 0 && x and 1 == 0) {
                    out[uIndex++] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                    out[vIndex++] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                }
            }
        }
        return out
    }

    private class Sample(val data: ByteArray, val presentationUs: Long, val flags: Int)

    /** Encodes [frames] once and writes the result [loops] times: each round starts with a key frame of its own. */
    private fun writeMp4(frames: List<ByteArray>, loops: Int, out: File, budget: EncodeBudget) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * fps * 0.25).toInt().coerceIn(2_000_000, 10_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // The guests wait for the clip: as fast as the codec can, not at playback speed.
            setInteger(MediaFormat.KEY_PRIORITY, 1)
            setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var track = -1
        var muxing = false
        try {
            // Inside try: a failing muxer (I/O, full disk) must still release the hardware codec.
            val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var next = 0
            var inputDone = false
            var outputDone = false
            val frameUs = 1_000_000L / fps
            val samples = ArrayList<Sample>(frames.size)
            while (!outputDone) {
                budget.check()
                var fed = false
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(0)
                    if (inIndex >= 0) {
                        fed = true
                        if (next < frames.size) {
                            val image = codec.getInputImage(inIndex) ?: error("encoder provides no input image")
                            writeI420(frames[next], image)
                            codec.queueInputBuffer(inIndex, 0, width * height * 3 / 2, next * frameUs, 0)
                            next++
                        } else {
                            codec.queueInputBuffer(inIndex, 0, 0, next * frameUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        }
                    }
                }
                when (val outIndex = codec.dequeueOutputBuffer(info, if (fed) 0 else TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                        muxing = true
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIndex >= 0) {
                        val buf = codec.getOutputBuffer(outIndex)
                        if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            samples += Sample(ByteArray(info.size).also(buf::get), info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            // Writes the index: a clip without it cannot be played, so a failure must not be published.
            check(muxing && samples.isNotEmpty()) { "encoder delivered no video" }
            fun write(sample: Sample, offsetUs: Long) {
                info.set(0, sample.data.size, sample.presentationUs + offsetUs, sample.flags)
                mux.writeSampleData(track, ByteBuffer.wrap(sample.data), info)
            }
            val loopUs = frames.size * frameUs
            for (loop in 0 until loops) samples.forEach { write(it, loop * loopUs) }
            write(samples.first(), loops * loopUs) // ends where it began, so players that repeat the clip do not jump
            muxing = false
            mux.stop()
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            muxer?.let { m ->
                runCatching { if (muxing) m.stop() }.onFailure { Log.w(TAG, "MUXER_STOP_FAIL", it) }
                runCatching { m.release() }
            }
        }
    }

    /** Copies planar I420 into the codec's flexible YUV image, honoring row/pixel strides. */
    private fun writeI420(src: ByteArray, image: android.media.Image) {
        val planes = image.planes
        val chromaW = width / 2
        val chromaH = height / 2
        copyPlane(src, 0, width, height, planes[0])
        copyPlane(src, width * height, chromaW, chromaH, planes[1])
        copyPlane(src, width * height + chromaW * chromaH, chromaW, chromaH, planes[2])
    }

    private fun copyPlane(src: ByteArray, offset: Int, w: Int, h: Int, plane: android.media.Image.Plane) {
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (y in 0 until h) {
            val rowStart = y * rowStride
            if (pixelStride == 1) {
                buf.position(rowStart)
                buf.put(src, offset + y * w, w)
            } else {
                for (x in 0 until w) buf.put(rowStart + x * pixelStride, src[offset + y * w + x])
            }
        }
    }

    companion object {
        private const val TAG = "Boomerang"
        /** Wait for output only if the codec takes no more input. */
        private const val TIMEOUT_US = 5_000L

        /** Whole encode (compose + codec); typically a few seconds on the booth tablet. */
        const val ENCODE_TIMEOUT_MS = 45_000L

        /** Copy of a live frame small enough to keep ~45 of them (RGB_565, long side ≤ [maxLong]). */
        fun snapshot(src: Bitmap, maxLong: Int = BoomerangMath.TARGET_LONG_SIDE): Bitmap {
            val scale = min(1f, maxLong.toFloat() / max(src.width, src.height))
            val w = (src.width * scale).roundToInt().coerceAtLeast(1)
            val h = (src.height * scale).roundToInt().coerceAtLeast(1)
            val dst = createBitmap(w, h, Bitmap.Config.RGB_565)
            // Frames in graphics memory have to be fetched first.
            val readable = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
            Canvas(dst).drawBitmap(readable, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            if (readable !== src) readable.recycle()
            return dst
        }
    }
}
