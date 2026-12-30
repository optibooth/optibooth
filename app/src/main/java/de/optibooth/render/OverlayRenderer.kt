package de.optibooth.render

import de.optibooth.settings.defaultFrameText
import de.optibooth.settings.isSingleFrame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.DashPathEffect
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import java.io.File
import java.time.LocalDate
import kotlin.math.min
import kotlin.math.roundToInt
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameLayout
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.render.frame.FrameStore

data class CollageConfig(
    val showFooter: Boolean = true,
    val framesOnCollages: Boolean = true,
    val look: CollageLook = CollageLook(),
    val footerText: String = OverlayRenderer.DEFAULT_FRAME_TEXT,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val maxFileSizeBytes: Int = 0,
    val framePool: Set<String> = emptySet(),
    val smartCropEnabled: Boolean = false,
    val photoLook: PhotoLook = PhotoLook.NONE,
    /**
     * Seed for the per-photo frame assignment when [framePool] has ≥ 2 frames. null = derived from
     * the first photo's content, so live previews, the final render and the recipe agree.
     */
    val frameSeed: Long? = null,
    /** Tiles across a mosaic; other templates ignore it. */
    val mosaicColumns: Int = MOSAIC_COLUMNS,
    /** Printed under the title; null = today. */
    val date: LocalDate? = null,
    /**
     * Fixed frame per photo (editor, re-edit). null = assign from [framePool] / the given frame id
     * (live capture: the only place where frames are picked at random).
     */
    val shotFrames: List<String>? = null
)

class OverlayRenderer(context: Context) : FramePreviewStore {

    private val frameStore = FrameStore(context)
    private val collageRenderer = CollageRenderer(
        fonts = CollageFonts(frameStore::loadAssetTypeface),
        samples = SamplePhotos { context.assets },
        applyOverlayOnRect = ::applyOverlayOnRect
    )

    override fun listFrames(): List<FrameOption> = frameStore.listFrames()

    /** Frame tile preview: the adaptive frame composed at the source ratio (3:2), transparent. */
    override fun getFrameBitmap(
        frameId: String,
        maxDim: Int,
        frameText: String
    ): Bitmap? = renderFrameOverlay(frameId, maxDim, (maxDim * 2) / 3, frameText)

    override fun renderFrameOverlay(frameId: String, width: Int, height: Int, frameText: String): Bitmap? {
        if (frameId == "none" || frameId == FrameStore.RANDOM_FRAME_ID || width <= 0 || height <= 0) return null
        val frame = frameStore.loadAdaptiveFrame(frameId, frameText) ?: return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawAdaptiveFrame(Canvas(bmp), frameId, frame, RectF(0f, 0f, width.toFloat(), height.toFloat()))
        return bmp
    }

