package de.optibooth.render

import de.optibooth.settings.isSingleFrame

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_DEFAULT
import de.optibooth.settings.PhotoQuality
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal object CollageLayout {

    data class DecorationReserves(val top: Int, val bottom: Int) {
        val vertical: Int get() = top + bottom
    }

    /** White edge around a photo with [PhotoEdge.MAT], as a share of the canvas width. */
    const val MAT_SHARE = 0.011f

    /**
     * Height (in px) at the top/bottom of the canvas reserved for the template's decoration
     * bands. Slots are inset by these values so garlands, lights etc. never cover photos.
     */
    fun computeDecorationReserves(mode: CaptureMode, outW: Int, outH: Int): DecorationReserves {
        val bands = CollageTemplates.of(mode).bands
        return DecorationReserves((outH * bands.top).toInt(), (outH * bands.bottom).toInt())
    }

    fun computeCanvasSize(mode: CaptureMode, quality: PhotoQuality): Pair<Int, Int> = CollageTemplates.of(mode).canvas.size(quality)

    fun computeCollageSlots(mode: CaptureMode, outW: Int, outH: Int, mosaicGrid: Int = MOSAIC_GRID_DEFAULT): List<OverlayRenderer.SlotRect> =
        computeCollageSlots(mode, outW, outH, DecorationReserves(0, 0), mosaicGrid)

    fun computeCollageSlots(
        mode: CaptureMode,
        outW: Int,
        outH: Int,
        reserves: DecorationReserves,
        /** Mosaic grid level 1..5 (tile columns); ignored by other templates. */
        mosaicGrid: Int = MOSAIC_GRID_DEFAULT
    ): List<OverlayRenderer.SlotRect> = CollageTemplates.of(mode).slots.place(SlotLayout.Area(outW, outH, reserves, mosaicGrid))

    /**
     * Height of the generic footer title band. 0 when there is no title or the template draws its
     * own title. Shared by renderer and tests.
     */
    fun footerHeight(mode: CaptureMode, outH: Int, hasTitle: Boolean, final: Boolean): Int {
        if (!hasTitle || !CollageTemplates.of(mode).hasFooter) return 0
        return (outH * 0.085f).toInt().coerceAtLeast(if (final) 48 else 12)
    }

    /** Polaroid card around a photo slot (l, t, r, b): side padding + deep bottom margin. */
    fun polaroidCard(left: Int, top: Int, right: Int, bottom: Int): FloatArray {
        val w = right - left
        val h = bottom - top
        val padSide = max(3f, w * 0.055f)
        val padBottom = max(6f, h * 0.20f)
        return floatArrayOf(left - padSide, top - padSide, right + padSide, bottom + padBottom)
    }

    /** Order in which slots are painted (later = on top). Hit-testing walks it backwards. */
    fun paintOrder(mode: CaptureMode, slots: List<OverlayRenderer.SlotRect>): List<OverlayRenderer.SlotRect> {
        val top = CollageTemplates.of(mode).topSlot?.let(slots::getOrNull) ?: return slots
        return slots - top + top
    }

    /**
     * Topmost slot under canvas point ([x], [y]): walks the paint order from the top, undoes each
     * slot's rotation around its center and includes the polaroid card margin.
     */
    fun hitTest(mode: CaptureMode, slots: List<OverlayRenderer.SlotRect>, x: Float, y: Float): OverlayRenderer.SlotRect? {
        for (s in paintOrder(mode, slots).asReversed()) {
            val cx = (s.left + s.right) / 2f
            val cy = (s.top + s.bottom) / 2f
            var px = x
            var py = y
            if (s.rotationDeg != 0f) {
                val rad = Math.toRadians(-s.rotationDeg.toDouble())
                val c = kotlin.math.cos(rad).toFloat()
                val sn = kotlin.math.sin(rad).toFloat()
                val dx = x - cx
                val dy = y - cy
                px = cx + dx * c - dy * sn
                py = cy + dx * sn + dy * c
            }
            val b = if (s.polaroidStyle) {
                polaroidCard(s.left, s.top, s.right, s.bottom)
            } else {
                floatArrayOf(s.left.toFloat(), s.top.toFloat(), s.right.toFloat(), s.bottom.toFloat())
            }
            if (px >= b[0] && px <= b[2] && py >= b[1] && py <= b[3]) return s
        }
        return null
    }

    /**
     * Slots as they appear on the rendered canvas: templates that draw a whole group transformed
     * (the tilted filmstrip) get each slot's center moved and its rotation set accordingly.
     */
    fun visualSlots(mode: CaptureMode, slots: List<OverlayRenderer.SlotRect>, outW: Int, outH: Int): List<OverlayRenderer.SlotRect> {
        if (CollageTemplates.of(mode).slots !is SlotLayout.Filmstrip) return slots
        val rad = Math.toRadians(SlotLayout.Filmstrip.TILT_DEG.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        val pcx = outW / 2f
        val pcy = outH / 2f
        return slots.map { s ->
            val dx = (s.left + s.right) / 2f - pcx
            val dy = (s.top + s.bottom) / 2f - pcy
            val cx = pcx + dx * cos - dy * sin
            val cy = pcy + dx * sin + dy * cos
            val hw = s.width / 2f
            val hh = s.height / 2f
            s.copy(
                left = (cx - hw).roundToInt(), top = (cy - hh).roundToInt(),
                right = (cx - hw).roundToInt() + s.width, bottom = (cy - hh).roundToInt() + s.height,
                rotationDeg = s.rotationDeg + SlotLayout.Filmstrip.TILT_DEG
            )
        }
    }

    fun slotAspectRatioForShot(mode: CaptureMode, shotIndex: Int, mosaicGrid: Int = MOSAIC_GRID_DEFAULT): Float? {
        if (mode.isSingleFrame) return null
        val (w, h) = computeCanvasSize(mode, PhotoQuality.LOW)
        val slots = computeCollageSlots(mode, w, h, computeDecorationReserves(mode, w, h), mosaicGrid)
        val s = slots.firstOrNull { it.shotIndex == shotIndex } ?: return null
        return s.width.toFloat() / s.height.toFloat().coerceAtLeast(1f)
    }
}

/**
 * Pure geometry of the recap editorial headlines, scaled to the reserved top band so the text
 * always stays above the photos (also when a footer shrinks the band).
 */
internal object RecapHeadline {

    data class Geometry(
        val padX: Float,
        val kickerBaseline: Float = 0f,
        val kickerSize: Float = 0f,
        val titleBaseline: Float = 0f,
        val titleSize: Float = 0f,
        val issueBaseline: Float = 0f,
        val issueSize: Float = 0f,
        val ruleY: Float = 0f,
        val ruleStroke: Float = 0f,
        val badgeL: Float = 0f,
        val badgeT: Float = 0f,
        val badgeR: Float = 0f,
        val badgeB: Float = 0f,
        /** Lowest painted y (conservative: includes glyph descent and stroke). */
        val bottom: Float
    )

    /** Conservative descent of the display fonts relative to text size (letters / digits only). */
    private const val DESCENT = 0.30f
    private const val DIGIT_DESCENT = 0.05f

    fun layout(kind: HeadlineKind, outW: Int, outH: Int, band: Float): Geometry? {
        if (band <= 0f) return null
        val pad = min(outW, outH) * 0.022f
        return when (kind) {
            HeadlineKind.BADGE -> {
                val top = pad * 1.4f
                val badgeH = min(outH * 0.044f, (band - top) * 0.92f).coerceAtLeast(1f)
                val l = pad * 2f
                Geometry(padX = l, badgeL = l, badgeT = top, badgeR = l + badgeH * 2.6f, badgeB = top + badgeH, bottom = top + badgeH)
            }
            HeadlineKind.ISSUE -> {
                val titleSize = band * 0.44f
                val ruleY = band * 0.96f
                val stroke = (band * 0.013f).coerceAtLeast(1f)
                Geometry(
                    padX = pad * 2f,
                    kickerBaseline = band * 0.30f, kickerSize = band * 0.15f,
                    titleBaseline = band * 0.78f, titleSize = titleSize,
                    issueBaseline = band * 0.76f, issueSize = band * 0.22f,
                    ruleY = ruleY, ruleStroke = stroke,
                    bottom = max(band * 0.78f + titleSize * DESCENT, ruleY + stroke / 2f)
                )
            }
            HeadlineKind.YEAR -> {
                val titleSize = band * 0.58f
                Geometry(
                    padX = outW / 2f,
                    kickerBaseline = band * 0.40f, kickerSize = band * 0.24f,
                    titleBaseline = band * 0.90f, titleSize = titleSize,
                    // kicker is caps, title is the year (digits): no descenders
                    bottom = max(band * 0.40f + band * 0.24f * DIGIT_DESCENT, band * 0.90f + titleSize * DIGIT_DESCENT)
                )
            }
        }
    }
}
