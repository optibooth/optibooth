package de.optibooth.render

import de.optibooth.R
import de.optibooth.settings.isSingleFrame

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.caverock.androidsvg.SVG
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.mosaicColumns
import java.time.Year
import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import de.optibooth.render.frame.FrameStore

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
 * Renders collage templates, live/editor previews and template mini thumbnails.
 *
 * Every [CaptureMode] is a self-contained template ([CollageTemplates.look]); there is no theme.
 * Print pipeline (final renders):
 * - canvas at least [PhotoQuality.MEDIUM], every photo resampled once to its slot pixels + unsharp mask
 * - all decoration vector (svgrepo stickers, procedural paths, OFL fonts)
 * - grain/texture only on background and frame layers
 * - JPEG q≥95, no file-size cap, no downscale, 300 DPI JFIF
 */
internal class CollageRenderer(
    private val frameStore: FrameStore,
    private val applyOverlayOnRect: (Canvas, Rect, String, String) -> Unit,
    /** Resolves a string resource (texts printed on recap templates). */
    private val string: (Int) -> String
) {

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
     * its LAST planned use (mosaics / STRIP_DOUBLE draw one source several times), so at most the
     * shots still needed are alive instead of every shot until the end of the render.
     */
    private class ShotPool(private val source: ShotSource, plannedSlots: List<OverlayRenderer.SlotRect>) {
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
                drawBackground(canvas, previewW, previewH, CollageTemplates.look(mode))
                val rect = Rect(0, 0, previewW, previewH)
                val shot = slotsData.firstOrNull()?.let { prepareShot(it, previewW, previewH, config, analyze = true, collage = false) }
                if (shot != null) {
                    try {
                        drawPhoto(canvas, shot, RectF(rect), 0f, sharpen = false)
                    } finally {
                        shot.bitmap.recycle()
                    }
                    applyOverlayOnRect(canvas, rect, frameId, frameText)
                } else {
                    drawEmptySlotPlaceholder(canvas, rect, roundedCorners = false, isNext = false)
                }
                listOf(OverlayRenderer.SlotRect(0, 0, previewW, previewH, 0))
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
     * Slot rects are the visual ones (see [CollageLayout.visualSlots]).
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
            return CollagePreviewResult(bmp, previewW, previewH, CollageLayout.visualSlots(mode, slots, previewW, previewH))
        } catch (t: Throwable) {
            bmp.recycle()
            throw t
        }
    }

    /** Mini thumbnail of [mode] rendered by the real template renderer with placeholder photos. */
    fun buildTemplatePreview(mode: CaptureMode, footerText: String, maxW: Int, maxH: Int, mosaicGrid: Int): Bitmap {
        val (w, h) = previewSize(mode, maxW, maxH, minDim = 64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val source = ShotSource { index, sw, sh -> PreparedShot(placeholderPhoto(index, sw, sh), emptyList()) }
        if (mode.isSingleFrame) {
            val photo = placeholderPhoto(0, w, h)
            canvas.drawBitmap(photo, 0f, 0f, null)
            photo.recycle()
            return bmp
        }
        renderInto(
            canvas, w, h, mode, "none", footerText,
            CollageConfig(footerText = footerText, showFooter = footerText.isNotBlank(), smartCropEnabled = false, mosaicGrid = mosaicGrid),
            RenderOpts(final = false, nextShotIndex = -1),
            source,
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

    /** Draws a complete template into [canvas]; returns the photo slot rects (canvas coordinates). */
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
    ): List<OverlayRenderer.SlotRect> {
        val look = CollageTemplates.look(mode)
        drawBackground(canvas, outW, outH, look)

        val title = if (config.showFooter) config.footerText.trim() else ""
        // one frame decision for every surface (see CollageTemplates.framesApply / live viewfinder)
        val photos = mode.photoCount(config.mosaicGrid)
        val framesOn = CollageTemplates.framesApply(mode, config.framesOnCollages)
        val shotFrames = if (framesOn) {
            FrameAssignment.resolve(photos, frameId, config.framePool, frameSeed, config.shotFrames)
        } else {
            List(photos) { "none" }
        }
        val frameFor = { index: Int -> shotFrames.getOrElse(index) { "none" } }
        // identical rule for preview and print (decoration yields to user frames)
        val fade = FrameAssignment.decorationFade(shotFrames)
        val footerH = CollageLayout.footerHeight(mode, outH, title.isNotEmpty(), opts.final)
        val hasFooter = footerH > 0
        val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH - footerH)
        val shape = ShapeGeometry.shapeFor(mode)
        val planned = when {
            mode == CaptureMode.FILMSTRIP_3 -> computeFilmstripSlots(outW, outH)
            shape != null -> ShapeGeometry.tiles(shape, outW, outH, mosaicColumns(config.mosaicGrid), photos)
            CollageTemplates.isComposed(mode) -> CollageLayout.computeCollageSlots(mode, outW, outH)
            else -> CollageLayout.computeCollageSlots(mode, outW, outH - footerH, reserves)
        }
        val shots = ShotPool(source, planned)
        try {
            if (mode == CaptureMode.FILMSTRIP_3) {
                drawFilmstrip3(canvas, outW, outH, look, title, opts, shots, frameFor, frameText)
                if (look.festive) drawFilmstripDeco(canvas, outW, outH, look, fade)
                return planned
            }
            if (shape != null) {
                return drawShapeMosaic(canvas, outW, outH, mosaicColumns(config.mosaicGrid), photos, shape, look, title, opts, shots)
            }
            when (mode) {
                CaptureMode.GRID_4_GOLD -> return drawGridGold(canvas, outW, outH, look, title, opts, shots, frameFor, frameText)
                CaptureMode.HERO_POLAROIDS_4 -> return drawHeroPolaroids(canvas, outW, outH, look, title, opts, shots, frameFor, frameText)
                CaptureMode.POLAROID_FAN_3 -> return drawPolaroidFan(canvas, outW, outH, look, title, opts, shots, frameFor, frameText)
                else -> Unit
            }

            val slots = planned
            for (s in slots) {
                val rect = Rect(s.left, s.top, s.right, s.bottom)
                shots.use(s.shotIndex, s.width, s.height) { prepared ->
                    if (prepared == null) {
                        drawEmptySlotPlaceholder(canvas, rect, look.roundedCorners, isNext = s.shotIndex == opts.nextShotIndex)
                    } else {
                        drawCollageSlot(
                            canvas, prepared, rect, look, frameFor(s.shotIndex), frameText,
                            s.rotationDeg, s.polaroidStyle, sharpen = opts.final, cardSticker = look.festive
                        )
                    }
                }
            }
            if (look.deco != Deco.NONE && !CollageTemplates.isRecap(mode)) {
                drawDecoBands(canvas, outW, outH, mode, look, slots, fade, footerH)
            }
            if (CollageTemplates.isRecap(mode)) {
                drawRecapHeadline(canvas, outW, outH, mode, look, reserves.top.toFloat(), config.captureYear ?: Year.now().value)
            }
            if (hasFooter) {
                drawTitleBlock(
                    canvas, title, RectF(outW * 0.06f, (outH - footerH).toFloat(), outW * 0.94f, outH.toFloat()),
                    look, sizeFactor = if (look.titleFont == TitleFont.SCRIPT) 0.62f else 0.48f, ornaments = true
                )
            }
            return slots
        } finally {
            shots.close()
        }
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
     * skip the look's own vignette (templates draw their own inner vignette).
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
    private fun drawPhoto(canvas: Canvas, shot: PreparedShot, dst: RectF, radius: Float, sharpen: Boolean) {
        if (shot.hole) {
            punchHole(canvas, dst, radius)
            return
        }
        val tw = dst.width().roundToInt().coerceAtLeast(1)
        val th = dst.height().roundToInt().coerceAtLeast(1)
        val src = SmartCropProcessor.computeFaceAwareSrcRect(shot.bitmap.width, shot.bitmap.height, tw, th, shot.faces)
        val px = PrintRender.resampleExact(shot.bitmap, src, tw, th)
        try {
            if (sharpen) PrintRender.sharpen(px)
            PrintRender.drawBitmapMasked(canvas, px, dst, radius)
        } finally {
            px.recycle()
        }
    }

    /** Clears [dst] (anti-aliased, current canvas transform and clip apply) down to transparent. */
    private fun punchHole(canvas: Canvas, dst: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        if (radius > 0f) canvas.drawRoundRect(dst, radius, radius, p) else canvas.drawRect(dst, p)
    }

    private fun holeBitmap(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)

    /** Neutral stand-in "photo" (gradient + two silhouettes) for template thumbnails. */
    private fun placeholderPhoto(index: Int, w: Int, h: Int): Bitmap {
        val palettes = arrayOf(
            intArrayOf(Color.rgb(196, 148, 112), Color.rgb(112, 72, 58)),
            intArrayOf(Color.rgb(128, 158, 182), Color.rgb(58, 78, 104)),
            intArrayOf(Color.rgb(206, 176, 128), Color.rgb(132, 96, 60)),
            intArrayOf(Color.rgb(150, 170, 140), Color.rgb(66, 86, 70)),
            intArrayOf(Color.rgb(188, 140, 150), Color.rgb(102, 60, 74)),
            intArrayOf(Color.rgb(170, 160, 196), Color.rgb(76, 70, 108))
        )
        val pal = palettes[index % palettes.size]
        val bw = w.coerceAtLeast(1)
        val bh = h.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, bh.toFloat(), pal[0], pal[1], Shader.TileMode.CLAMP)
        })
        val figure = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 255, 244, 232) }
        val u = min(bw, bh).toFloat()
        for ((dx, scale) in listOf(-0.2f to 1f, 0.2f to 0.9f)) {
            val cx = bw / 2f + dx * bw * 0.9f
            val headR = u * 0.13f * scale
            val headY = bh * 0.48f
            c.drawCircle(cx, headY, headR, figure)
            c.drawRoundRect(RectF(cx - headR * 1.9f, headY + headR * 1.25f, cx + headR * 1.9f, bh + headR), headR * 1.4f, headR * 1.4f, figure)
        }
        return bmp
    }

    // ------------------------------------------------------------------
    // Generic slot drawing
    // ------------------------------------------------------------------

    private fun drawCollageSlot(
        canvas: Canvas,
        shot: PreparedShot,
        slot: Rect,
        look: TemplateLook,
        frameId: String,
        frameText: String,
        rotationDeg: Float,
        polaroidStyle: Boolean,
        sharpen: Boolean,
        cardSticker: Boolean
    ) {
        canvas.save()
        if (rotationDeg != 0f) canvas.rotate(rotationDeg, slot.exactCenterX(), slot.exactCenterY())

        var cardRect: RectF? = null
        if (polaroidStyle) {
            val c = CollageLayout.polaroidCard(slot.left, slot.top, slot.right, slot.bottom)
            val card = RectF(c[0], c[1], c[2], c[3])
            cardRect = card
            val cardRadius = card.width() * 0.006f
            PrintRender.softShadowRect(canvas, card, cardRadius, max(4f, slot.width() * 0.035f), max(2f, slot.height() * 0.018f), 150)
            canvas.drawRoundRect(card, cardRadius, cardRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(250, 248, 242) })
            PrintRender.texture(canvas, card, cardRadius, PrintRender.grainTile(), textureScaleFor(card.width()), PrintRender.Blend.OVERLAY, 30)
        }

        val radius = if (look.roundedCorners && !polaroidStyle) min(slot.width(), slot.height()) * 0.028f else 0f
        val rectF = RectF(slot)
        if (!polaroidStyle) {
            val shortSide = min(slot.width(), slot.height())
            PrintRender.softShadowRect(canvas, rectF, radius, max(3f, shortSide * 0.020f), 0f, 70)
            PrintRender.softShadowRect(canvas, rectF, radius, max(5f, shortSide * 0.045f), max(2f, shortSide * 0.018f), 115)
        }
        drawPhoto(canvas, shot, rectF, radius, sharpen)
        drawInnerVignette(canvas, rectF, radius, if (polaroidStyle) 36 else 46)
        if (frameId != "none") {
            canvas.save()
            if (radius > 0f) canvas.clipPath(Path().apply { addRoundRect(rectF, radius, radius, Path.Direction.CW) })
            applyOverlayOnRect(canvas, slot, frameId, frameText)
            canvas.restore()
        }
        if (!polaroidStyle) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, min(slot.width(), slot.height()) * 0.006f)
                when {
                    look.festive && !look.light -> shader = foilShader(rectF, look.foil)
                    look.light -> color = Color.argb(45, 0, 0, 0)
                    else -> color = Color.argb(85, 255, 255, 255)
                }
            }
            canvas.drawRoundRect(rectF, radius, radius, borderPaint)
        }
        val card = cardRect
        if (card != null && cardSticker) {
            sticker(STICKER_HOLLY, HOLLY_PALETTE)?.let {
                val s = card.width() * 0.30f
                PrintRender.drawSticker(canvas, it, square(card.right - s * 0.18f, card.bottom - s * 0.22f, s), -14f, stickerShadow(card.width() * 1.5f))
            }
        }
        canvas.restore()
    }

    private fun drawEmptySlotPlaceholder(canvas: Canvas, slot: Rect, roundedCorners: Boolean, isNext: Boolean) {
        val radius = if (roundedCorners) min(slot.width(), slot.height()) * 0.032f else 0f
        val rectF = RectF(slot)
        canvas.drawRoundRect(rectF, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isNext) Color.argb(55, 232, 207, 160) else Color.argb(28, 255, 255, 255)
        })
        canvas.drawRoundRect(rectF, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = if (isNext) Color.rgb(232, 207, 160) else Color.argb(80, 255, 255, 255)
            strokeWidth = if (isNext) 3f else 1.5f
        })
    }

    /** User frame over one photo, clipped to the photo's rounded corners. */
    private fun drawFrameOver(canvas: Canvas, rect: RectF, radius: Float, frameId: String, frameText: String) {
        if (frameId == "none") return
        canvas.save()
        if (radius > 0f) canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })
        applyOverlayOnRect(canvas, Rect(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt()), frameId, frameText)
        canvas.restore()
    }

    /** Subtle radial darkening inside a photo (AA rounded shape, no clip). */
    private fun drawInnerVignette(canvas: Canvas, rect: RectF, radius: Float, strength: Int) {
        val r = kotlin.math.hypot(rect.width().toDouble(), rect.height().toDouble()).toFloat() / 2f
        canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.centerX(), rect.centerY(), r,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(strength, 0, 0, 0)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
        })
    }

    // ------------------------------------------------------------------
    // Background (procedural, texture allowed here)
    // ------------------------------------------------------------------

    private fun textureScale(outW: Int, outH: Int): Float = (max(outW, outH) / 3840f).coerceIn(0.2f, 2f)

    private fun textureScaleFor(width: Float): Float = (width / 1200f).coerceIn(0.2f, 2f)

    private fun drawBackground(canvas: Canvas, outW: Int, outH: Int, look: TemplateLook) {
        val full = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        canvas.drawRect(full, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, outH.toFloat(), look.bgTop, look.bgBottom, Shader.TileMode.CLAMP)
        })
        if (look.sheen) {
            canvas.drawRect(full, Paint().apply {
                shader = LinearGradient(
                    0f, 0f, outW.toFloat(), outH.toFloat(),
                    intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(70, 255, 252, 240), Color.argb(0, 255, 255, 255)),
                    floatArrayOf(0.2f, 0.45f, 0.75f), Shader.TileMode.CLAMP
                )
            })
        }
        PrintRender.texture(canvas, full, 0f, PrintRender.mottleTile(), max(outW, outH) / 64f * 0.9f, PrintRender.Blend.OVERLAY, look.mottleAlpha)
        PrintRender.texture(canvas, full, 0f, PrintRender.grainTile(), textureScale(outW, outH), PrintRender.Blend.OVERLAY, if (look.light) 30 else 24)
        PrintRender.vignette(canvas, outW, outH, if (look.light) 30 else 70)

        if (look.foilBorder) {
            val u = min(outW, outH) / 1000f
            val outer = RectF(14f * u, 14f * u, outW - 14f * u, outH - 14f * u)
            val inner = RectF(21f * u, 21f * u, outW - 21f * u, outH - 21f * u)
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.0f * u
                shader = foilShader(outer, look.foil)
            }
            canvas.drawRect(outer, border)
            canvas.drawRect(inner, Paint(border).apply { strokeWidth = 0.9f * u; alpha = 140 })
        }
    }

    // ------------------------------------------------------------------
    // Typography (OFL fonts, vector)
    // ------------------------------------------------------------------

    private fun font(path: String, fallback: Typeface): Typeface = frameStore.loadAssetTypeface(path) ?: fallback

    private fun titleTypeface(look: TemplateLook): Typeface = when (look.titleFont) {
        TitleFont.SCRIPT -> font(FONT_SCRIPT, Typeface.create(Typeface.SERIF, Typeface.ITALIC))
        TitleFont.BRUSH -> font(FONT_BRUSH, Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC))
        TitleFont.SERIF_ITALIC -> font(FONT_SERIF_ITALIC, Typeface.create(Typeface.SERIF, Typeface.ITALIC))
    }

    /**
     * Title/footer text centered in [band] (≤ 2 lines, shrinks to fit), styled by the template:
     * script/brush/serif, foil or solid fill, outline (brush), soft shadow on dark/photo backgrounds.
     */
    private fun drawTitleBlock(
        canvas: Canvas,
        text: String,
        band: RectF,
        look: TemplateLook,
        sizeFactor: Float,
        ornaments: Boolean = false,
        overPhoto: Boolean = false
    ) {
        if (text.isBlank() || band.height() < 4f) return
        val script = look.titleFont == TitleFont.SCRIPT
        val brush = look.titleFont == TitleFont.BRUSH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = (band.height() * sizeFactor).coerceAtLeast(6f)
            typeface = titleTypeface(look)
            textAlign = Paint.Align.CENTER
            letterSpacing = if (script || brush) 0f else 0.04f
            if (look.foilTitle) shader = foilShader(band, look.foil) else color = look.titleColor
        }
        val maxWidth = band.width()
        val lineFactor = if (script) 0.86f else 1.02f
        var lines = wrapText(text, paint, maxWidth, maxLines = 2)
        var fm = paint.fontMetrics
        var lineH = (-fm.ascent + fm.descent) * lineFactor
        val maxBlockH = band.height() * 0.94f
        if (lineH * lines.size > maxBlockH) {
            paint.textSize *= maxBlockH / (lineH * lines.size)
            lines = wrapText(text, paint, maxWidth, maxLines = 2)
            fm = paint.fontMetrics
            lineH = (-fm.ascent + fm.descent) * lineFactor
        }
        val blockTop = band.top + (band.height() - lineH * lines.size) / 2f - fm.ascent
        val shadow = when {
            overPhoto -> PrintRender.Shadow(paint.textSize * 0.08f, 0f, paint.textSize * 0.04f, Color.argb(200, 10, 6, 2))
            look.light && !brush -> null
            else -> PrintRender.Shadow(paint.textSize * 0.05f, 0f, paint.textSize * 0.03f, Color.argb(if (brush) 70 else 110, 20, 10, 0))
        }
        val outline = when {
            brush -> Color.rgb(252, 249, 243)
            overPhoto -> Color.argb(150, 40, 24, 6)
            else -> null
        }
        for ((i, line) in lines.withIndex()) {
            PrintRender.drawTextStyled(
                canvas, line, band.centerX(), blockTop + i * lineH, paint,
                outlineColor = outline, outlineWidth = paint.textSize * if (brush) 0.10f else 0.035f, shadow = shadow
            )
        }

        if (ornaments && script && look.foilTitle && lines.isNotEmpty()) {
            val firstLineW = paint.measureText(lines.first())
            val lineY = blockTop - paint.textSize * 0.22f
            val gap = paint.textSize * 0.5f
            val lineMaxLen = (band.width() * 0.13f).coerceAtMost((band.width() * 0.96f - firstLineW) / 2f - gap)
            if (lineMaxLen > 14f) {
                val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (band.height() * 0.02f).coerceAtLeast(1f)
                    strokeCap = Paint.Cap.ROUND
                    shader = foilShader(band, look.foil)
                    alpha = 200
                }
                val leftEnd = band.centerX() - firstLineW / 2f - gap
                val rightStart = band.centerX() + firstLineW / 2f + gap
                canvas.drawLine(leftEnd - lineMaxLen, lineY, leftEnd, lineY, rule)
                canvas.drawLine(rightStart, lineY, rightStart + lineMaxLen, lineY, rule)
                val star = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = foilShader(band, look.foil) }
                val sr = (band.height() * 0.09f).coerceAtLeast(3f)
                canvas.drawPath(PrintRender.sparklePath(leftEnd - lineMaxLen - sr * 1.4f, lineY, sr), star)
                canvas.drawPath(PrintRender.sparklePath(rightStart + lineMaxLen + sr * 1.4f, lineY, sr), star)
            }
        }
    }

    /** Greedy word wrap into ≤ [maxLines] lines; shrinks textSize if a line still overflows. */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isBlank()) return emptyList()
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = ArrayList<String>(maxLines)
        var current = ""
        for ((i, w) in words.withIndex()) {
            val candidate = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines.add(current)
                if (lines.size >= maxLines - 1) {
                    current = words.subList(i, words.size).joinToString(" ")
                    break
                }
                current = w
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        val widest = lines.maxOf { paint.measureText(it) }
        if (widest > maxWidth && widest > 0f) paint.textSize = (paint.textSize * maxWidth / widest).coerceAtLeast(6f)
        return lines
    }

    // ------------------------------------------------------------------
    // Filmstrip (Ref. 1)
    // ------------------------------------------------------------------

    private fun stripRect(outW: Int, outH: Int): RectF {
        val stripW = outW * 0.66f
        val stripH = outH * 0.90f
        val left = (outW - stripW) / 2f
        val top = (outH - stripH) / 2f
        return RectF(left, top, left + stripW, top + stripH)
    }

    private fun computeFilmstripSlots(outW: Int, outH: Int): List<OverlayRenderer.SlotRect> {
        val strip = stripRect(outW, outH)
        val stripW = strip.width()
        val stripH = strip.height()
        val innerLeft = strip.left + stripW * FILM_INNER_LEFT
        val innerRight = strip.right - stripW * FILM_INNER_RIGHT
        val innerW = (innerRight - innerLeft).toInt()
        val gap = (stripH * 0.022f).toInt()
        val vPad = (stripH * 0.035f).toInt()
        val cellH = ((stripH - 2 * vPad - 2 * gap) / 3f).toInt()
        return (0 until 3).map { idx ->
            val boxTop = (strip.top + vPad + idx * (cellH + gap)).toInt()
            CollageLayout.fit3by2InBox(innerLeft.toInt(), boxTop, innerW, cellH, idx)
        }
    }

    private fun drawFilmstrip3(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        look: TemplateLook,
        title: String,
        opts: RenderOpts,
        shots: ShotPool,
        frameFor: (Int) -> String,
        frameText: String
    ) {
        val strip = stripRect(outW, outH)
        val stripW = strip.width()
        val stripH = strip.height()
        val radius = stripW * 0.018f
        val festive = look.festive

        if (look.deco == Deco.PAPER_BANDS) drawSparkleBands(canvas, outW.toFloat(), outH.toFloat(), min(outW, outH).toFloat())

        canvas.save()
        canvas.rotate(CollageLayout.FILMSTRIP_TILT_DEG, outW / 2f, outH / 2f)
        PrintRender.softShadowRect(canvas, strip, radius, stripW * 0.03f, stripW * 0.015f, 120)
        val (c0, c1) = if (festive) Color.rgb(184, 86, 47) to Color.rgb(158, 68, 36) else Color.rgb(24, 24, 27) to Color.rgb(14, 14, 16)
        canvas.drawRoundRect(strip, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(strip.left, strip.top, strip.right, strip.bottom, c0, c1, Shader.TileMode.CLAMP)
        })
        PrintRender.texture(canvas, strip, radius, PrintRender.noiseTile(128, 3L, 40), stripW / 128f * 0.35f, PrintRender.Blend.MULTIPLY, if (festive) 60 else 30)
        PrintRender.texture(canvas, strip, radius, PrintRender.grainTile(), textureScale(outW, outH), PrintRender.Blend.OVERLAY, 46)

        val sprocketW = stripW * 0.048f
        val sprocketH = stripW * 0.034f
        val sprocketR = stripW * 0.008f
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (festive) Color.rgb(239, 232, 220) else Color.rgb(238, 236, 232) }
        val holeEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 60, 25, 10); style = Paint.Style.STROKE; strokeWidth = stripW * 0.0025f
        }
        val count = 22
        val step = stripH / (count + 1)
        val leftX = strip.left + stripW * 0.03f
        val rightX = strip.right - stripW * 0.03f - sprocketW
        for (i in 1..count) {
            val cy = strip.top + i * step
            for (x in floatArrayOf(leftX, rightX)) {
                val r = RectF(x, cy - sprocketH / 2f, x + sprocketW, cy + sprocketH / 2f)
                canvas.drawRoundRect(r, sprocketR, sprocketR, holePaint)
                canvas.drawRoundRect(r, sprocketR, sprocketR, holeEdge)
            }
        }

        val slots = computeFilmstripSlots(outW, outH)
        for ((idx, slot) in slots.withIndex()) {
            val rectF = RectF(slot.left.toFloat(), slot.top.toFloat(), slot.right.toFloat(), slot.bottom.toFloat())
            shots.use(slot.shotIndex, slot.width, slot.height) { prepared ->
                if (prepared != null) {
                    val r = min(slot.width, slot.height) * 0.02f
                    drawPhoto(canvas, prepared, rectF, r, opts.final)
                    drawFrameOver(canvas, rectF, r, frameFor(idx), frameText)
                } else {
                    drawEmptySlotPlaceholder(canvas, Rect(slot.left, slot.top, slot.right, slot.bottom), roundedCorners = true, isNext = idx == opts.nextShotIndex)
                }
            }
        }

        val markColor = if (festive) Color.argb(225, 248, 234, 212) else Color.argb(200, 232, 196, 120)
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = markColor
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = stripW * 0.034f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        val triPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = markColor; style = Paint.Style.STROKE; strokeWidth = stripW * 0.004f; strokeJoin = Paint.Join.ROUND
        }
        val sprocketEdge = 0.03f + 0.048f
        val markX = strip.right - stripW * (sprocketEdge + FILM_INNER_RIGHT) / 2f
        for ((idx, slot) in slots.withIndex()) {
            val y = slot.top + slot.height * 0.16f
            canvas.save()
            canvas.rotate(-90f, markX, y)
            canvas.drawText("${idx + 6}A", markX, y + markPaint.textSize * 0.35f, markPaint)
            canvas.restore()
            val ty = slot.top + slot.height * 0.36f
            val ts = stripW * 0.016f
            canvas.drawPath(Path().apply {
                moveTo(markX - ts, ty - ts); lineTo(markX + ts, ty - ts); lineTo(markX, ty + ts * 1.3f); close()
            }, triPaint)
        }
        if (title.isNotEmpty()) {
            val textX = strip.left + stripW * (sprocketEdge + FILM_INNER_LEFT) / 2f
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = markColor
                textSize = (stripW * 0.032f).coerceAtLeast(6f)
                typeface = font(FONT_SANS_BOLD, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.14f
            }
            val maxTextLen = stripH * 0.80f
            val measured = textPaint.measureText(title)
            if (measured > maxTextLen && measured > 0f) textPaint.textSize *= maxTextLen / measured
            val cy = strip.top + stripH * 0.5f
            canvas.save()
            canvas.rotate(-90f, textX, cy)
            canvas.drawText(title, textX, cy + textPaint.textSize * 0.35f, textPaint)
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawFilmstripDeco(canvas: Canvas, outW: Int, outH: Int, look: TemplateLook, alpha: Float) {
        val w = outW.toFloat()
        val h = outH.toFloat()
        val u = min(outW, outH).toFloat()
        val strip = stripRect(outW, outH)
        sticker(STICKER_SNOWFLAKE, snowPalette(look))?.let {
            PrintRender.drawSticker(canvas, it, square(w * 0.92f, h * 0.17f, w * 0.20f), 8f, alpha = alpha * 0.95f)
            PrintRender.drawSticker(canvas, it, square(w * 0.07f, h * 0.62f, w * 0.15f), -6f, alpha = alpha * 0.95f)
        }
        drawScatteredSparkles(canvas, w, h, u, look, alpha)
        sticker(STICKER_HOLLY, HOLLY_PALETTE)?.let {
            val shadow = stickerShadow(u)
            PrintRender.drawSticker(canvas, it, square(strip.left + w * 0.02f, strip.top + h * 0.04f, w * 0.30f), -28f, shadow, alpha)
            PrintRender.drawSticker(canvas, it, square(strip.right - w * 0.02f, strip.bottom - h * 0.05f, w * 0.30f), 152f, shadow, alpha)
        }
    }

    // ------------------------------------------------------------------
    // 2×2 full-bleed with centered gold title (Ref. 2)
    // ------------------------------------------------------------------

    private fun drawGridGold(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        look: TemplateLook,
        title: String,
        opts: RenderOpts,
        shots: ShotPool,
        frameFor: (Int) -> String,
        frameText: String
    ): List<OverlayRenderer.SlotRect> {
        val slots = CollageLayout.computeCollageSlots(CaptureMode.GRID_4_GOLD, outW, outH)
        for (s in slots) {
            val rect = RectF(s.left.toFloat(), s.top.toFloat(), s.right.toFloat(), s.bottom.toFloat())
            shots.use(s.shotIndex, s.width, s.height) { prepared ->
                if (prepared != null) {
                    drawPhoto(canvas, prepared, rect, 0f, opts.final)
                    drawFrameOver(canvas, rect, 0f, frameFor(s.shotIndex), frameText)
                } else {
                    drawEmptySlotPlaceholder(canvas, Rect(s.left, s.top, s.right, s.bottom), false, s.shotIndex == opts.nextShotIndex)
                }
            }
        }
        val w = outW.toFloat()
        val h = outH.toFloat()
        val u = min(w, h)
        // soft center scrim keeps the gold title legible on any photo
        canvas.drawRect(0f, 0f, w, h, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(w / 2f, h / 2f, u * 0.55f,
                intArrayOf(Color.argb(95, 10, 6, 2), Color.argb(0, 10, 6, 2)), null, Shader.TileMode.CLAMP)
        })
        sticker(STICKER_BOW, BOW_PALETTE)?.let {
            val shadow = PrintRender.Shadow(u * 0.012f, u * 0.004f, u * 0.01f, Color.argb(120, 20, 0, 0))
            PrintRender.drawSticker(canvas, it, square(w * 0.13f, h * 0.075f, u * 0.36f), -32f, shadow)
            PrintRender.drawSticker(canvas, it, square(w * 0.87f, h * 0.925f, u * 0.36f), 148f, shadow)
        }
        if (title.isNotEmpty()) {
            drawTitleBlock(canvas, title, RectF(w * 0.06f, h * 0.38f, w * 0.94f, h * 0.62f), look, sizeFactor = 0.46f, overPhoto = true)
        }
        return slots
    }

    // ------------------------------------------------------------------
    // Hero + 3 overlapping polaroids (Ref. 3)
    // ------------------------------------------------------------------

    private fun drawHeroPolaroids(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        look: TemplateLook,
        title: String,
        opts: RenderOpts,
        shots: ShotPool,
        frameFor: (Int) -> String,
        frameText: String
    ): List<OverlayRenderer.SlotRect> {
        val w = outW.toFloat()
        val h = outH.toFloat()
        val u = min(w, h)
        drawStringLights(canvas, w, h * 0.15f, u, mirrored = false)
        drawStringLights(canvas, w, h * 0.15f, u, mirrored = true)
        sticker(STICKER_SNOWFLAKE, mapOf("#000000" to "#FFFFFF"))?.let { flake ->
            val flakes = floatArrayOf(
                0.068f, 0.33f, 0.065f, 0.105f, 0.64f, 0.042f, 0.022f, 0.50f, 0.05f, 0.062f, 0.88f, 0.05f,
                0.94f, 0.25f, 0.062f, 0.915f, 0.44f, 0.04f, 0.972f, 0.62f, 0.06f, 0.905f, 0.90f, 0.042f
            )
            for (i in flakes.indices step 3) {
                PrintRender.drawSticker(canvas, flake, square(w * flakes[i], h * flakes[i + 1], w * flakes[i + 2]), i * 4f)
            }
        }
        if (title.isNotEmpty()) drawTitleBlock(canvas, title, RectF(w * 0.2f, h * 0.035f, w * 0.8f, h * 0.175f), look, sizeFactor = 0.78f)

        val slots = CollageLayout.computeCollageSlots(CaptureMode.HERO_POLAROIDS_4, outW, outH)
        val hero = slots.first()
        val inset = w * 0.011f
        val frame = RectF(hero.left - inset, hero.top - inset, hero.right + inset, hero.bottom + inset)
        PrintRender.softShadowRect(canvas, frame, 0f, u * 0.014f, u * 0.006f, 120)
        canvas.drawRect(frame, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val heroRect = RectF(hero.left.toFloat(), hero.top.toFloat(), hero.right.toFloat(), hero.bottom.toFloat())
        shots.use(hero.shotIndex, hero.width, hero.height) { heroShot ->
            if (heroShot != null) {
                drawPhoto(canvas, heroShot, heroRect, 0f, opts.final)
                drawFrameOver(canvas, heroRect, 0f, frameFor(hero.shotIndex), frameText)
            } else {
                drawEmptySlotPlaceholder(canvas, Rect(hero.left, hero.top, hero.right, hero.bottom), false, opts.nextShotIndex == hero.shotIndex)
            }
        }

        for (s in slots.drop(1)) {
            shots.use(s.shotIndex, s.width, s.height) { prepared ->
                if (prepared != null) {
                    drawCollageSlot(canvas, prepared, Rect(s.left, s.top, s.right, s.bottom), look, frameFor(s.shotIndex), frameText, 0f, true, opts.final, cardSticker = true)
                } else {
                    drawEmptySlotPlaceholder(canvas, Rect(s.left, s.top, s.right, s.bottom), false, s.shotIndex == opts.nextShotIndex)
                }
            }
        }
        return slots
    }

    // ------------------------------------------------------------------
    // 3 fanned polaroids in a winter forest
    // ------------------------------------------------------------------

    private fun drawPolaroidFan(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        look: TemplateLook,
        title: String,
        opts: RenderOpts,
        shots: ShotPool,
        frameFor: (Int) -> String,
        frameText: String
    ): List<OverlayRenderer.SlotRect> {
        val w = outW.toFloat()
        val h = outH.toFloat()
        ForestScene.drawBack(canvas, w, h, ForestScene.POLAROIDS)

        val slots = CollageLayout.computeCollageSlots(CaptureMode.POLAROID_FAN_3, outW, outH)
        // center card last so it overlaps its neighbours like a fanned hand of cards (shared with hit-testing)
        for (s in CollageLayout.paintOrder(CaptureMode.POLAROID_FAN_3, slots)) {
            shots.use(s.shotIndex, s.width, s.height) { prepared ->
                if (prepared != null) {
                    drawCollageSlot(canvas, prepared, Rect(s.left, s.top, s.right, s.bottom), look, frameFor(s.shotIndex), frameText, s.rotationDeg, true, opts.final, cardSticker = false)
                } else {
                    canvas.save()
                    canvas.rotate(s.rotationDeg, (s.left + s.right) / 2f, (s.top + s.bottom) / 2f)
                    drawEmptySlotPlaceholder(canvas, Rect(s.left, s.top, s.right, s.bottom), false, s.shotIndex == opts.nextShotIndex)
                    canvas.restore()
                }
            }
        }
        ForestScene.drawFront(canvas, w, h, ForestScene.POLAROIDS)
        if (title.isNotEmpty()) drawTitleBlock(canvas, title, RectF(w * 0.12f, h * 0.04f, w * 0.88f, h * 0.20f), look, sizeFactor = 0.70f)
        return slots
    }

    private fun starPath(cx: Float, cy: Float, r: Float, inner: Float = 0.46f, rotDeg: Float = -90f): Path = Path().apply {
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * inner
            val a = Math.toRadians((rotDeg + i * 36f).toDouble())
            val px = cx + (rr * cos(a)).toFloat()
            val py = cy + (rr * sin(a)).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }

    // ------------------------------------------------------------------
    // Shape-mask mosaics (Ref. 5)
    // ------------------------------------------------------------------

    private fun drawShapeMosaic(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        columns: Int,
        photos: Int,
        shape: ShapeGeometry.Shape,
        look: TemplateLook,
        title: String,
        opts: RenderOpts,
        shots: ShotPool
    ): List<OverlayRenderer.SlotRect> {
        val w = outW.toFloat()
        val h = outH.toFloat()
        val u = min(w, h)
        val box = ShapeGeometry.shapeBox(outW, outH)
        val bw = box[2] - box[0]
        val path = ShapeGeometry.path(shape, box)
        val tiles = ShapeGeometry.tiles(shape, outW, outH, columns, photos)

        if (shape == ShapeGeometry.Shape.TREE) ForestScene.drawBack(canvas, w, h, ForestScene.PHOTO_TREE)
        if (title.isNotEmpty()) drawTitleBlock(canvas, title, RectF(w * 0.10f, h * 0.035f, w * 0.90f, h * 0.15f), look, sizeFactor = 0.8f)

        // depth: soft shadow of the whole shape
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 0, 0, 0)
            maskFilter = BlurMaskFilter((u * 0.012f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        })
        // tiles in an offscreen layer, then masked by the anti-aliased shape path
        canvas.saveLayer(RectF(box[0] - 2f, box[1] - 2f, box[2] + 2f, box[3] + 2f), null)
        // Solid base: gutters read as thin bars, and outline tips too small for a tile of their own
        // (ShapeGeometry drops those cells) stay part of the silhouette.
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.mosaicBase })
        val holes = ArrayList<RectF>()
        for (t in tiles) {
            val rect = RectF(t.left.toFloat(), t.top.toFloat(), t.right.toFloat(), t.bottom.toFloat())
            shots.use(t.shotIndex, t.width, t.height) { prepared ->
                if (prepared?.hole == true) holes += rect
                else if (prepared != null) drawPhoto(canvas, prepared, rect, 0f, opts.final)
                else drawEmptySlotPlaceholder(canvas, Rect(t.left, t.top, t.right, t.bottom), false, t.shotIndex == opts.nextShotIndex)
            }
        }
        // erase everything OUTSIDE the shape: an xfermode only touches pixels the geometry covers,
        // so the mask is the inverse-filled path with DST_OUT (anti-aliased partial coverage at the edge)
        val outside = Path(path).apply { fillType = Path.FillType.INVERSE_WINDING }
        canvas.drawPath(outside, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
        canvas.restore()
        // holes through the layer AND the shape shadow below: tile ∩ shape, anti-aliased
        if (holes.isNotEmpty()) {
            val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            for (r in holes) {
                val tile = Path().apply { addRect(r, Path.Direction.CW) }
                if (tile.op(path, Path.Op.INTERSECT)) canvas.drawPath(tile, clear)
            }
        }

        // thin contour separates dark photos from a dark background
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = look.mosaicBase
            style = Paint.Style.STROKE
            strokeWidth = (u * 0.005f).coerceAtLeast(1f)
            strokeJoin = Paint.Join.ROUND
        })

        val foil = Paint(Paint.ANTI_ALIAS_FLAG)
        when (shape) {
            ShapeGeometry.Shape.TREE -> {
                val r = bw * 0.065f
                val cx = (box[0] + box[2]) / 2f
                val cy = box[1] - r * 0.15f
                canvas.drawCircle(cx, cy, r * 2.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(cx, cy, r * 2.2f, intArrayOf(Color.argb(110, 255, 226, 150), Color.argb(0, 255, 226, 150)), null, Shader.TileMode.CLAMP)
                })
                foil.shader = foilShader(RectF(cx - r, cy - r, cx + r, cy + r), Foil.GOLD)
                canvas.drawPath(starPath(cx, cy, r), foil)
            }
            ShapeGeometry.Shape.BAUBLE -> {
                val circleTop = box[1] + 0.12f * (box[3] - box[1])
                val cx = (box[0] + box[2]) / 2f
                val capW = bw * 0.15f
                val capH = bw * 0.065f
                val cap = RectF(cx - capW / 2f, circleTop - capH * 0.75f, cx + capW / 2f, circleTop + capH * 0.25f)
                PrintRender.softShadowRect(canvas, cap, capH * 0.2f, (u * 0.004f).coerceAtLeast(1f), u * 0.002f, 90)
                foil.shader = foilShader(cap, Foil.GOLD)
                canvas.drawRoundRect(cap, capH * 0.2f, capH * 0.2f, foil)
                sticker(STICKER_BOW, BOW_PALETTE)?.let {
                    val s = bw * 0.18f
                    PrintRender.drawSticker(canvas, it, square(cx, cap.top - s * 0.30f, s), 0f, stickerShadow(u))
                }
            }
            ShapeGeometry.Shape.STAR -> {
                sticker(STICKER_SNOWFLAKE, mapOf("#000000" to "#E8CFA0"))?.let { flake ->
                    val spots = floatArrayOf(0.16f, 0.30f, 0.05f, 0.85f, 0.32f, 0.045f, 0.12f, 0.70f, 0.04f, 0.88f, 0.74f, 0.05f, 0.30f, 0.90f, 0.035f, 0.72f, 0.92f, 0.035f)
                    for (i in spots.indices step 3) {
                        if (ShapeGeometry.near(shape, box, w * spots[i], h * spots[i + 1], w * spots[i + 2] / 2f)) continue
                        PrintRender.drawSticker(canvas, flake, square(w * spots[i], h * spots[i + 1], w * spots[i + 2]), i * 7f, alpha = 0.9f)
                    }
                }
                drawScatteredSparkles(canvas, w, h, u, look, 1f, gold = true, minYFraction = 0.17f) { x, y, r -> ShapeGeometry.near(shape, box, x, y, r) }
            }
            ShapeGeometry.Shape.HEART -> drawScatteredSparkles(canvas, w, h, u, look, 0.8f, gold = true, minYFraction = 0.17f) { x, y, r -> ShapeGeometry.near(shape, box, x, y, r) }
        }
        return tiles
    }

    // ------------------------------------------------------------------
    // Decoration bands (vector only)
    // ------------------------------------------------------------------

    private fun sticker(name: String, palette: Map<String, String> = emptyMap()): SVG? = frameStore.loadSticker(name, palette)

    private fun stickerShadow(u: Float) = PrintRender.Shadow(u * 0.006f, u * 0.003f, u * 0.006f, Color.argb(100, 30, 10, 0))

    private fun square(cx: Float, cy: Float, size: Float) = RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)

    private fun snowPalette(look: TemplateLook): Map<String, String> = mapOf(
        "#000000" to when {
            look.deco == Deco.PAPER_BANDS -> "#C0532F"
            look.foil == Foil.SILVER -> "#EAF4FF"
            look.deco == Deco.PINE_GARLAND -> "#E8CFA0"
            else -> "#FFFFFF"
        }
    )

    private fun drawDecoBands(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        mode: CaptureMode,
        look: TemplateLook,
        slots: List<OverlayRenderer.SlotRect>,
        alpha: Float,
        footerH: Int
    ) {
        val u = min(outW, outH).toFloat()
        val w = outW.toFloat()
        val fullH = outH.toFloat()
        val h = (outH - footerH).toFloat()
        val reserves = CollageLayout.computeDecorationReserves(mode, outW, outH - footerH)
        val topBand = reserves.top.toFloat()
        val bottomBand = reserves.bottom.toFloat()
        val holly = sticker(STICKER_HOLLY, HOLLY_PALETTE)
        val shadow = stickerShadow(u)

        when (look.deco) {
            Deco.PINE_GARLAND -> {
                drawBaubleGarland(canvas, w, topBand, u, alpha)
                holly?.let {
                    val s = max(bottomBand * 1.5f, u * 0.10f)
                    PrintRender.drawSticker(canvas, it, square(s * 0.48f, fullH - s * 0.42f, s), 20f, shadow, alpha)
                    PrintRender.drawSticker(canvas, it, square(w - s * 0.48f, fullH - s * 0.42f, s), -20f, shadow, alpha)
                }
            }
            Deco.STRING_LIGHTS -> {
                drawStringLights(canvas, w, topBand, u, mirrored = false)
                drawStringLights(canvas, w, topBand, u, mirrored = true)
                sticker(STICKER_BOW, BOW_PALETTE)?.let {
                    PrintRender.drawSticker(canvas, it, square(w / 2f, topBand * 0.5f, topBand * 1.05f), 0f, shadow, alpha)
                }
                holly?.let {
                    val s = max(bottomBand * 1.6f, u * 0.11f)
                    PrintRender.drawSticker(canvas, it, square(s * 0.45f, fullH - s * 0.40f, s), 25f, shadow, alpha)
                    PrintRender.drawSticker(canvas, it, square(w - s * 0.45f, fullH - s * 0.40f, s), -25f, shadow, alpha)
                }
            }
            Deco.SNOWFLAKES -> sticker(STICKER_SNOWFLAKE, snowPalette(look))?.let {
                val sizes = floatArrayOf(0.62f, 0.42f, 0.78f, 0.5f, 0.66f, 0.38f, 0.72f, 0.46f)
                val n = sizes.size
                for (i in 0 until n) {
                    val cx = w * (i + 0.5f) / n
                    PrintRender.drawSticker(canvas, it, square(cx, topBand * 0.5f, topBand * sizes[i]), i * 13f, alpha = alpha * 0.9f)
                    PrintRender.drawSticker(canvas, it, square(cx, h - bottomBand * 0.5f, bottomBand * sizes[(i + 3) % n]), i * 17f, alpha = alpha * 0.85f)
                }
            }
            Deco.PAPER_BANDS -> {
                drawSparkleBands(canvas, w, fullH, u)
                sticker(STICKER_SNOWFLAKE, snowPalette(look))?.let {
                    PrintRender.drawSticker(canvas, it, square(w - topBand * 0.9f, topBand * 0.95f, topBand * 1.2f), 8f, alpha = alpha)
                }
                holly?.let { PrintRender.drawSticker(canvas, it, square(topBand * 0.95f, topBand * 0.9f, topBand * 1.6f), -28f, shadow, alpha) }
            }
            Deco.NONE -> Unit
        }

        // Vector dividers between stacked slots in strip/story layouts
        if (mode == CaptureMode.STRIP_3 || mode == CaptureMode.STRIP_DOUBLE || mode == CaptureMode.STORY_3) {
            val foil = Paint(Paint.ANTI_ALIAS_FLAG)
            for (colSlots in slots.groupBy { it.left }.values) {
                val sorted = colSlots.sortedBy { it.top }
                for (i in 0 until sorted.size - 1) {
                    val upper = sorted[i]
                    val lower = sorted[i + 1]
                    val midY = (upper.bottom + lower.top) / 2f
                    val cx = upper.left + upper.width / 2f
                    val r = ((lower.top - upper.bottom) * 0.42f).coerceAtLeast(3f)
                    val len = upper.width * 0.22f
                    foil.shader = foilShader(RectF(cx - len - r * 2, midY - r, cx + len + r * 2, midY + r), look.foil)
                    foil.alpha = (230 * alpha).toInt()
                    foil.style = Paint.Style.FILL
                    canvas.drawPath(PrintRender.sparklePath(cx, midY, r), foil)
                    foil.style = Paint.Style.STROKE
                    foil.strokeWidth = (r * 0.12f).coerceAtLeast(1f)
                    foil.strokeCap = Paint.Cap.ROUND
                    canvas.drawLine(cx - r * 1.8f - len, midY, cx - r * 1.8f, midY, foil)
                    canvas.drawLine(cx + r * 1.8f, midY, cx + r * 1.8f + len, midY, foil)
                }
            }
        }
    }

    /** Ref-1 style rust bands with white 4-point sparkles at the very top and bottom. */
    private fun drawSparkleBands(canvas: Canvas, w: Float, h: Float, u: Float) {
        val bandH = u * 0.045f
        val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(184, 86, 47) }
        val star = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(250, 246, 238) }
        for (top in floatArrayOf(0f, h - bandH)) {
            val r = RectF(0f, top, w, top + bandH)
            canvas.drawRect(r, band)
            PrintRender.texture(canvas, r, 0f, PrintRender.grainTile(), (w / 3840f).coerceAtLeast(0.2f), PrintRender.Blend.OVERLAY, 40)
            val n = max(6, (w / (bandH * 2.4f)).toInt())
            for (i in 0 until n) canvas.drawPath(PrintRender.sparklePath(w * (i + 0.5f) / n, top + bandH / 2f, bandH * 0.34f, 0.10f), star)
        }
    }

    private fun drawScatteredSparkles(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        look: TemplateLook,
        alpha: Float,
        gold: Boolean = false,
        minYFraction: Float = 0f,
        occupied: (x: Float, y: Float, radius: Float) -> Boolean = { _, _, _ -> false }
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (look.light && !gold) Color.rgb(252, 249, 243) else Color.rgb(246, 226, 170)
            this.alpha = (255 * alpha).toInt()
        }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((70 * alpha).toInt(), 150, 110, 80)
            maskFilter = BlurMaskFilter((u * 0.004f).coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
        }
        val spots = floatArrayOf(
            0.57f, 0.08f, 0.04f, 0.45f, 0.11f, 0.02f, 0.80f, 0.27f, 0.025f, 0.05f, 0.29f, 0.02f, 0.10f, 0.36f, 0.035f,
            0.94f, 0.47f, 0.025f, 0.95f, 0.56f, 0.04f, 0.10f, 0.78f, 0.025f, 0.82f, 0.94f, 0.03f, 0.06f, 0.52f, 0.016f
        )
        for (i in spots.indices step 3) {
            if (spots[i + 1] < minYFraction) continue // keep the title band clean
            if (occupied(w * spots[i], h * spots[i + 1], w * spots[i + 2] * 0.8f)) continue // never on a photo
            val p = PrintRender.sparklePath(w * spots[i], h * spots[i + 1], w * spots[i + 2] * 0.8f)
            canvas.drawPath(p, glow)
            canvas.drawPath(p, fill)
        }
    }

    /** Gold wire across the top band with svgrepo baubles hanging on thin threads. */
    private fun drawBaubleGarland(canvas: Canvas, w: Float, band: Float, u: Float, alpha: Float) {
        val bauble = sticker(STICKER_BAUBLE) ?: return
        val wireY = band * 0.16f
        val gold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = foilShader(RectF(0f, 0f, w, band), Foil.GOLD)
            style = Paint.Style.STROKE
            strokeWidth = (u * 0.0028f).coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
            this.alpha = (255 * alpha).toInt()
        }
        val wire = Path().apply {
            moveTo(0f, wireY)
            quadTo(w * 0.25f, wireY + band * 0.16f, w * 0.5f, wireY)
            quadTo(w * 0.75f, wireY + band * 0.16f, w, wireY)
        }
        canvas.drawPath(wire, gold)
        val pm = PathMeasure(wire, false)
        val pos = FloatArray(2)
        val thread = Paint(gold).apply { strokeWidth = gold.strokeWidth * 0.5f }
        val shadow = stickerShadow(u)
        val n = 7
        for (i in 0 until n) {
            pm.getPosTan(pm.length * (i + 0.5f) / n, pos, null)
            val size = band * (if (i % 2 == 0) 0.48f else 0.38f)
            val top = pos[1] + band * (if (i % 2 == 0) 0.22f else 0.12f)
            canvas.drawLine(pos[0], pos[1], pos[0], top + size * 0.08f, thread)
            PrintRender.drawSticker(canvas, bauble, RectF(pos[0] - size / 2f, top, pos[0] + size / 2f, top + size), 0f, shadow, alpha)
        }
    }

    /** Ref-3 style warm string lights in a top corner (procedural vector). */
    private fun drawStringLights(canvas: Canvas, w: Float, band: Float, u: Float, mirrored: Boolean) {
        canvas.save()
        if (mirrored) {
            canvas.translate(w, 0f)
            canvas.scale(-1f, 1f)
        }
        val reachX = w * 0.24f
        val reachY = band * 0.95f
        val wire = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(232, 201, 160); style = Paint.Style.STROKE; strokeWidth = (u * 0.0032f).coerceAtLeast(1f); strokeCap = Paint.Cap.ROUND
        }
        val paths = listOf(
            Path().apply { moveTo(-w * 0.01f, reachY); cubicTo(reachX * 0.3f, reachY * 1.05f, reachX * 0.75f, reachY * 0.7f, reachX, -band * 0.05f) },
            Path().apply { moveTo(-w * 0.01f, reachY * 0.3f); cubicTo(reachX * 0.2f, reachY * 0.45f, reachX * 0.45f, reachY * 0.35f, reachX * 0.6f, -band * 0.05f) }
        )
        val bulbs = listOf(floatArrayOf(0.18f, 0.5f, 0.8f), floatArrayOf(0.5f))
        val r = u * 0.0105f
        for ((pi, p) in paths.withIndex()) {
            canvas.drawPath(p, wire)
            val pm = PathMeasure(p, false)
            val pos = FloatArray(2)
            for (t in bulbs[pi]) {
                pm.getPosTan(pm.length * t, pos, null)
                canvas.drawCircle(pos[0], pos[1], r * 2.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(pos[0], pos[1], r * 2.4f,
                        intArrayOf(Color.argb(120, 255, 236, 200), Color.argb(0, 255, 236, 200)), null, Shader.TileMode.CLAMP)
                })
                canvas.drawCircle(pos[0], pos[1], r * 1.25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 220, 190) })
                canvas.drawCircle(pos[0], pos[1], r * 0.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 248, 235) })
            }
        }
        canvas.restore()
    }

    // ------------------------------------------------------------------
    // Recap editorial headline
    // ------------------------------------------------------------------

    /**
     * Editorial headline inside the reserved top band [band] (= the actual slot inset, which
     * shrinks when a footer is shown) so it never overlaps the photos. Geometry: [RecapHeadline].
     */
    private fun drawRecapHeadline(canvas: Canvas, outW: Int, outH: Int, mode: CaptureMode, look: TemplateLook, band: Float, year: Int) {
        val light = look.light
        val titleColor = if (light) Color.rgb(40, 24, 16) else Color.rgb(246, 236, 212)
        val kickerColor = if (light) Color.rgb(130, 90, 30) else Color.rgb(222, 190, 134)
        val issueColor = if (light) Color.rgb(80, 52, 24) else Color.rgb(202, 182, 148)
        val ruleColor = if (light) Color.argb(230, 186, 150, 72) else Color.argb(220, 214, 176, 108)
        val serifDisplay = font(FONT_SERIF, Typeface.create(Typeface.SERIF, Typeface.BOLD))
        val italicSerif = font(FONT_SERIF_ITALIC, Typeface.create(Typeface.SERIF, Typeface.ITALIC))
        val sansBold = font(FONT_SANS_BOLD, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
        val g = RecapHeadline.layout(mode, outW, outH, band) ?: return

        when (mode) {
            CaptureMode.RECAP_HERO_4 -> {
                val badgeRect = RectF(g.badgeL, g.badgeT, g.badgeR, g.badgeB)
                val badgeH = badgeRect.height()
                canvas.drawRoundRect(badgeRect, badgeH * 0.3f, badgeH * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = foilShader(badgeRect, Foil.GOLD)
                })
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(14, 12, 10)
                    textSize = badgeH * 0.46f
                    typeface = sansBold
                    textAlign = Paint.Align.CENTER
                    letterSpacing = 0.22f
                }
                val fm = labelPaint.fontMetrics
                canvas.drawText("RECAP", badgeRect.centerX(), badgeRect.centerY() - (fm.ascent + fm.descent) / 2f, labelPaint)
            }
            CaptureMode.RECAP_YEAR_6 -> {
                canvas.drawText(string(R.string.recap_kicker), g.padX, g.kickerBaseline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = kickerColor; textSize = g.kickerSize; typeface = sansBold; letterSpacing = 0.22f; isSubpixelText = true
                })
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = titleColor; textSize = g.titleSize; typeface = serifDisplay; letterSpacing = -0.005f; isSubpixelText = true
                }
                val titleText = string(R.string.recap_title)
                val maxTitleW = outW * 0.70f
                val measured = titlePaint.measureText(titleText)
                if (measured > maxTitleW && measured > 0f) titlePaint.textSize *= maxTitleW / measured
                canvas.drawText(titleText, g.padX, g.titleBaseline, titlePaint)
                canvas.drawText("Issue  ·  $year", outW - g.padX, g.issueBaseline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = issueColor; textSize = g.issueSize; typeface = italicSerif; textAlign = Paint.Align.RIGHT; isSubpixelText = true
                })
                canvas.drawLine(g.padX, g.ruleY, outW - g.padX, g.ruleY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ruleColor; strokeWidth = g.ruleStroke; strokeCap = Paint.Cap.ROUND
                })
            }
            CaptureMode.RECAP_GRID_9 -> {
                canvas.drawText("— YEAR IN REVIEW —", outW / 2f, g.kickerBaseline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = kickerColor; textSize = g.kickerSize; typeface = sansBold; textAlign = Paint.Align.CENTER; letterSpacing = 0.30f; isSubpixelText = true
                })
                canvas.drawText(year.toString(), outW / 2f, g.titleBaseline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = titleColor; textSize = g.titleSize; typeface = serifDisplay; textAlign = Paint.Align.CENTER; isSubpixelText = true
                })
            }
            else -> Unit
        }
    }

    private fun foilShader(bounds: RectF, foil: Foil): Shader {
        val colors = when (foil) {
            Foil.SILVER -> intArrayOf(Color.rgb(141, 168, 196), Color.rgb(228, 240, 252), Color.rgb(168, 194, 220), Color.rgb(244, 250, 255), Color.rgb(124, 151, 180))
            Foil.PINE -> intArrayOf(Color.rgb(18, 56, 42), Color.rgb(42, 92, 70), Color.rgb(20, 61, 46), Color.rgb(52, 104, 80), Color.rgb(16, 48, 36))
            Foil.GOLD -> intArrayOf(Color.rgb(182, 139, 58), Color.rgb(245, 225, 164), Color.rgb(200, 157, 72), Color.rgb(255, 242, 198), Color.rgb(158, 115, 40))
        }
        return LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom, colors, null, Shader.TileMode.CLAMP)
    }

    companion object {
        /** Minimum JPEG quality for collage print masters. */
        const val PRINT_JPEG_QUALITY = 95

        /** Filmstrip inner margins (fraction of strip width) between sprockets and photos. */
        const val FILM_INNER_LEFT = 0.125f
        const val FILM_INNER_RIGHT = 0.14f

        const val FONT_SCRIPT = "fonts/GreatVibes-Regular.ttf"
        const val FONT_BRUSH = "fonts/KaushanScript-Regular.ttf"
        const val FONT_SERIF = "fonts/DMSerifDisplay-Regular.ttf"
        const val FONT_SERIF_ITALIC = "fonts/DMSerifDisplay-Italic.ttf"
        const val FONT_SANS_BOLD = "fonts/Lato-Bold.ttf"

        const val STICKER_HOLLY = "holly.svg"
        const val STICKER_SNOWFLAKE = "snowflake.svg"
        const val STICKER_BAUBLE = "bauble.svg"
        const val STICKER_BOW = "bow.svg"

        val HOLLY_PALETTE = mapOf("#616834" to "#1C6A35", "#909650" to "#3E9A50", "#ea563a" to "#D2232E")
        val BOW_PALETTE = mapOf("#444DBD" to "#8E0F1C", "#515BE0" to "#C8202F", "#6E76E5" to "#E5484F")
    }
}
