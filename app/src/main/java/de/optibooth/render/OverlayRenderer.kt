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
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import android.graphics.Matrix
import de.optibooth.settings.EventDate
import de.optibooth.settings.RetiredFrames
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameLayout
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FramePlan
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
    /** Printed under the title; null = today. */
    val date: LocalDate? = null,
    /**
     * Fixed frame per photo (editor, re-edit). null = assign from [framePool] / the given frame id
     * (live capture: the only place where frames are picked at random).
     */
    val shotFrames: List<String>? = null
)

/** What the collage needs of the frames. */
internal class FramePainter(
    val plan: (frameId: String, photoAspect: Float, frameText: String) -> FramePlan,
    val draw: (canvas: Canvas, dst: Rect, frameId: String, frameText: String, date: LocalDate) -> Boolean
)

class OverlayRenderer(context: Context) : FramePreviewStore {

    private val frameStore = FrameStore(context)
    private val samples = SamplePhotos { context.assets }
    private val collageRenderer = CollageRenderer(
        fonts = CollageFonts(frameStore::loadAssetTypeface),
        samples = samples,
        frames = FramePainter(::framePlan, ::applyOverlayOnRect)
    )

    override fun listFrames(): List<FrameOption> = frameStore.listFrames()

    /** Frame tile preview (3:2), transparent where the photo goes. */
    override fun getFrameBitmap(
        frameId: String,
        maxDim: Int,
        frameText: String
    ): Bitmap? = renderFrameOverlay(frameId, maxDim, (maxDim * 2) / 3, frameText)

    override fun renderFrameOverlay(frameId: String, width: Int, height: Int, frameText: String): Bitmap? {
        if (frameId == "none" || frameId == FrameStore.RANDOM_FRAME_ID || width <= 0 || height <= 0) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (applyOverlayOnRect(Canvas(bmp), Rect(0, 0, width, height), frameId, frameText)) return bmp
        bmp.recycle()
        return null
    }

    override fun framePlan(frameId: String, photoAspect: Float, frameText: String): FramePlan =
        if (frameId == "none" || frameId == FrameStore.RANDOM_FRAME_ID) FramePlan.over(photoAspect) else frameStore.plan(frameId, photoAspect, frameText)

