package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.EventDate
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isSingleFrame
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CollageSlotData(
    val bytes: ByteArray,
    val mirrored: Boolean = false,
    /**
     * Optional pre-decoded, upright, unmirrored source (e.g. the editor's downscaled cache).
     * Owned by the caller: the renderer only reads it (never recycles it). [bytes] may be empty then.
     */
    val decoded: Bitmap? = null,
    /** Stable identity of the source for caches (faces, frame seed); null = derived from [bytes]. */
    val sourceKey: String? = null
)

/**
 * Renders collages, live/editor previews and the pictures of the template choice.
 *
 * An [Arrangement] says where the photos go, a [StyleSpec] how everything looks; both are plain data.
 * Print pipeline (final renders):
 * - canvas at least [PhotoQuality.MEDIUM], every photo resampled once to its slot pixels + unsharp mask
 * - all decoration vector (own drawings, OFL fonts), grain only on the paper
 * - JPEG q≥95, no file-size cap, no downscale, 300 DPI JFIF
 */
internal class CollageRenderer(
    fonts: CollageFonts,
    private val samples: SamplePhotos,
    private val applyOverlayOnRect: (Canvas, Rect, String, String) -> Unit
) {
    private val letterer = CollageLettering(fonts)
    private val motifs = MotifPainter(fonts)


    /** [hole]: no photo yet: the slot is punched transparent (immersive live-view base). */
    private class PreparedShot(val bitmap: Bitmap, val faces: List<Rect>, val hole: Boolean = false)

    private class RenderOpts(
        val final: Boolean,
        val nextShotIndex: Int
    )

    /** Provides the photo for shot `index`, sized to cover a `w`x`h` slot (null = empty slot). */
    private fun interface ShotSource {
        fun prepare(index: Int, w: Int, h: Int): PreparedShot?
    }

    /**
     * Prepared shots with use counting: a shot is prepared on first use and recycled right after
     * its LAST planned use, so at most the
     * shots still needed are alive instead of every shot until the end of the render.
     */
    private class ShotPool(private val source: ShotSource, plannedSlots: List<SlotRect>) {
        private val remaining = HashMap<Int, Int>().apply { plannedSlots.forEach { merge(it.shotIndex, 1, Int::plus) } }
        private val cache = HashMap<Int, PreparedShot?>()

        fun <T> use(index: Int, w: Int, h: Int, block: (PreparedShot?) -> T): T {
            val shot = if (cache.containsKey(index)) cache[index] else source.prepare(index, w, h).also { cache[index] = it }
            try {
                return block(shot)
            } finally {
                val left = (remaining[index] ?: 1) - 1
                remaining[index] = left
                if (left <= 0) cache.remove(index)?.bitmap?.takeIf { !it.isRecycled }?.recycle()
            }
        }

        fun close() {
            cache.values.forEach { it?.bitmap?.takeIf { b -> !b.isRecycled }?.recycle() }
            cache.clear()
        }
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    fun buildEditableCollage(
        slotsData: List<CollageSlotData?>,
        mode: CaptureMode,
        quality: PhotoQuality,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): ByteArray = renderFinal(slotsData, mode, quality, frameId, frameText, config)

    fun buildCollage(
        shots: List<ByteArray>,
        mode: CaptureMode,
        quality: PhotoQuality,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): ByteArray = renderFinal(shots.map { CollageSlotData(it, mirror) }, mode, quality, frameId, frameText, config)

    fun buildEditableCollagePreview(
        slotsData: List<CollageSlotData?>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult {
        val (previewW, previewH) = previewSize(mode, maxW, maxH)
        val bmp = Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val slotRects = if (mode.isSingleFrame) {
                canvas.drawColor(EMPTY_PAPER)
                val rect = Rect(0, 0, previewW, previewH)
                val shot = slotsData.firstOrNull()?.let { prepareShot(it, previewW, previewH, config, analyze = true, collage = false) }
                if (shot != null) {
                    try {
                        drawPhoto(canvas, shot, SlotRect(0, 0, previewW, previewH), 0f, sharpen = false)
                    } finally {
                        shot.bitmap.recycle()
                    }
                    applyOverlayOnRect(canvas, rect, frameId, frameText)
                } else {
                    drawEmptySlot(canvas, SlotRect(0, 0, previewW, previewH), isNext = false)
                }
                listOf(SlotRect(0, 0, previewW, previewH, 0))
            } else {
                renderInto(
                    canvas, previewW, previewH, mode, frameId, frameText, config,
                    RenderOpts(final = false, nextShotIndex = -1),
                    dataSource(slotsData, config, analyze = true),
                    frameSeedFor(slotsData, config)
                )
            }
            return CollagePreviewResult(bitmap = bmp, canvasWidth = previewW, canvasHeight = previewH, slotRects = slotRects)
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    fun buildCollagePreview(
        shots: List<ByteArray>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): Bitmap {
        val (previewW, previewH) = previewSize(mode, maxW, maxH)
        val bmp = Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888)
        try {
            val data = shots.map { CollageSlotData(it, mirror) }
            renderInto(
                Canvas(bmp), previewW, previewH, mode, frameId, frameText, config,
                RenderOpts(final = false, nextShotIndex = shots.size),
                dataSource(data, config, analyze = false),
                frameSeedFor(data, config)
            )
            return bmp
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    /**
     * Immersive capture base: the template with [shots] in their slots and every slot still
     * missing a photo punched fully transparent (same clip, corners and rotation as a photo), with
     * decoration, frames and vignettes drawn over the holes exactly as on the print. The UI draws
     * the live view underneath, so the viewfinder shows the result in place.
     */
    fun buildCollageBase(
        shots: List<ByteArray>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult {
        val (previewW, previewH) = previewSize(mode, maxW, maxH)
        val bmp = Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888)
        try {
            val data = shots.map { CollageSlotData(it, mirror) }
            val filled = dataSource(data, config, analyze = true)
            val source = ShotSource { index, w, h ->
                if (index < data.size) filled.prepare(index, w, h) else PreparedShot(holeBitmap(), emptyList(), hole = true)
            }
            val slots = renderInto(
                Canvas(bmp), previewW, previewH, mode, frameId, frameText, config,
                RenderOpts(final = false, nextShotIndex = -1),
                source,
                frameSeedFor(data, config)
            )
            return CollagePreviewResult(bmp, previewW, previewH, slots)
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    /** [mode] in [look] with [photo] in every slot, or with the sample photos. */
    fun buildTemplatePreview(
        mode: CaptureMode, look: CollageLook, footerText: String, maxW: Int, maxH: Int, photo: Bitmap? = null
    ): Bitmap {
        val (w, h) = previewSize(mode, maxW, maxH, minDim = 64)
        fun picture(index: Int, sw: Int, sh: Int) = photo?.let { centerCrop(it, sw, sh) } ?: samples.photo(index, sw, sh)
        if (mode.isSingleFrame) return picture(0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        renderInto(
            Canvas(bmp), w, h, mode, "none", footerText,
            CollageConfig(footerText = footerText, showFooter = footerText.isNotBlank(), look = look),
            RenderOpts(final = false, nextShotIndex = -1),
            { index, sw, sh -> PreparedShot(picture(index, sw, sh), emptyList()) },
            frameSeed = 0L
        )
        return bmp
    }

    // ------------------------------------------------------------------
    // Render core
    // ------------------------------------------------------------------

    private fun renderFinal(
        slotsData: List<CollageSlotData?>,
        mode: CaptureMode,
        quality: PhotoQuality,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): ByteArray {
        val (outW, outH) = CollageLayout.computeCanvasSize(mode, printQuality(quality))
        val collage = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        try {
            renderInto(
                Canvas(collage), outW, outH, mode, frameId, frameText, config,
                RenderOpts(final = true, nextShotIndex = -1),
                dataSource(slotsData, config, analyze = true),
                frameSeedFor(slotsData, config)
            )
            // Print master: no size cap, no downscale; JFIF density = 300 DPI (see BitmapCodec).
            return BitmapCodec.compressBitmapOptimized(
                bitmap = collage,
                format = config.outputFormat,
                baseQuality = max(quality.jpegQuality, PRINT_JPEG_QUALITY),
                maxFileSizeBytes = 0
            )
        } finally {
            collage.recycle()
        }
    }

    private fun dataSource(slotsData: List<CollageSlotData?>, config: CollageConfig, analyze: Boolean) =
        ShotSource { index, w, h -> slotsData.getOrNull(index)?.let { prepareShot(it, w, h, config, analyze, collage = true) } }

    /** Same seed for live previews, the final render and the recipe (see [FrameAssignment]). */
    private fun frameSeedFor(slotsData: List<CollageSlotData?>, config: CollageConfig): Long {
        config.frameSeed?.let { return it }
        val first = slotsData.firstOrNull { it != null } ?: return 0L
        return if (first.bytes.isNotEmpty()) FrameAssignment.seedFor(first.bytes) else first.sourceKey?.hashCode()?.toLong() ?: 0L
    }

    /** Draws a complete collage into [canvas]; returns the photo slots (canvas coordinates, paint order). */
    private fun renderInto(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        mode: CaptureMode,
        frameId: String,
        frameText: String,
        config: CollageConfig,
        opts: RenderOpts,
        source: ShotSource,
        frameSeed: Long
    ): List<SlotRect> {
        val arrangement = CollageTemplates.of(mode, config.look.mosaicColumns)
        val spec = CollageStyles.of(arrangement, config.look)
        val title = if (config.showFooter) config.footerText.trim() else ""
        val slots = CollageLayout.slots(mode, config.look.style, outW, outH, title.isNotEmpty(), config.look.mosaicColumns)
        val scene = CollageScene(
            canvas, outW, outH, arrangement, spec, slots,
            CollageLayout.frame(arrangement, config.look.style, outW, outH, title.isNotEmpty()),
            config.look.style
        )
        // one frame decision for every surface (see CollageTemplates.framesApply / live viewfinder)
        val shotFrames = if (CollageTemplates.framesApply(mode, config.framesOnCollages)) {
            FrameAssignment.resolve(mode.photoCount, frameId, config.framePool, frameSeed, config.shotFrames)
        } else {
            List(mode.photoCount) { "none" }
        }
        val lettering = letterer.layout(scene, title, config.date ?: EventDate.today(), Locale.getDefault())
        val shots = ShotPool(source, slots)
        try {
            motifs.drawPaper(scene, lettering?.bounds)
            motifs.drawBehind(scene)
            for (s in slots) {
                drawSlot(scene, s, opts, shots, shotFrames.getOrElse(s.shotIndex) { "none" }, frameText)
                motifs.drawOnPhoto(scene, s)
            }
            motifs.drawFront(scene)
            lettering?.let { letterer.draw(canvas, it) }
            return slots
        } finally {
            shots.close()
        }
    }

    /** One photo with its edge and frame, or the outline of an empty slot. */
    private fun drawSlot(scene: CollageScene, s: SlotRect, opts: RenderOpts, shots: ShotPool, frameId: String, frameText: String) {
        val canvas = scene.canvas
        val edge = scene.edgeOf(s)
        val radius = if (s.shape == PhotoShape.RECT) scene.frame.len(edge.radius) else 0f
        canvas.save()
        if (s.rotationDeg != 0f) canvas.rotate(s.rotationDeg, (s.left + s.right) / 2f, (s.top + s.bottom) / 2f)
        shots.use(s.shotIndex, s.width, s.height) { shot ->
            motifs.drawEdge(scene, s, edge)
            if (shot == null) {
                drawEmptySlot(canvas, s, isNext = s.shotIndex == opts.nextShotIndex)
            } else {
                drawPhoto(canvas, shot, s, radius, opts.final)
                drawFrameOver(canvas, s, radius, frameId, frameText)
            }
            motifs.drawTape(scene, s, edge)
        }
        canvas.restore()
    }

    private fun previewSize(mode: CaptureMode, maxW: Int, maxH: Int, minDim: Int = 160): Pair<Int, Int> {
        val (fullW, fullH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.LOW)
        val scale = min(maxW.toFloat() / fullW, maxH.toFloat() / fullH)
        return (fullW * scale).toInt().coerceAtLeast(minDim) to (fullH * scale).toInt().coerceAtLeast(minDim)
    }

    private fun printQuality(q: PhotoQuality): PhotoQuality = if (q == PhotoQuality.LOW) PhotoQuality.MEDIUM else q

    /**
     * Decodes just large enough that the cover-crop for a [slotW]x[slotH] slot never needs
     * upscaling (EXIF rotation + mirror in the decode pass). Faces are detected on a ≤1024 px
     * downscale and cached per source; the look is applied to the whole photo with
     * resolution-relative parameters, so preview and print get the same grade. Collage slots
     * skip the look's own vignette.
     */
    private fun prepareShot(
        data: CollageSlotData,
        slotW: Int,
        slotH: Int,
        config: CollageConfig,
        analyze: Boolean,
        collage: Boolean
    ): PreparedShot? {
        val decoded = data.decoded?.takeIf { !it.isRecycled }
        var bmp = if (decoded != null) {
            BitmapCodec.copyTransformed(decoded, data.mirrored)
        } else {
            if (data.bytes.isEmpty()) return null
            BitmapCodec.decodeForCover(data.bytes, slotW, slotH, data.mirrored) ?: return null
        }
        try {
            val faces = if (analyze && config.smartCropEnabled) {
                val id = data.sourceKey ?: ImageMath.fingerprint(data.bytes).toString()
                SmartCropProcessor.detectFaces(bmp, "$id|m=${data.mirrored}")
            } else {
                emptyList()
            }
            if (config.photoLook != PhotoLook.NONE) {
                val graded = GpuEffectsRenderer.applyPhotoLook(bmp, config.photoLook, vignette = !collage)
                if (graded !== bmp) {
                    bmp.recycle()
                    bmp = graded
                }
            }
            return PreparedShot(bmp, faces)
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    /** Face-aware crop → exact-pixel resample → (print) sharpen → AA-masked draw. */
    private fun drawPhoto(canvas: Canvas, shot: PreparedShot, slot: SlotRect, radius: Float, sharpen: Boolean) {
        val dst = RectF(slot.left.toFloat(), slot.top.toFloat(), slot.right.toFloat(), slot.bottom.toFloat())
        val outline = if (slot.shape == PhotoShape.RECT) null else ShapeOutline.path(slot.outline())
        if (shot.hole) {
            // Clears down to transparent; the current canvas transform applies.
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            if (outline != null) canvas.drawPath(outline, p) else canvas.drawRoundRect(dst, radius, radius, p)
            return
        }
        val tw = slot.width.coerceAtLeast(1)
        val th = slot.height.coerceAtLeast(1)
        val src = SmartCropProcessor.computeFaceAwareSrcRect(shot.bitmap.width, shot.bitmap.height, tw, th, shot.faces)
        val px = PrintRender.resampleExact(shot.bitmap, src, tw, th)
        try {
            if (sharpen) PrintRender.sharpen(px)
            PrintRender.drawBitmapMasked(canvas, px, dst, radius, outline)
        } finally {
            px.recycle()
        }
    }

    private fun holeBitmap(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)

    /** A copy: the caller recycles it. */
    private fun centerCrop(photo: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val scale = max(out.width / photo.width.toFloat(), out.height / photo.height.toFloat())
        val dw = photo.width * scale
        val dh = photo.height * scale
        val left = (out.width - dw) / 2f
        val top = (out.height - dh) / 2f
        Canvas(out).drawBitmap(photo, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun drawEmptySlot(canvas: Canvas, slot: SlotRect, isNext: Boolean) {
        val outline = ShapeOutline.path(slot.outline())
        canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isNext) Color.rgb(238, 222, 190) else Color.rgb(206, 200, 190)
        })
        canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = if (isNext) Color.rgb(212, 176, 112) else Color.rgb(176, 168, 156)
            strokeWidth = min(slot.width, slot.height) * if (isNext) 0.02f else 0.008f
        })
    }

    /** User frame over one photo, clipped to the photo's rounded corners. */
    private fun drawFrameOver(canvas: Canvas, slot: SlotRect, radius: Float, frameId: String, frameText: String) {
        if (frameId == "none") return
        val rect = Rect(slot.left, slot.top, slot.right, slot.bottom)
        canvas.save()
        if (radius > 0f) canvas.clipPath(Path().apply { addRoundRect(RectF(rect), radius, radius, Path.Direction.CW) })
        applyOverlayOnRect(canvas, rect, frameId, frameText)
        canvas.restore()
    }

    companion object {
        /** Minimum JPEG quality for collage print masters. */
        const val PRINT_JPEG_QUALITY = 95
        private val EMPTY_PAPER = Color.rgb(20, 23, 29)
    }
}
