package de.optibooth.render

import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_COLUMNS
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isSingleFrame
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Turns an [Arrangement] into pixels. */
internal object CollageLayout {

    /** Units of the arrangement → pixels of the canvas. */
    class Frame(val scale: Float, val dx: Float, val dy: Float) {
        fun x(units: Float) = units * scale + dx
        fun y(units: Float) = units * scale + dy
        fun len(units: Float) = units * scale
    }

    fun computeCanvasSize(mode: CaptureMode, quality: PhotoQuality): Pair<Int, Int> = CollageTemplates.of(mode).canvas.size(quality)

    /** Photos in paint order (later = on top). Without a title they fill its place too. */
    fun slots(
        mode: CaptureMode, style: CollageStyle, outW: Int, outH: Int, hasTitle: Boolean, mosaicColumns: Int = MOSAIC_COLUMNS
    ): List<SlotRect> {
        val arrangement = CollageTemplates.of(mode, mosaicColumns)
        val frame = frame(arrangement, style, outW, outH, hasTitle)
        // Edges do not depend on the occasion, only their colors.
        val spec = CollageStyles.of(arrangement, CollageLook(style))
        return arrangement.photosIn(style).map { p ->
            val w = frame.len(p.w).roundToInt()
            val h = frame.len(p.h).roundToInt()
            val left = frame.x(p.x - p.w / 2f).roundToInt()
            val top = frame.y(p.y - p.h / 2f).roundToInt()
            val margin = margin(p, spec, arrangement)
            SlotRect(
                left, top, left + w, top + h, p.shot,
                rotationDeg = if (spec.tilts) p.rotation else 0f,
                shape = p.shape, tilt = p.tilt,
                mosaic = p.mosaic?.let { listOf(frame.x(it.left), frame.y(it.top), frame.x(it.right), frame.y(it.bottom)).map(Float::roundToInt) },
                cardSide = frame.len(margin.first).roundToInt(), cardBottom = frame.len(margin.second).roundToInt()
            )
        }
    }

    /** Card or white edge around a photo in units: sides and top, bottom. */
    private fun margin(p: Place, spec: StyleSpec, arrangement: Arrangement): Pair<Float, Float> {
        val edge = when (p.kind) {
            Place.Kind.PRINT -> return min(spec.print.side, arrangement.printEdge).let { it to it }
            Place.Kind.MOTIF -> return 0f to 0f
            Place.Kind.CARD -> spec.card
        }
        val side = edge.side + edge.sideShare * p.w
        return side to if (edge.bottomShare > 0f) edge.bottomShare * p.h else side
    }

    fun frame(arrangement: Arrangement, style: CollageStyle, outW: Int, outH: Int, hasTitle: Boolean): Frame {
        val full = outW / arrangement.width
        if (hasTitle) return Frame(full, 0f, 0f)
        val box = content(arrangement, style)
        val margin = min(arrangement.width, arrangement.height) * 0.05f
        val zoom = min((arrangement.width - 2 * margin) / (box.right - box.left), (arrangement.height - 2 * margin) / (box.bottom - box.top))
            .coerceIn(1f, if (arrangement.isFilm(style)) 1f else MAX_ZOOM) // the holes of a film stay where they are
        val scale = full * zoom
        return Frame(scale, outW / 2f - (box.left + box.right) / 2f * scale, outH / 2f - (box.top + box.bottom) / 2f * scale)
    }

    /** Everything that is not text, in units. */
    private fun content(arrangement: Arrangement, style: CollageStyle): Box {
        val spec = CollageStyles.of(arrangement, CollageLook(style))
        val boxes = arrangement.photosIn(style).map { p ->
            val (side, bottom) = margin(p, spec, arrangement)
            val a = Math.toRadians(if (spec.tilts) p.rotation.toDouble() else 0.0)
            val hw = p.w / 2f + side
            val hh = p.h / 2f + maxOf(side, bottom)
            val ex = (hw * abs(cos(a)) + hh * abs(sin(a))).toFloat()
            val ey = (hw * abs(sin(a)) + hh * abs(cos(a))).toFloat()
            Box(p.x - ex, p.y - ey, p.x + ex, p.y + ey)
        } + listOfNotNull(arrangement.motifBox)
        return Box(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }

    private const val MAX_ZOOM = 1.25f

    /**
     * Topmost photo under canvas point ([x], [y]), its card included: walks the paint order from the
     * top and undoes the rotation of each slot around its center.
     */
    fun hitTest(slots: List<SlotRect>, x: Float, y: Float): SlotRect? = slots.lastOrNull { s ->
        val (px, py) = unrotated(s, x, y)
        if (s.shape == PhotoShape.RECT) {
            val b = s.cardBounds()
            px >= b[0] && px <= b[2] && py >= b[1] && py <= b[3]
        } else {
            ShapeOutline.contains(s.outline(), px, py)
        }
    }

    /** Whether the area of [s], grown by [margin], covers canvas point ([x], [y]). */
    fun covers(s: SlotRect, x: Float, y: Float, margin: Float): Boolean {
        val (px, py) = unrotated(s, x, y)
        val b = s.cardBounds()
        return px >= b[0] - margin && px <= b[2] + margin && py >= b[1] - margin && py <= b[3] + margin
    }

    private fun unrotated(s: SlotRect, x: Float, y: Float): Pair<Float, Float> {
        if (s.rotationDeg == 0f) return x to y
        val cx = (s.left + s.right) / 2f
        val cy = (s.top + s.bottom) / 2f
        val rad = Math.toRadians(-s.rotationDeg.toDouble())
        val c = cos(rad).toFloat()
        val sn = sin(rad).toFloat()
        val dx = x - cx
        val dy = y - cy
        return (cx + dx * c - dy * sn) to (cy + dx * sn + dy * c)
    }

    fun slotAspectRatioForShot(mode: CaptureMode, shotIndex: Int, style: CollageStyle = CollageStyle.MAGAZINE): Float? {
        if (mode.isSingleFrame) return null
        val p = CollageTemplates.of(mode).photosIn(style).firstOrNull { it.shot == shotIndex } ?: return null
        return p.w / p.h
    }
}
