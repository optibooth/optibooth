package de.optibooth.ui

import androidx.compose.runtime.Immutable
import de.optibooth.render.OverlayRenderer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Where the immersive view looks: canvas point ([cx], [cy]) at the view center, [scale] view px
 * per canvas px, view rotated by [rotationDeg] (counter-rotates a tilted slot upright).
 */
internal data class CameraPose(val cx: Float, val cy: Float, val scale: Float, val rotationDeg: Float)

/**
 * How long the parts of the way from one shot to the next take. A short pause between the photos
 * shortens them, so that the view has arrived before the next shutter; a long one does not stretch
 * them: the view then rests at the next slot.
 */
@Immutable
data class ImmersiveTiming(
    /** White flash of the shutter. */
    val flashMs: Long = 250,
    /** The frozen shot stays framed this long before the view travels on. */
    val holdMs: Long = 700,
    val travelMs: Int = 720,
    /** The frozen shot settles into its slot. */
    val snapMs: Int = 520
) {
    companion object {
        fun forPause(pauseMs: Long): ImmersiveTiming {
            val full = ImmersiveTiming()
            val hold = minOf(full.holdMs, pauseMs * 2 / 5)
            return ImmersiveTiming(
                flashMs = minOf(full.flashMs, pauseMs / 7),
                holdMs = hold,
                travelMs = minOf(full.travelMs, (pauseMs / 2).toInt()),
                snapMs = minOf(full.snapMs, hold.toInt())
            )
        }
    }
}

/** Pure camera math of the immersive collage capture (poses, interpolation, mapping). */
internal object ImmersiveCamera {
    /** The framed slot fills at most this much of the view (room for status bar and controls). */
    const val SLOT_FILL_W = 0.80f
    const val SLOT_FILL_H = 0.68f
    const val OVERVIEW_FILL = 0.88f
    /** Zooming in less than this over the overview is not worth leaving it. */
    private const val MIN_ZOOM_OVER_OVERVIEW = 1.12f
    private const val MAX_TRAVEL_DIP = 0.30f

    fun overview(canvasW: Float, canvasH: Float, viewW: Float, viewH: Float): CameraPose =
        CameraPose(canvasW / 2f, canvasH / 2f, min(viewW * OVERVIEW_FILL / canvasW, viewH * OVERVIEW_FILL / canvasH), 0f)

    /**
     * The slot that stands for [shot] when it repeats in several (mosaic tiles): the most complete
     * one ([coverage]: share inside the shape; edge tiles are mostly background), among those the
     * one nearest the center, so consecutive shots stay close together and the view moves calmly.
     */
    fun heroSlot(
        slots: List<OverlayRenderer.SlotRect>,
        shot: Int,
        coverage: (OverlayRenderer.SlotRect) -> Float = { 1f }
    ): OverlayRenderer.SlotRect? {
        val own = slots.filter { it.shotIndex == shot }
        if (own.size <= 1) return own.firstOrNull()
        val cx = (slots.minOf { it.left } + slots.maxOf { it.right }) / 2f
        val cy = (slots.minOf { it.top } + slots.maxOf { it.bottom }) / 2f
        val best = own.maxOf { coverage(it) }
        return own.filter { coverage(it) >= best - COVERAGE_TOLERANCE }
            .minBy { hypot((it.left + it.right) / 2f - cx, (it.top + it.bottom) / 2f - cy) }
    }

    private const val COVERAGE_TOLERANCE = 0.05f