    override fun renderFramePreview(
        frameId: String,
        aspect: Float,
        maxDim: Int,
        frameText: String,
        highlightPartId: String?
    ): Bitmap? {
        val frame = frameStore.loadAdaptiveFrame(frameId, frameText) ?: return null
        val w = if (aspect >= 1f) maxDim else (maxDim * aspect).toInt().coerceAtLeast(1)
        val h = if (aspect >= 1f) (maxDim / aspect).toInt().coerceAtLeast(1) else maxDim
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(120, 146, 170), Color.rgb(64, 82, 104), Shader.TileMode.CLAMP)
        })
        drawAdaptiveFrame(c, frameId, frame, RectF(0f, 0f, w.toFloat(), h.toFloat()))
        if (highlightPartId != null) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (min(w, h) * 0.012f).coerceAtLeast(2f)
                color = Color.rgb(232, 207, 160)
                pathEffect = DashPathEffect(floatArrayOf(stroke(w, h) * 3f, stroke(w, h) * 2f), 0f)
            }
            FrameLayout.layout(frame, w.toFloat(), h.toFloat()).filter { it.partId == highlightPartId }.forEach {
                c.drawRect(it.dstL, it.dstT, it.dstR, it.dstB, stroke)
            }
        }
        return bmp
    }

    private fun stroke(w: Int, h: Int) = (min(w, h) * 0.012f).coerceAtLeast(2f)

    override fun framePartThumbnail(frameId: String, partId: String, frameText: String, maxDim: Int): Bitmap? {
        val frame = frameStore.loadAdaptiveFrame(frameId, frameText) ?: return null
        val piece = frame.parts.firstOrNull { it.id == partId }?.pieces?.firstOrNull() ?: return null
        val src = frameStore.loadFramePiece(frameId, frame.sourceKey, piece.file) ?: return null
        val scale = min(maxDim.toFloat() / src.width, maxDim.toFloat() / src.height)
        val thumb = Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true)
        // createScaledBitmap may hand back the cached piece itself; callers own (and may recycle) the result
        return if (thumb === src) src.copy(Bitmap.Config.ARGB_8888, false) else thumb
    }

    override fun loadAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? =
        frameStore.loadAdaptiveFrame(frameId, frameText)

    override fun saveAdaptiveFrame(frameId: String, frame: AdaptiveFrame) = frameStore.saveAdaptiveFrame(frameId, frame)

    override fun redetectAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? =
        frameStore.redetectAdaptiveFrame(frameId, frameText)

    /** Draws [frame] into [dst] using the shared [FrameLayout] (no distortion, integer-snapped tiles). */
    private fun drawAdaptiveFrame(canvas: Canvas, frameId: String, frame: AdaptiveFrame, dst: RectF) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        for (op in FrameLayout.layout(frame, dst.width(), dst.height())) {
            val bmp = frameStore.loadFramePiece(frameId, frame.sourceKey, op.file) ?: continue
            val src = Rect(op.srcL.roundToInt(), op.srcT.roundToInt(), op.srcR.roundToInt(), op.srcB.roundToInt())
            if (src.width() <= 0 || src.height() <= 0) continue
            val d = Rect(
                (dst.left + op.dstL).roundToInt(), (dst.top + op.dstT).roundToInt(),
                (dst.left + op.dstR).roundToInt(), (dst.top + op.dstB).roundToInt()
            )
            if (d.width() <= 0 || d.height() <= 0) continue
            canvas.drawBitmap(bmp, src, d, paint)
        }
    }

    override fun importCustomOverlay(uri: Uri): FrameOption? = frameStore.importCustomOverlay(uri)

    override fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption? =
        frameStore.importCustomOverlayBytes(bytes, label)

    override fun deleteCustomOverlay(frameId: String) = frameStore.deleteCustomOverlay(frameId)

    fun processSinglePhoto(
        jpegBytes: ByteArray,
        mirror: Boolean,
        frameId: String,
        quality: PhotoQuality,
        frameText: String = DEFAULT_FRAME_TEXT,
        outputFormat: OutputFormat = OutputFormat.JPEG,
        maxFileSizeBytes: Int = 0,
        photoLook: PhotoLook = PhotoLook.NONE
    ): ByteArray = processSinglePhotoInternal(
        jpegBytes = jpegBytes,
        mirror = mirror,
        frameId = frameId,
        quality = quality,
        frameText = frameText,
        outputFormat = outputFormat,
        maxFileSizeBytes = maxFileSizeBytes,
        photoLook = photoLook
    )

    private fun processSinglePhotoInternal(
        jpegBytes: ByteArray,
        mirror: Boolean,
        frameId: String,
        quality: PhotoQuality,
        frameText: String,
        outputFormat: OutputFormat,
        maxFileSizeBytes: Int,
        photoLook: PhotoLook
    ): ByteArray {
        val needsResize = quality.maxSingleDim < Int.MAX_VALUE
        val needsRecompress = outputFormat != OutputFormat.JPEG ||
            (maxFileSizeBytes in 1 until jpegBytes.size)
        val needsEffects = photoLook != PhotoLook.NONE
        if (!mirror && frameId == "none" && !needsResize && !needsRecompress && !needsEffects) {
            return jpegBytes
        }

        // One bounded decode: sampled → EXIF rotate + mirror + exact downscale in a single draw,
        // mutable result (no immutable→mutable copy). FULL is capped at the FULL collage size.
        val maxLong = min(quality.maxSingleDim, MAX_SINGLE_LONG_SIDE)
        var photoBmp = BitmapCodec.decodeUpright(jpegBytes, maxLong, mirror) ?: return jpegBytes

        if (photoLook != PhotoLook.NONE) {
            val graded = try {
                GpuEffectsRenderer.applyPhotoLook(photoBmp, photoLook)
            } catch (t: Throwable) {
                photoBmp.recycle()
                throw t
            }
            // The brightness of the HDR part was made for the original colors, not for those of the look.
            GainMaps.remove(graded)
            if (graded !== photoBmp) {
                photoBmp.recycle()
                photoBmp = graded
            }
        }
        if (!photoBmp.isMutable) { // defensive: every path above returns mutable bitmaps
            val mutable = photoBmp.copy(Bitmap.Config.ARGB_8888, true)
            photoBmp.recycle()
            photoBmp = mutable
        }

        return try {
            GainMaps.drawOnto(photoBmp) { canvas, w, h -> applyOverlayOnRect(canvas, Rect(0, 0, w, h), frameId, frameText) }
            BitmapCodec.compressBitmapOptimized(photoBmp, outputFormat, quality.jpegQuality, maxFileSizeBytes)
        } finally {
            photoBmp.recycle()
        }
    }

    fun buildCollage(
        shots: List<ByteArray>,
        mode: CaptureMode,
        quality: PhotoQuality,
        mirror: Boolean,
        frameId: String,
        frameText: String = DEFAULT_FRAME_TEXT,
        config: CollageConfig = CollageConfig(footerText = frameText)
    ): ByteArray = collageRenderer.buildCollage(shots, mode, quality, mirror, frameId, frameText, config)

    fun buildCollagePreview(
        shots: List<ByteArray>,
        mode: CaptureMode,
        maxW: Int = 720,
        maxH: Int = 480,
        mirror: Boolean,
        frameId: String,
        frameText: String = DEFAULT_FRAME_TEXT,
        config: CollageConfig = CollageConfig(footerText = frameText)
    ): Bitmap = collageRenderer.buildCollagePreview(shots, mode, maxW, maxH, mirror, frameId, frameText, config)

    override fun buildCollageBase(
        shots: List<ByteArray>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult = collageRenderer.buildCollageBase(shots, mode, maxW, maxH, mirror, frameId, frameText, config)

    fun buildEditableCollagePreview(
        slots: List<CollageSlotData?>,
        mode: CaptureMode,
        maxW: Int = 960,
        maxH: Int = 720,
        frameId: String,
        frameText: String = DEFAULT_FRAME_TEXT,
        config: CollageConfig = CollageConfig(footerText = frameText)
    ): CollagePreviewResult = collageRenderer.buildEditableCollagePreview(
        slotsData = slots,
        mode = mode,
        maxW = maxW,
        maxH = maxH,
        frameId = frameId,
        frameText = frameText,
        config = config
    )

    fun buildEditableCollage(
        slots: List<CollageSlotData?>,
        mode: CaptureMode,
        quality: PhotoQuality,
        frameId: String,
        frameText: String = DEFAULT_FRAME_TEXT,
        config: CollageConfig = CollageConfig(footerText = frameText)
    ): ByteArray {
        if (mode.isSingleFrame) {
            val slot = slots.firstOrNull { it != null } ?: return ByteArray(0)
            return processSinglePhoto(
                jpegBytes = slot.bytes,
                mirror = slot.mirrored,
                frameId = frameId,
                quality = quality,
                frameText = frameText,
                outputFormat = config.outputFormat,
                maxFileSizeBytes = config.maxFileSizeBytes,
                photoLook = config.photoLook
            )
        }
        return collageRenderer.buildEditableCollage(
            slotsData = slots,
            mode = mode,
            quality = quality,
            frameId = frameId,
            frameText = frameText,
            config = config
        )
    }

    override fun buildTemplatePreview(mode: CaptureMode, look: CollageLook, footerText: String, maxW: Int, maxH: Int, photo: Bitmap?): Bitmap =
        collageRenderer.buildTemplatePreview(mode, look, footerText, maxW, maxH, photo)

    fun compressBitmapOptimized(
        bitmap: Bitmap,
        format: OutputFormat,
        baseQuality: Int,
        maxFileSizeBytes: Int
    ): ByteArray = BitmapCodec.compressBitmapOptimized(bitmap, format, baseQuality, maxFileSizeBytes)

    private fun applyOverlayOnRect(canvas: Canvas, dst: Rect, frameId: String, frameText: String) {
        if (frameId == "none" || frameId == FrameStore.RANDOM_FRAME_ID) return
        val frame = frameStore.loadAdaptiveFrame(frameId, frameText) ?: return
        drawAdaptiveFrame(canvas, frameId, frame, RectF(dst))
    }

    data class SlotRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val shotIndex: Int = 0,
        val rotationDeg: Float = 0f,
        val shape: PhotoShape = PhotoShape.RECT,
        /** Rotation of the outline of [shape] only; the photo stays upright. */
        val tilt: Float = 0f,
        /** The photo is a tile of this larger [shape]: l, t, r, b. */
        val mosaic: List<Int>? = null,
        /** Card or white edge around the photo: left, top and right, and below it; 0 = none. */
        val cardSide: Int = 0,
        val cardBottom: Int = cardSide
    ) {
        val isCard: Boolean get() = cardSide > 0

        /** The photo with its card, not rotated: l, t, r, b. */
        fun cardBounds(): FloatArray =
            floatArrayOf((left - cardSide).toFloat(), (top - cardSide).toFloat(), (right + cardSide).toFloat(), (bottom + cardBottom).toFloat())

        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    companion object {
        /** Default title/frame text; the year follows the current date (no hard-coded year). */
        val DEFAULT_FRAME_TEXT: String
            get() = defaultFrameText()

        /** Long-side cap for processed single photos (= FULL collage width; 33–60 MP sources). */
        const val MAX_SINGLE_LONG_SIDE = 6000

        fun computeCanvasSize(mode: CaptureMode, quality: PhotoQuality): Pair<Int, Int> =
            CollageLayout.computeCanvasSize(mode, quality)

        fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? =
            BitmapCodec.decodeSampledBitmap(file, maxDim)
    }
}
