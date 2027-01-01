package de.optibooth.ui.attract

import de.optibooth.render.CollageSpot
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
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

    /** Period of the middle layer: far enough to be a flight, with others still behind it. */
    private val middleW = viewW * MIDDLE_Z + MARGIN
    private val middleH = viewH * MIDDLE_Z + MARGIN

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
        v.distance <= 0 || abs(v.x) * v.scale > viewW / 2 + PRINT_SIDE * v.scale * 0.75 ||
            abs(v.y) * v.scale > viewH / 2 + PRINT_SIDE * v.scale * 0.75
    }

    /** From where the print in [slot] takes the part [fill] of the screen, upright; the nearest of its repetitions. */
    fun inFrontOf(slot: WallSlot, aspect: Float, from: WallPose, fill: Double): WallPose {
        val v = view(slot, from)
        return WallPose(from.x + v.x, from.y + v.y, slot.z - distance(aspect, fill), -slot.tilt.toDouble())
    }

    /** From here width or height of a print, whatever meets the edge first, takes the part [fill] of the screen. */
    private fun distance(aspect: Float, fill: Double): Double {
        val (w, h) = printSize(aspect)
        return max(h / viewH, w / viewW) / fill
    }

    /** Long side of a print in its close-up, in short sides of the screen. */
    fun closeUpSide(aspect: Float): Double = PRINT_SIDE / distance(aspect, FILL_TO)

    /** How far a close-up rests above the middle, part of the height: room for the button below, as far as there is any. */
    fun lift(aspect: Float): Double {
        val height = printSize(aspect).second / distance(aspect, FILL_TO) / viewH
        return ((1 - height) / 2 - EDGE).coerceIn(0.0, MAX_LIFT)
    }

    /** A photo in a collage: its place on the wall and the size it has there. */
    class Inset(val place: WallSlot, val w: Double, val h: Double)

    /** Where [spot] is when the collage of [aspect] hangs in [slot]. */
    fun inset(slot: WallSlot, aspect: Float, spot: CollageSpot): Inset {
        val (w, h) = printSize(aspect)
        val border = 2 * PrintArt.BORDER * PRINT_SIDE
        val dx = (spot.x - 0.5) * (w - border)
        val dy = (spot.y - 0.5) * (h - border)
        val a = Math.toRadians(slot.tilt.toDouble())
        val place = WallSlot(
            slot.x + dx * cos(a) - dy * sin(a), slot.y + dx * sin(a) + dy * cos(a), slot.z, slot.tilt + spot.degrees, slot.periodX, slot.periodY
        )
        // A tile of a mosaic is tiny and has few pixels: there the view keeps its distance.
        val grow = max(1.0, MIN_INSET * PRINT_SIDE / max(spot.w * (w - border), spot.h * (h - border)))
        return Inset(place, spot.w * (w - border) * grow, spot.h * (h - border) * grow)
    }

    /** From where [inset] takes the part [fill] of the screen, upright. */
    fun inFrontOf(inset: Inset, from: WallPose, fill: Double): WallPose {
        val v = view(inset.place, from)
        return WallPose(from.x + v.x, from.y + v.y, inset.place.z - max(inset.h / viewH, inset.w / viewW) / fill, -inset.place.tilt.toDouble())
    }

    /** Places to be seen together, in the order of a short way past them; [x], [y]: their middle. */
    class Group(val slots: List<Int>, val x: Double, val y: Double)

    /**
     * Up to [count] places of the middle layer for which [isFree], close to each other: right in front
     * of the view [from] ([isHere]) or half around the wall, where it shows other prints.
     */
    fun group(from: WallPose, isHere: Boolean, count: Int, isFree: (Int) -> Boolean): Group {
        val isWide = viewW >= viewH
        val at = when {
            isHere -> from
            isWide -> from.copy(x = from.x + middleW / 2)
            else -> from.copy(y = from.y + middleH / 2)
        }
        // As far from the middle as the screen allows in each direction.
        fun off(v: WallView) = max(abs(v.x) / viewW, abs(v.y) / viewH)
        val rest = slots.indices.filter { abs(slots[it].z - MIDDLE_Z) < 0.2 && isFree(it) }
            .map { it to view(slots[it], at) }.sortedBy { off(it.second) }.take(count).toMutableList()
        if (rest.isEmpty()) return Group(emptyList(), at.x, at.y)
        val x = at.x + rest.minOf { it.second.x } / 2 + rest.maxOf { it.second.x } / 2
        val y = at.y + rest.minOf { it.second.y } / 2 + rest.maxOf { it.second.y } / 2
        // It begins where the view comes from and always goes on to the nearest.
        val way = mutableListOf(rest.minBy { if (isWide) it.second.x else it.second.y })
        rest.remove(way[0])
        while (rest.isNotEmpty()) {
            val last = way.last().second
            way += rest.minBy { hypot(it.second.x - last.x, it.second.y - last.y) }.also { rest.remove(it) }
        }
        return Group(way.map { it.first }, x, y)
    }

    companion object {
        /** Long side of a print. */
        const val PRINT_SIDE = 0.46

        /** What a close-up takes of the screen when the view arrives and when it leaves. */
        const val FILL_FROM = 0.87
        const val FILL_TO = 0.91

        /** The layer with the prints that get a close-up. */
        const val MIDDLE_Z = 1.65

        /** Depth and spacing of the layers, near to far. */
        private val LAYERS = listOf(1.0 to 0.98, MIDDLE_Z to 0.82, 2.5 to 0.86)
        private const val MARGIN = 1.12
        private const val JITTER = 0.17
        private const val MIN_INSET = 0.35
        private const val MAX_LIFT = 0.055

        /** Stays free above a close-up, part of the height. */
        private const val EDGE = 0.02

        fun printSize(aspect: Float): Pair<Double, Double> =
            if (aspect >= 1f) PRINT_SIDE to PRINT_SIDE / aspect else PRINT_SIDE * aspect to PRINT_SIDE

        /** [d] as the shortest way on a ring of length [period]. */
        fun wrap(d: Double, period: Double): Double = d - period * Math.round(d / period)
    }
}
