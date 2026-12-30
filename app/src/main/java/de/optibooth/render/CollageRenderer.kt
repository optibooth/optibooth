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
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.render.frame.FramePlan
import de.optibooth.render.frame.FrameStore
import de.optibooth.render.frame.TemplateFrames
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.EventDate
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isSingleFrame
import java.time.LocalDate
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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
    private val frames: FramePainter
) {
    private val letterer = CollageLettering(fonts)
    private val motifs = MotifPainter(fonts)


    /** [hole]: no photo yet: the slot is punched transparent (immersive live-view base). */
    private class PreparedShot(val bitmap: Bitmap, val faces: List<Rect>, val hole: Boolean = false)

    private class RenderOpts(
        val final: Boolean,
        val nextShotIndex: Int,
        /** The slots are wanted for the live image: where the photo is seen, without the paper of its frame. */
        val openings: Boolean = false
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

    /** A single photo keeps its format, or takes the one of its frame. */
    private fun singlePicture(data: CollageSlotData?, mode: CaptureMode, maxW: Int, maxH: Int, frameId: String, frameText: String): FramedSlot {
        val (w, h) = data?.decoded?.takeIf { !it.isRecycled }?.let { it.width to it.height }
            ?: data?.bytes?.let(BitmapCodec::orientedSize)
            ?: previewSize(mode, maxW, maxH)
        val plan = if (frameId == "none") FramePlan.over(w / h.toFloat()) else frames.plan(frameId, w / h.toFloat(), frameText)
        val (l, t, r, b) = FramePlan.fit(maxW.toFloat(), maxH.toFloat(), plan.aspect)
        val picture = SlotRect(0, 0, (r - l).toInt().coerceAtLeast(1), (b - t).toInt().coerceAtLeast(1))
        val photo = plan.photoRect(0f, 0f, picture.right.toFloat(), picture.bottom.toFloat())
        return FramedSlot(picture, SlotRect(photo[0].roundToInt(), photo[1].roundToInt(), photo[2].roundToInt(), photo[3].roundToInt()), frameId)
    }

    fun buildEditableCollagePreview(
        slotsData: List<CollageSlotData?>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult {
        val single = if (mode.isSingleFrame) singlePicture(slotsData.firstOrNull(), mode, maxW, maxH, frameId, frameText) else null
        val (previewW, previewH) = single?.let { it.slot.width to it.slot.height } ?: previewSize(mode, maxW, maxH)
        val bmp = Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val slotRects = if (single != null) {
                canvas.drawColor(EMPTY_PAPER)
                val rect = Rect(0, 0, previewW, previewH)
                val shot = slotsData.firstOrNull()?.let { prepareShot(it, single.photo.width, single.photo.height, config, analyze = true, collage = false) }
                if (shot != null) {
                    try {
                        drawPhoto(canvas, shot, single.photo, 0f, sharpen = false)
                    } finally {
                        shot.bitmap.recycle()
                    }
                    frames.draw(canvas, rect, frameId, frameText, config.date ?: EventDate.today())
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
                RenderOpts(final = false, nextShotIndex = -1, openings = true),
                source,
                frameSeedFor(data, config)
            )
            return CollagePreviewResult(bmp, previewW, previewH, slots)
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    /** [mode] in [look] with [photo] in every slot, or with the sample photos, in the frames the next photo gets. */
    fun buildTemplatePreview(
        mode: CaptureMode, look: CollageLook, footerText: String, maxW: Int, maxH: Int, photo: Bitmap? = null,
        shown: TemplateFrames = TemplateFrames.NONE
    ): Bitmap {
        val (w, h) = previewSize(mode, maxW, maxH, minDim = 64)
        fun picture(index: Int, sw: Int, sh: Int) = photo?.let { centerCrop(it, sw, sh) } ?: samples.photo(index, sw, sh)
        if (mode.isSingleFrame) {
            val frameId = FrameAssignment.drawn(shown.frameId, 0, shown.pool, shown.seed)
            if (frameId == "none") return picture(0, w, h)
            return framedSample(frameId, shown.text, w, h) { sw, sh -> picture(0, sw, sh) }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        renderInto(
            Canvas(bmp), w, h, mode, shown.frameId, shown.text,
            CollageConfig(
                footerText = footerText, showFooter = footerText.isNotBlank(), look = look, framesOnCollages = shown.onCollages,
                framePool = if (shown.frameId == FrameStore.RANDOM_FRAME_ID) shown.pool else emptySet()
            ),
            RenderOpts(final = false, nextShotIndex = -1),
            { index, sw, sh -> PreparedShot(picture(index, sw, sh), emptyList()) },
            frameSeed = shown.seed
        )
        return bmp
    }

    /** A single photo of [w] x [h] in its frame, no larger than that. */
    private fun framedSample(frameId: String, frameText: String, w: Int, h: Int, photo: (w: Int, h: Int) -> Bitmap): Bitmap {
        val plan = frames.plan(frameId, w / h.toFloat(), frameText)
        val (l, t, r, b) = FramePlan.fit(w.toFloat(), h.toFloat(), plan.aspect)
        val out = Bitmap.createBitmap((r - l).roundToInt().coerceAtLeast(1), (b - t).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val (left, top, right, bottom) = plan.photoRect(0f, 0f, out.width.toFloat(), out.height.toFloat())
        val seen = Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
        val canvas = Canvas(out)
        val picture = photo(seen.width().coerceAtLeast(1), seen.height().coerceAtLeast(1))
        canvas.drawBitmap(picture, null, seen, Paint(Paint.FILTER_BITMAP_FLAG))
        picture.recycle()
        frames.draw(canvas, Rect(0, 0, out.width, out.height), frameId, frameText, EventDate.today())
        return out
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
            val date = config.date ?: EventDate.today()
            val prints = slots.map { framed(it, shotFrames.getOrElse(it.shotIndex) { "none" }, frameText) }
            for (p in prints) {
                // The collage prints the title itself: once is enough.
                val text = if (title.isNotEmpty() && p.frameId.startsWith(FrameDesigns.PREFIX)) "" else frameText
                drawSlot(scene, p, opts, shots, text, date)
                motifs.drawOnPhoto(scene, p.slot)
            }
            motifs.drawFront(scene)
            lettering?.let { letterer.draw(canvas, it) }
            return prints.map { if (opts.openings) it.opening() else it.slot }
        } finally {
            shots.close()
        }
    }

    /** [slot]: the photo with its frame; [photo]: the part of it that shows the photo, before the rotation. */
    private class FramedSlot(val slot: SlotRect, val photo: SlotRect, val frameId: String) {
        /** [photo] where it is on the collage, with the paper of the frame as its card. */
        fun opening(): SlotRect {
            if (photo == slot) return slot
            val a = Math.toRadians(slot.rotationDeg.toDouble())
            val dx = (photo.left + photo.right - slot.left - slot.right) / 2.0
            val dy = (photo.top + photo.bottom - slot.top - slot.bottom) / 2.0
            val moveX = (dx * cos(a) - dy * sin(a) - dx).roundToInt()
            val moveY = (dx * sin(a) + dy * cos(a) - dy).roundToInt()
            return photo.copy(
                left = photo.left + moveX, right = photo.right + moveX, top = photo.top + moveY, bottom = photo.bottom + moveY,
                cardSide = slot.cardSide + max(photo.left - slot.left, slot.right - photo.right),
                cardBottom = slot.cardBottom + slot.bottom - photo.bottom
            )
        }
    }

    /** A frame with a format of its own lies as a print in the middle of the slot. */
    private fun framed(s: SlotRect, frameId: String, frameText: String): FramedSlot {
        val aspect = s.width / s.height.coerceAtLeast(1).toFloat()
        val plan = if (frameId == "none") FramePlan.over(aspect) else frames.plan(frameId, aspect, frameText)
        if (plan == FramePlan.over(aspect)) return FramedSlot(s, s, frameId)
        fun SlotRect.at(r: FloatArray) = copy(left = r[0].roundToInt(), top = r[1].roundToInt(), right = r[2].roundToInt(), bottom = r[3].roundToInt())
        val (l, t, r, b) = FramePlan.fit(s.width.toFloat(), s.height.toFloat(), plan.aspect)
        val print = s.at(floatArrayOf(s.left + l, s.top + t, s.left + r, s.top + b))
        val photo = print.at(plan.photoRect(print.left.toFloat(), print.top.toFloat(), print.right.toFloat(), print.bottom.toFloat()))
        return FramedSlot(print, photo, frameId)
    }

    /** One photo with its edge and frame, or the outline of an empty slot. */
    private fun drawSlot(scene: CollageScene, print: FramedSlot, opts: RenderOpts, shots: ShotPool, frameText: String, date: LocalDate) {
        val canvas = scene.canvas
        val s = print.slot
        val edge = scene.edgeOf(s)
        val radius = if (s.shape == PhotoShape.RECT) scene.frame.len(edge.radius) else 0f
        canvas.save()
        if (s.rotationDeg != 0f) canvas.rotate(s.rotationDeg, (s.left + s.right) / 2f, (s.top + s.bottom) / 2f)
        shots.use(s.shotIndex, s.width, s.height) { shot ->
            motifs.drawEdge(scene, s, edge)
            if (shot == null) {
                drawEmptySlot(canvas, s, isNext = s.shotIndex == opts.nextShotIndex)
            } else {
                drawPhoto(canvas, shot, print.photo, if (print.photo == s) radius else 0f, opts.final)
                drawFrameOver(canvas, s, radius, print.frameId, frameText, date)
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
    private fun drawFrameOver(canvas: Canvas, slot: SlotRect, radius: Float, frameId: String, frameText: String, date: LocalDate) {
        if (frameId == "none") return
        val rect = Rect(slot.left, slot.top, slot.right, slot.bottom)
        canvas.save()
        if (radius > 0f) canvas.clipPath(Path().apply { addRoundRect(RectF(rect), radius, radius, Path.Direction.CW) })
        frames.draw(canvas, rect, frameId, frameText, date)
        canvas.restore()
    }

    companion object {
        /** Minimum JPEG quality for collage print masters. */
        const val PRINT_JPEG_QUALITY = 95
        private val EMPTY_PAPER = Color.rgb(20, 23, 29)
    }
}
