package de.optibooth.ui.attract

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Where a print of the photo wall hangs. The wall repeats itself every [periodX] and [periodY]. */
internal class WallSlot(val x: Double, val y: Double, val z: Double, val tilt: Float, val periodX: Double, val periodY: Double)

/** Eye of the viewer: place in front of the wall and roll in degrees. */
internal data class WallPose(val x: Double, val y: Double, val z: Double, val roll: Double) {
    fun towards(to: WallPose, part: Double) =
        WallPose(x + (to.x - x) * part, y + (to.y - y) * part, z + (to.z - z) * part, roll + (to.roll - roll) * part)
}

/** A slot as the viewer sees it: offset from the middle in short sides of the screen, size factor. */
internal class WallView(val x: Double, val y: Double, val distance: Double) {
    val scale: Double get() = 1.0 / distance
}

/**
 * Geometry of the photo wall. One unit is the short side of the screen at distance 1; prints hang in
 * three depths. A layer is wider than what is seen of it, so a print changes sides unseen. Unit-tested.
 */
internal class WallWorld(private val viewW: Double, private val viewH: Double, seed: Int = 7) {

    val slots: List<WallSlot>

    init {
        val random = Random(seed)
        slots = LAYERS.flatMap { (z, spacing) ->
            val periodX = viewW * z + MARGIN
            val periodY = viewH * z + MARGIN
            val cols = max(2, (periodX / spacing).roundToInt())
            val rows = max(2, (periodY / spacing).roundToInt())
            (0 until rows).flatMap { r ->
                (0 until cols).map { c ->
                    val shift = if (r % 2 == 0) 0.0 else 0.5
                    WallSlot(
                        x = (c + shift + random.nextDouble(-JITTER, JITTER)) * periodX / cols,
                        y = (r + random.nextDouble(-JITTER, JITTER)) * periodY / rows,
                        z = z + random.nextDouble(-0.08, 0.08),
                        tilt = random.nextDouble(-7.0, 7.0).toFloat(),
                        periodX = periodX,
                        periodY = periodY
                    )
                }
            }
        }
    }

    /** Slow drift along the wall; [t] in seconds. */
    fun wander(t: Double, speed: Double): WallPose = WallPose(
        x = t * 0.045 * speed,
        y = t * 0.018 * speed,
        z = 0.1 * sin(t * 0.21 * speed),
        roll = 1.2 * sin(t * 0.13 * speed)
    )

    fun view(slot: WallSlot, from: WallPose): WallView =
        WallView(wrap(slot.x - from.x, slot.periodX), wrap(slot.y - from.y, slot.periodY), slot.z - from.z)

    /** Not in sight: what hangs there can be exchanged unseen. */
    fun isHidden(slot: WallSlot, from: WallPose): Boolean = view(slot, from).let { v ->
        v.distance <= 0 || kotlin.math.abs(v.x) * v.scale > viewW / 2 + PRINT_SIDE * v.scale * 0.75 ||
            kotlin.math.abs(v.y) * v.scale > viewH / 2 + PRINT_SIDE * v.scale * 0.75
    }

    /** From where the print in [slot] fills the free part of the screen, upright; the nearest of its repetitions. */
    fun inFrontOf(slot: WallSlot, aspect: Float, from: WallPose): WallPose {
        val (w, h) = printSize(aspect)
        val distance = max(h / (FOCUS_H * viewH), w / (FOCUS_W * viewW))
        val v = view(slot, from)
        return WallPose(from.x + v.x, from.y + v.y, slot.z - distance, -slot.tilt.toDouble())
    }

    companion object {
        /** Long side of a print. */
        const val PRINT_SIDE = 0.46

        /** Depth and spacing of the layers, near to far. */
        private val LAYERS = listOf(1.0 to 0.98, 1.65 to 0.82, 2.5 to 0.86)
        private const val MARGIN = 1.12
        private const val JITTER = 0.17
        private const val FOCUS_H = 0.56
        private const val FOCUS_W = 0.72

        fun printSize(aspect: Float): Pair<Double, Double> =
            if (aspect >= 1f) PRINT_SIDE to PRINT_SIDE / aspect else PRINT_SIDE * aspect to PRINT_SIDE

        /** [d] as the shortest way on a ring of length [period]. */
        fun wrap(d: Double, period: Double): Double = d - period * Math.round(d / period)

        /** Nearness 0..1 of a flight that goes there, stays and comes back; [p] 0..1 of the whole time. */
        fun flight(p: Double, travel: Double, ease: (Float) -> Float): Double = when {
            p <= 0 || p >= 1 -> 0.0
            p < travel -> ease((p / travel).toFloat()).toDouble()
            p > 1 - travel -> 1.0 - ease(((p - 1 + travel) / travel).toFloat())
            else -> 1.0
        }

        /** While the view rests on a print it still comes a little closer. */
        fun breath(p: Double): Double = 0.03 * sin(PI * p.coerceIn(0.0, 1.0))
    }
}
