package de.optibooth.render

import de.optibooth.settings.isSingleFrame

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_DEFAULT
import de.optibooth.settings.mosaicColumns
import de.optibooth.settings.PhotoQuality
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal object CollageLayout {

    data class DecorationReserves(val top: Int, val bottom: Int) {
        val vertical: Int get() = top + bottom
    }

    /**
     * Height (in px) at the top/bottom of the canvas reserved for the template's decoration
     * bands. Slots are inset by these values so garlands, lights etc. never cover photos.
     */
    fun computeDecorationReserves(mode: CaptureMode, outW: Int, outH: Int): DecorationReserves {
        when (mode) {
            CaptureMode.RECAP_HERO_4 -> return DecorationReserves((outH * 0.10f).toInt(), (outH * 0.02f).toInt())
            CaptureMode.RECAP_YEAR_6 -> return DecorationReserves((outH * 0.18f).toInt(), (outH * 0.02f).toInt())
            CaptureMode.RECAP_GRID_9 -> return DecorationReserves((outH * 0.095f).toInt(), (outH * 0.02f).toInt())
            CaptureMode.FILMSTRIP_3 -> return DecorationReserves(0, 0)
            else -> Unit
        }
        if (CollageTemplates.isComposed(mode)) return DecorationReserves(0, 0)
        val (topFactor, bottomFactor) = when (CollageTemplates.look(mode).deco) {
            Deco.PINE_GARLAND -> 0.11f to 0.075f
            Deco.STRING_LIGHTS, Deco.SNOWFLAKES -> 0.07f to 0.07f
            Deco.PAPER_BANDS -> 0.07f to 0.02f
            Deco.NONE -> return DecorationReserves(0, 0)
        }
        return DecorationReserves((outH * topFactor).toInt(), (outH * bottomFactor).toInt())
    }

    fun computeCanvasSize(mode: CaptureMode, quality: PhotoQuality): Pair<Int, Int> {
        return when (mode) {
            CaptureMode.STRIP_3 -> {
                val w = (quality.collageH * 0.65f).toInt().coerceAtLeast(720)
                val h = (w * 2.25f).toInt()
                w to h
            }
            CaptureMode.STRIP_DOUBLE -> {
                val w = quality.collageW
                val h = (w * 1.08f).toInt()
                w to h
            }
            CaptureMode.STORY_3, CaptureMode.FILMSTRIP_3 -> {
                val w = quality.collageH
                val h = (w * 16) / 9
                w to h
            }
            CaptureMode.RECAP_HERO_4, CaptureMode.RECAP_YEAR_6 -> {
                // Editorial 16:11 landscape spread (matches magazine proportion)
                val w = quality.collageW
                val h = (w * 11f / 16f).toInt()
                w to h
            }
            CaptureMode.RECAP_GRID_9 -> {
                // Portrait 13:16 magazine mosaic
                val w = (quality.collageH * 0.95f).toInt().coerceAtLeast(900)
                val h = (w * 16f / 13f).toInt()
                w to h
            }
            CaptureMode.GRID_4_GOLD -> {
                // Portrait 3:4, four full-bleed 3:4 cells
                val w = quality.collageH
                w to (w * 4) / 3
            }
            CaptureMode.HERO_POLAROIDS_4, CaptureMode.POLAROID_FAN_3 -> {
                // Landscape 4:3 card
                val w = quality.collageW
                w to (w * 3) / 4
            }
            CaptureMode.SHAPE_HEART, CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR -> {
                quality.collageH to quality.collageH
            }
            else -> quality.collageW to quality.collageH
        }
    }

    internal fun fit3by2InBox(
        bx: Int,
        by: Int,
        bw: Int,
        bh: Int,
        shotIndex: Int,
        rotationDeg: Float = 0f,
        polaroidStyle: Boolean = false
    ): OverlayRenderer.SlotRect {
        val targetRatio = 1.5f
        val boxRatio = bw.toFloat() / bh.coerceAtLeast(1).toFloat()
        val w: Int
        val h: Int
        if (boxRatio > targetRatio) {
            h = bh
            w = (h * targetRatio).toInt()
        } else {
            w = bw
            h = (w / targetRatio).toInt()
        }
        val left = bx + (bw - w) / 2
        val top = by + (bh - h) / 2
        return OverlayRenderer.SlotRect(left, top, left + w, top + h, shotIndex, rotationDeg, polaroidStyle)
    }

    fun computeCollageSlots(mode: CaptureMode, outW: Int, outH: Int, mosaicGrid: Int = MOSAIC_GRID_DEFAULT): List<OverlayRenderer.SlotRect> =
        computeCollageSlots(mode, outW, outH, DecorationReserves(0, 0), mosaicGrid)

    fun computeCollageSlots(
        mode: CaptureMode,
        outW: Int,
        outH: Int,
        reserves: DecorationReserves,
        /** Mosaic grid level 1..5 (tile columns); ignored by other templates. */
        mosaicGrid: Int = MOSAIC_GRID_DEFAULT
    ): List<OverlayRenderer.SlotRect> {
        val basePad = (min(outW, outH) * 0.032f).toInt()
        val pad = basePad
        val gap = (min(outW, outH) * 0.020f).toInt()
        val topOffset = max(pad, reserves.top)
        val bottomOffset = max(pad, reserves.bottom)
        val usableH = max(1, outH - topOffset - bottomOffset)
        val t = topOffset
        ShapeGeometry.shapeFor(mode)?.let { return ShapeGeometry.tiles(it, outW, outH, mosaicColumns(mosaicGrid), mode.photoCount(mosaicGrid)) }
        return when (mode) {
            CaptureMode.GRID_4_GOLD -> {
                // full bleed, hairline seams
                val seam = max(1, (min(outW, outH) * 0.003f).toInt())
                val cw = (outW - seam) / 2
                val ch = (outH - seam) / 2
                listOf(
                    OverlayRenderer.SlotRect(0, 0, cw, ch, 0),
                    OverlayRenderer.SlotRect(cw + seam, 0, outW, ch, 1),
                    OverlayRenderer.SlotRect(0, ch + seam, cw, outH, 2),
                    OverlayRenderer.SlotRect(cw + seam, ch + seam, outW, outH, 3)
                )
            }
            CaptureMode.HERO_POLAROIDS_4 -> {
                val inset = (outW * 0.011f).toInt()
                val hero = OverlayRenderer.SlotRect(
                    (outW * 0.13f).toInt() + inset, (outH * 0.19f).toInt() + inset,
                    (outW * 0.87f).toInt() - inset, (outH * 0.80f).toInt() - inset, 0
                )
                // square polaroid photos overlapping the hero's lower edge
                val photo = (outW * 0.16f).toInt()
                val top = (outH * 0.635f).toInt()
                val centers = floatArrayOf(0.245f, 0.49f, 0.735f)
                listOf(hero) + centers.mapIndexed { i, c ->
                    val left = (outW * c).toInt() - photo / 2
                    OverlayRenderer.SlotRect(left, top, left + photo, top + photo, i + 1, rotationDeg = 0f, polaroidStyle = true)
                }
            }
            CaptureMode.POLAROID_FAN_3 -> {
                val photo = (outW * 0.224f).toInt()
                val specs = listOf(Triple(0.271f, 0.479f, -8f), Triple(0.50f, 0.455f, 1.5f), Triple(0.729f, 0.479f, 8f))
                specs.mapIndexed { i, (cx, cy, rot) ->
                    val left = (outW * cx).toInt() - photo / 2
                    val top = (outH * cy).toInt() - photo / 2
                    OverlayRenderer.SlotRect(left, top, left + photo, top + photo, i, rotationDeg = rot, polaroidStyle = true)
                }
            }
            CaptureMode.COLLAGE_2 -> {
                val cellW = (outW - 2 * pad - gap) / 2
                val cellH = usableH
                listOf(
                    fit3by2InBox(pad, t, cellW, cellH, 0),
                    fit3by2InBox(pad + cellW + gap, t, cellW, cellH, 1)
                )
            }
            CaptureMode.STRIP_3 -> {
                val cellW = outW - 2 * pad
                val cellH = (usableH - 2 * gap) / 3
                listOf(
                    fit3by2InBox(pad, t, cellW, cellH, 0),
                    fit3by2InBox(pad, t + cellH + gap, cellW, cellH, 1),
                    fit3by2InBox(pad, t + (cellH + gap) * 2, cellW, cellH, 2)
                )
            }
            CaptureMode.STRIP_DOUBLE -> {
                val stripGap = gap * 2
                val colW = (outW - 2 * pad - stripGap) / 2
                val rowH = (usableH - 2 * gap) / 3
                val rX = pad + colW + stripGap
                listOf(
                    fit3by2InBox(pad, t, colW, rowH, 0),
                    fit3by2InBox(pad, t + rowH + gap, colW, rowH, 1),
                    fit3by2InBox(pad, t + (rowH + gap) * 2, colW, rowH, 2),
                    fit3by2InBox(rX, t, colW, rowH, 0),
                    fit3by2InBox(rX, t + rowH + gap, colW, rowH, 1),
                    fit3by2InBox(rX, t + (rowH + gap) * 2, colW, rowH, 2)
                )
            }
            CaptureMode.STORY_3, CaptureMode.FILMSTRIP_3 -> {
                val cellW = outW - 2 * pad
                val cellH = (usableH - 2 * gap) / 3
                listOf(
                    fit3by2InBox(pad, t, cellW, cellH, 0),
                    fit3by2InBox(pad, t + cellH + gap, cellW, cellH, 1),
                    fit3by2InBox(pad, t + (cellH + gap) * 2, cellW, cellH, 2)
                )
            }
            CaptureMode.COLLAGE_4 -> {
                val cellW = (outW - 2 * pad - gap) / 2
                val cellH = (usableH - gap) / 2
                listOf(
                    fit3by2InBox(pad, t, cellW, cellH, 0),
                    fit3by2InBox(pad + cellW + gap, t, cellW, cellH, 1),
                    fit3by2InBox(pad, t + cellH + gap, cellW, cellH, 2),
                    fit3by2InBox(pad + cellW + gap, t + cellH + gap, cellW, cellH, 3)
                )
            }
            CaptureMode.POLAROID_4 -> {
                val outerPad = (min(outW, outH) * 0.065f).toInt()
                val vOuter = max(outerPad, (reserves.top + reserves.bottom) / 2 + outerPad / 2)
                val cellW = (outW - 2 * outerPad - gap * 2) / 2
                val usableHp = max(1, outH - 2 * vOuter - gap * 2)
                val cellH = usableHp / 2
                val innerW = (cellW * 0.84f).toInt()
                val innerH = (cellH * 0.78f).toInt()
                val dx = (cellW - innerW) / 2
                val dy = (cellH - innerH) / 3
                listOf(
                    fit3by2InBox(outerPad + dx, vOuter + dy, innerW, innerH, 0, rotationDeg = -5.5f, polaroidStyle = true),
                    fit3by2InBox(outerPad + cellW + gap * 2 + dx, vOuter + dy, innerW, innerH, 1, rotationDeg = 4.8f, polaroidStyle = true),
                    fit3by2InBox(outerPad + dx, vOuter + cellH + gap * 2 + dy, innerW, innerH, 2, rotationDeg = 3.5f, polaroidStyle = true),
                    fit3by2InBox(outerPad + cellW + gap * 2 + dx, vOuter + cellH + gap * 2 + dy, innerW, innerH, 3, rotationDeg = -4.5f, polaroidStyle = true)
                )
            }
            CaptureMode.COLLAGE_5 -> {
                val leftW = (outW * 0.45f).toInt()
                val leftH = usableH
                val rx = pad + leftW + gap
                val rw = (outW - rx - pad - gap) / 2
                val rh = (usableH - gap) / 2
                listOf(
                    fit3by2InBox(pad, t, leftW, leftH, 0),
                    fit3by2InBox(rx, t, rw, rh, 1),
                    fit3by2InBox(rx + rw + gap, t, rw, rh, 2),
                    fit3by2InBox(rx, t + rh + gap, rw, rh, 3),
                    fit3by2InBox(rx + rw + gap, t + rh + gap, rw, rh, 4)
                )
            }
            CaptureMode.RECAP_HERO_4 -> {
                // Editorial spread: large hero left + 3 rotated polaroid secondaries right.
                val heroW = (outW * 0.56f).toInt()
                val heroH = usableH
                val rightX = pad + heroW + gap * 2
                val rightW = outW - rightX - pad
                val cellH = (heroH - gap * 2) / 3
                val innerW = (rightW * 0.86f).toInt()
                val innerH = (cellH * 0.80f).toInt()
                val dx = (rightW - innerW) / 2
                val dy = (cellH - innerH) / 3
                val rotations = floatArrayOf(-4.5f, 3.2f, -2.4f)
                listOf(
                    fit3by2InBox(pad, t, heroW, heroH, 0),
                    fit3by2InBox(rightX + dx, t + dy, innerW, innerH, 1,
                        rotationDeg = rotations[0], polaroidStyle = true),
                    fit3by2InBox(rightX + dx, t + cellH + gap + dy, innerW, innerH, 2,
                        rotationDeg = rotations[1], polaroidStyle = true),
                    fit3by2InBox(rightX + dx, t + 2 * (cellH + gap) + dy, innerW, innerH, 3,
                        rotationDeg = rotations[2], polaroidStyle = true)
                )
            }
            CaptureMode.RECAP_YEAR_6 -> {
                // Magazine: hero top-left + sidebar top-right + 4-tile row below.
                val heroH = (usableH * 0.60f).toInt()
                val heroW = (outW * 0.64f).toInt() - pad / 2
                val sideX = pad + heroW + gap
                val sideW = outW - sideX - pad
                val botY = t + heroH + gap
                val botH = usableH - heroH - gap
                val tileW = (outW - 2 * pad - 3 * gap) / 4
                listOf(
                    fit3by2InBox(pad, t, heroW, heroH, 0),
                    fit3by2InBox(sideX, t, sideW, heroH, 1),
                    fit3by2InBox(pad + 0 * (tileW + gap), botY, tileW, botH, 2),
                    fit3by2InBox(pad + 1 * (tileW + gap), botY, tileW, botH, 3),
                    fit3by2InBox(pad + 2 * (tileW + gap), botY, tileW, botH, 4),
                    fit3by2InBox(pad + 3 * (tileW + gap), botY, tileW, botH, 5)
                )
            }
            CaptureMode.RECAP_GRID_9 -> {
                // 3×4 asymmetric mosaic: 2×2 hero + right column (2) + 2 bottom rows
                // of 3 — Spotify-Wrapped style on a portrait canvas.
                val cellW = (outW - 2 * pad - 2 * gap) / 3
                val cellH = (usableH - 3 * gap) / 4
                val heroW = cellW * 2 + gap
                val heroH = cellH * 2 + gap
                val rx = pad + heroW + gap
                val row2Y = t + heroH + gap
                val row3Y = row2Y + cellH + gap
                listOf(
                    fit3by2InBox(pad, t, heroW, heroH, 0),
                    fit3by2InBox(rx, t, cellW, cellH, 1),
                    fit3by2InBox(rx, t + cellH + gap, cellW, cellH, 2),
                    fit3by2InBox(pad + 0 * (cellW + gap), row2Y, cellW, cellH, 3),
                    fit3by2InBox(pad + 1 * (cellW + gap), row2Y, cellW, cellH, 4),
                    fit3by2InBox(pad + 2 * (cellW + gap), row2Y, cellW, cellH, 5),
                    fit3by2InBox(pad + 0 * (cellW + gap), row3Y, cellW, cellH, 6),
                    fit3by2InBox(pad + 1 * (cellW + gap), row3Y, cellW, cellH, 7),
                    fit3by2InBox(pad + 2 * (cellW + gap), row3Y, cellW, cellH, 8)
                )
            }
            else -> {
                val leftW = (outW * 0.56f).toInt()
                val leftH = usableH
                val rightX = pad + leftW + gap
                val rightW = outW - rightX - pad
                val rightH = (usableH - gap) / 2
                listOf(
                    fit3by2InBox(pad, t, leftW, leftH, 0),
                    fit3by2InBox(rightX, t, rightW, rightH, 1),
                    fit3by2InBox(rightX, t + rightH + gap, rightW, rightH, 2)
                )
            }
        }
    }

    /**
     * Height of the generic footer title band. 0 when there is no title or the template draws its
     * own title (composed templates, mosaics, filmstrip). Shared by renderer and tests.
     */
    fun footerHeight(mode: CaptureMode, outH: Int, hasTitle: Boolean, final: Boolean): Int {
        if (!hasTitle || mode == CaptureMode.FILMSTRIP_3 || CollageTemplates.isComposed(mode)) return 0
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
    fun paintOrder(mode: CaptureMode, slots: List<OverlayRenderer.SlotRect>): List<OverlayRenderer.SlotRect> =
        if (mode == CaptureMode.POLAROID_FAN_3 && slots.size == 3) listOf(slots[0], slots[2], slots[1]) else slots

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

    /** The filmstrip is drawn tilted by this angle around the canvas center. */
    const val FILMSTRIP_TILT_DEG = -2.5f

    /**
     * Slots as they appear on the rendered canvas: templates that draw a whole group transformed
     * (the tilted filmstrip) get each slot's center moved and its rotation set accordingly.
     */
    fun visualSlots(mode: CaptureMode, slots: List<OverlayRenderer.SlotRect>, outW: Int, outH: Int): List<OverlayRenderer.SlotRect> {
        if (mode != CaptureMode.FILMSTRIP_3) return slots
        val rad = Math.toRadians(FILMSTRIP_TILT_DEG.toDouble())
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
                rotationDeg = s.rotationDeg + FILMSTRIP_TILT_DEG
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

    fun layout(mode: CaptureMode, outW: Int, outH: Int, band: Float): Geometry? {
        if (band <= 0f) return null
        val pad = min(outW, outH) * 0.022f
        return when (mode) {
            CaptureMode.RECAP_HERO_4 -> {
                val top = pad * 1.4f
                val badgeH = min(outH * 0.044f, (band - top) * 0.92f).coerceAtLeast(1f)
                val l = pad * 2f
                Geometry(padX = l, badgeL = l, badgeT = top, badgeR = l + badgeH * 2.6f, badgeB = top + badgeH, bottom = top + badgeH)
            }
            CaptureMode.RECAP_YEAR_6 -> {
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
            CaptureMode.RECAP_GRID_9 -> {
                val titleSize = band * 0.58f
                Geometry(
                    padX = outW / 2f,
                    kickerBaseline = band * 0.40f, kickerSize = band * 0.24f,
                    titleBaseline = band * 0.90f, titleSize = titleSize,
                    // kicker is caps, title is the year (digits): no descenders
                    bottom = max(band * 0.40f + band * 0.24f * DIGIT_DESCENT, band * 0.90f + titleSize * DIGIT_DESCENT)
                )
            }
            else -> null
        }
    }
}