    override fun renderFramePreview(
        frameId: String,
        aspect: Float,
        maxDim: Int,
        frameText: String,
        highlightPartId: String?
    ): Bitmap? {
        val frame = frameStore.loadAdaptiveFrame(frameId, frameText) ?: return null
        // As the result will be: a frame with an opening may keep its own format.
        val plan = frameStore.plan(frameId, aspect, frameText)
        val w = if (plan.aspect >= 1f) maxDim else (maxDim * plan.aspect).toInt().coerceAtLeast(1)
        val h = if (plan.aspect >= 1f) (maxDim / plan.aspect).toInt().coerceAtLeast(1) else maxDim
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val (left, top, right, bottom) = plan.photoRect(0f, 0f, w.toFloat(), h.toFloat())
        c.drawRect(left, top, right, bottom, Paint().apply {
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

    override fun designPreview(frameId: String): ByteArray? {
        if (frameStore.designs.find(frameId) == null) return null
        val bmp = samples.photo(0, DESIGN_PREVIEW_W, DESIGN_PREVIEW_W * 2 / 3)
        return try {
            applyOverlayOnRect(Canvas(bmp), Rect(0, 0, bmp.width, bmp.height), frameId, DEFAULT_FRAME_TEXT)
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    fun processSinglePhoto(
        jpegBytes: ByteArray,
        mirror: Boolean,
        frameId: String,
        quality: PhotoQuality,
        frameText: String = DEFAULT_FRAME_TEXT,
        outputFormat: OutputFormat = OutputFormat.JPEG,
        maxFileSizeBytes: Int = 0,
        photoLook: PhotoLook = PhotoLook.NONE,
        /** Printed by the frame; null = today. */
        date: LocalDate? = null
    ): ByteArray = processSinglePhotoInternal(
        jpegBytes = jpegBytes,
        mirror = mirror,
        frameId = frameId,
        quality = quality,
        frameText = frameText,
        outputFormat = outputFormat,
        maxFileSizeBytes = maxFileSizeBytes,
        photoLook = photoLook,
        date = date ?: EventDate.today()
    )

    private fun processSinglePhotoInternal(
        jpegBytes: ByteArray,
        mirror: Boolean,
        frameId: String,
        quality: PhotoQuality,
        frameText: String,
        outputFormat: OutputFormat,
        maxFileSizeBytes: Int,
        photoLook: PhotoLook,
        date: LocalDate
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
        val picture = if (frameId == "none") null else pictureOf(jpegBytes, frameId, frameText, min(quality.maxSingleDim, MAX_SINGLE_LONG_SIDE))
        val maxLong = picture?.photoLong ?: min(quality.maxSingleDim, MAX_SINGLE_LONG_SIDE)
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
            if (picture != null) {
                val whole = placeInPicture(photoBmp, picture)
                photoBmp.recycle()
                photoBmp = whole
            }
            GainMaps.drawOnto(photoBmp) { canvas, w, h -> applyOverlayOnRect(canvas, Rect(0, 0, w, h), frameId, frameText, date) }
            BitmapCodec.compressBitmapOptimized(photoBmp, outputFormat, quality.jpegQuality, maxFileSizeBytes)
        } finally {
            photoBmp.recycle()
        }
    }

    /** A picture of its own format around the photo: [photo] is the opening, [photoLong] the size that fills it. */
    private class Picture(val w: Int, val h: Int, val photo: RectF, val photoLong: Int)

    /** Null: the frame lies on the whole photo. */
    private fun pictureOf(jpegBytes: ByteArray, frameId: String, frameText: String, maxLong: Int): Picture? {
        val (srcW, srcH) = BitmapCodec.orientedSize(jpegBytes) ?: return null
        val aspect = srcW / srcH.toFloat()
        val plan = framePlan(frameId, aspect, frameText)
        if (plan == FramePlan.over(aspect)) return null
        val scale = min(1f, maxLong / max(srcW, srcH).toFloat())
        val (w, h) = plan.pictureSize((srcW * scale).roundToInt(), (srcH * scale).roundToInt())
        val (l, t, r, b) = plan.photoRect(0f, 0f, w.toFloat(), h.toFloat())
        val cover = max((r - l) / srcW, (b - t) / srcH)
        return Picture(w, h, RectF(l, t, r, b), ceil(max(srcW, srcH) * cover).toInt() + 1)
    }

    private fun placeInPicture(photo: Bitmap, picture: Picture): Bitmap {
        val out = Bitmap.createBitmap(picture.w, picture.h, Bitmap.Config.ARGB_8888)
        val scale = max(picture.photo.width() / photo.width, picture.photo.height() / photo.height)
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate(picture.photo.centerX() - photo.width * scale / 2f, picture.photo.centerY() - photo.height * scale / 2f)
        }
        Canvas(out).drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
        GainMaps.carryOver(photo, m, out)
        return out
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
                photoLook = config.photoLook,
                date = config.date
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

    /** False: there is no such frame. [dst] has the format of [framePlan]. */
    private fun applyOverlayOnRect(canvas: Canvas, dst: Rect, frameId: String, frameText: String, date: LocalDate = EventDate.today()): Boolean {
        if (frameId == "none" || frameId == FrameStore.RANDOM_FRAME_ID) return false
        val id = RetiredFrames.current(frameId)
        val design = frameStore.designs.find(id)
        if (design != null) {
            frameStore.designs.draw(canvas, design, RectF(dst), frameText, date)
        } else {
            drawAdaptiveFrame(canvas, id, frameStore.loadAdaptiveFrame(id, frameText) ?: return false, RectF(dst))
        }
        return true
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
        private const val DESIGN_PREVIEW_W = 480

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