    /**
     * Frames the slot(s) of [shot]: with [heroOnly] (mosaics, whose tiles of one shot are spread
     * over the whole shape) just its [heroSlot], else the union of its slots (double strips),
     * unrotated. Falls back to the overview when zooming in would barely help.
     */
    fun focus(
        slots: List<OverlayRenderer.SlotRect>,
        shot: Int,
        canvasW: Float,
        canvasH: Float,
        viewW: Float,
        viewH: Float,
        heroOnly: Boolean = false,
        coverage: (OverlayRenderer.SlotRect) -> Float = { 1f }
    ): CameraPose {
        val ov = overview(canvasW, canvasH, viewW, viewH)
        val own = if (heroOnly) listOfNotNull(heroSlot(slots, shot, coverage)) else slots.filter { it.shotIndex == shot }
        if (own.isEmpty()) return ov
        val l = own.minOf { it.left }.toFloat()
        val t = own.minOf { it.top }.toFloat()
        val r = own.maxOf { it.right }.toFloat()
        val b = own.maxOf { it.bottom }.toFloat()
        val scale = min(viewW * SLOT_FILL_W / (r - l).coerceAtLeast(1f), viewH * SLOT_FILL_H / (b - t).coerceAtLeast(1f))
        if (scale <= ov.scale * MIN_ZOOM_OVER_OVERVIEW) return ov
        val rotation = if (own.size == 1) -own[0].rotationDeg else 0f
        return CameraPose((l + r) / 2f, (t + b) / 2f, scale, rotation)
    }

    /**
     * Start of the intro: the live view in the slot of [shot] exactly as large as the full-screen
     * viewfinder (both fill-crop the camera image), so switching to the collage does not jump.
     */
    fun intro(
        slots: List<OverlayRenderer.SlotRect>,
        shot: Int,
        liveAspect: Float,
        canvasW: Float,
        canvasH: Float,
        viewW: Float,
        viewH: Float,
        coverage: (OverlayRenderer.SlotRect) -> Float = { 1f }
    ): CameraPose {
        val s = heroSlot(slots, shot, coverage) ?: return overview(canvasW, canvasH, viewW, viewH)
        val aspect = liveAspect.coerceAtLeast(0.1f)
        val inSlot = max(s.width / aspect, s.height.toFloat())
        val onScreen = max(viewW / aspect, viewH)
        return CameraPose((s.left + s.right) / 2f, (s.top + s.bottom) / 2f, onScreen / inSlot.coerceAtLeast(1f), -s.rotationDeg)
    }

    /**
     * Pose between [a] and [b] at [t] (0..1): zoom interpolated geometrically (constant perceived
     * speed), rotation the short way, and a pull-back of [dip] at mid-flight so travelling between
     * slots briefly shows where it goes.
     */
    fun lerp(a: CameraPose, b: CameraPose, t: Float, dip: Float): CameraPose {
        val logScale = ln(a.scale) + (ln(b.scale) - ln(a.scale)) * t
        val pull = 1f - dip * sin(PI * t).toFloat()
        val dRot = ((b.rotationDeg - a.rotationDeg + 540f) % 360f) - 180f
        return CameraPose(
            cx = a.cx + (b.cx - a.cx) * t,
            cy = a.cy + (b.cy - a.cy) * t,
            scale = exp(logScale) * pull,
            rotationDeg = a.rotationDeg + dRot * t
        )
    }

    /** Pull-back for a move from [a] to [b]: grows with the distance in view widths. */
    fun travelDip(a: CameraPose, b: CameraPose, viewW: Float): Float {
        val dist = hypot(b.cx - a.cx, b.cy - a.cy) * min(a.scale, b.scale) / viewW.coerceAtLeast(1f)
        return (dist * 0.25f).coerceIn(0f, MAX_TRAVEL_DIP)
    }

    /**
     * Opacity of the spotlight scrim while travelling (0..1 progress): gone at mid-flight, where
     * the cut-out switches from the old to the new slot, so it never jumps.
     */
    fun spotlightFade(t: Float): Float = kotlin.math.abs(cos(PI * t)).toFloat()

    /** Canvas point → view point under [pose]. */
    fun toView(pose: CameraPose, x: Float, y: Float, viewW: Float, viewH: Float): Pair<Float, Float> {
        val rad = Math.toRadians(pose.rotationDeg.toDouble())
        val dx = (x - pose.cx) * pose.scale
        val dy = (y - pose.cy) * pose.scale
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return (viewW / 2f + dx * c - dy * s) to (viewH / 2f + dx * s + dy * c)
    }
}
