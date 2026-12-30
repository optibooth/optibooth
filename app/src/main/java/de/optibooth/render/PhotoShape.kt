package de.optibooth.render

import android.graphics.Matrix
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Outline of a photo inside its slot. Outlines are polygons, so that they can be tested without a device. */
enum class PhotoShape {
    RECT, CIRCLE, STAR, HEART, BALLOON, TREE
}

/** Outlines as x,y pairs in pixels of the canvas, before the rotation of the slot. */
internal object ShapeOutline {
    private const val ROUND_POINTS = 360

    /** Depth between the tips of a star: shallow, so that a couple fits in. */
    private const val STAR_WAIST = 0.64f
    private const val STAR_ROUNDING = 0.10f

    /** Three tiers and a trunk in the unit box. */
    private val TREE = floatArrayOf(
        0.50f, 0.00f, 0.68f, 0.20f, 0.61f, 0.20f, 0.79f, 0.42f, 0.70f, 0.42f, 0.90f, 0.66f, 0.80f, 0.66f,
        1.00f, 0.90f, 0.58f, 0.90f, 0.58f, 1.00f, 0.42f, 1.00f, 0.42f, 0.90f, 0.00f, 0.90f, 0.20f, 0.66f,
        0.10f, 0.66f, 0.30f, 0.42f, 0.21f, 0.42f, 0.39f, 0.20f, 0.32f, 0.20f
    )

    fun of(shape: PhotoShape, l: Float, t: Float, r: Float, b: Float, tiltDeg: Float = 0f): FloatArray {
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        return when (shape) {
            PhotoShape.RECT -> floatArrayOf(l, t, r, t, r, b, l, b)
            PhotoShape.CIRCLE -> FloatArray(ROUND_POINTS * 2) { i ->
                val a = 2.0 * PI * (i / 2) / ROUND_POINTS
                if (i % 2 == 0) cx + (r - l) / 2f * cos(a).toFloat() else cy + (b - t) / 2f * sin(a).toFloat()
            }
            PhotoShape.STAR -> star(cx, cy, (r - l) / 2f, tiltDeg)
            PhotoShape.HEART -> tilted(heart(l, t, r - l, b - t), cx, cy, tiltDeg)
            PhotoShape.TREE -> FloatArray(TREE.size) { i -> if (i % 2 == 0) l + TREE[i] * (r - l) else t + TREE[i] * (b - t) }
            PhotoShape.BALLOON -> balloon(cx, cy, (r - l) / 2f, (b - t) / 2f)
        }
    }

    private fun heart(l: Float, t: Float, w: Float, h: Float): FloatArray {
        val n = ROUND_POINTS
        // The curve runs from 11.97 above its origin to 17 below, 16 to each side.
        val top = 11.97f
        val height = top + 17f
        return FloatArray(n * 2) { i ->
            val a = 2.0 * PI * (i / 2) / n
            if (i % 2 == 0) l + w * ((16.0 * sin(a).pow(3)).toFloat() + 16f) / 32f
            else t + h * (top - (13.0 * cos(a) - 5.0 * cos(2 * a) - 2.0 * cos(3 * a) - cos(4 * a)).toFloat()) / height
        }
    }

    private fun tilted(poly: FloatArray, cx: Float, cy: Float, deg: Float): FloatArray {
        val c = cos(Math.toRadians(deg.toDouble())).toFloat()
        val s = sin(Math.toRadians(deg.toDouble())).toFloat()
        return FloatArray(poly.size) { i ->
            val dx = poly[i / 2 * 2] - cx
            val dy = poly[i / 2 * 2 + 1] - cy
            if (i % 2 == 0) cx + dx * c - dy * s else cy + dx * s + dy * c
        }
    }

    /** The part of [poly] inside a rectangle (Sutherland-Hodgman). */
    fun clip(poly: FloatArray, l: Float, t: Float, r: Float, b: Float): FloatArray =
        clipEdge(clipEdge(clipEdge(clipEdge(poly, 0, l, 1f), 0, r, -1f), 1, t, 1f), 1, b, -1f)

    /** Keeps what lies on the [side] (1 = above, -1 = below) of [limit] on [axis] (0 = x, 1 = y). */
    private fun clipEdge(poly: FloatArray, axis: Int, limit: Float, side: Float): FloatArray {
        val out = ArrayList<Float>(poly.size + 8)
        val n = poly.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            val a = (poly[2 * i + axis] - limit) * side
            val b = (poly[2 * j + axis] - limit) * side
            if (a >= 0) { out += poly[2 * i]; out += poly[2 * i + 1] }
            if ((a >= 0) != (b >= 0)) {
                val k = a / (a - b)
                out += poly[2 * i] + (poly[2 * j] - poly[2 * i]) * k
                out += poly[2 * i + 1] + (poly[2 * j + 1] - poly[2 * i + 1]) * k
            }
        }
        return out.toFloatArray()
    }

    fun area(poly: FloatArray): Float {
        var sum = 0.0
        val n = poly.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += poly[2 * i].toDouble() * poly[2 * j + 1] - poly[2 * j].toDouble() * poly[2 * i + 1]
        }
        return kotlin.math.abs(sum / 2).toFloat()
    }

    private fun star(cx: Float, cy: Float, radius: Float, tiltDeg: Float): FloatArray {
        val corners = Array(10) { i ->
            val a = Math.toRadians(-90.0 + tiltDeg + i * 36.0)
            val q = if (i % 2 == 0) radius else radius * STAR_WAIST
            floatArrayOf(cx + q * cos(a).toFloat(), cy + q * sin(a).toFloat())
        }
        return rounded(corners, radius * STAR_ROUNDING)
    }

    private fun rounded(corners: Array<FloatArray>, radius: Float): FloatArray {
        val out = ArrayList<Float>()
        val n = corners.size
        for (i in 0 until n) {
            val p = corners[i]
            val before = towards(p, corners[(i + n - 1) % n], radius)
            val after = towards(p, corners[(i + 1) % n], radius)
            for (k in 0..8) {
                val t = k / 8f
                out += (1 - t) * (1 - t) * before[0] + 2 * (1 - t) * t * p[0] + t * t * after[0]
                out += (1 - t) * (1 - t) * before[1] + 2 * (1 - t) * t * p[1] + t * t * after[1]
            }
        }
        return out.toFloatArray()
    }

    private fun towards(from: FloatArray, to: FloatArray, distance: Float): FloatArray {
        val len = hypot(to[0] - from[0], to[1] - from[1])
        val k = (distance / len).coerceAtMost(0.5f)
        return floatArrayOf(from[0] + (to[0] - from[0]) * k, from[1] + (to[1] - from[1]) * k)
    }

    private fun balloon(cx: Float, cy: Float, a: Float, b: Float): FloatArray {
        // Four curves around: left shoulder, right shoulder, right flank, left flank.
        val curves = arrayOf(
            floatArrayOf(-1f, -0.12f, -1f, -0.72f, -0.56f, -1f, 0f, -1f),
            floatArrayOf(0f, -1f, 0.56f, -1f, 1f, -0.72f, 1f, -0.12f),
            floatArrayOf(1f, -0.12f, 1f, 0.45f, 0.42f, 0.93f, 0f, 1f),
            floatArrayOf(0f, 1f, -0.42f, 0.93f, -1f, 0.45f, -1f, -0.12f)
        )
        val steps = 60
        val out = FloatArray(curves.size * steps * 2)
        curves.forEachIndexed { c, p ->
            for (i in 0 until steps) {
                val t = i / steps.toFloat()
                val u = 1 - t
                val k = c * steps + i
                out[2 * k] = cx + a * (u * u * u * p[0] + 3 * u * u * t * p[2] + 3 * u * t * t * p[4] + t * t * t * p[6])
                out[2 * k + 1] = cy + b * (u * u * u * p[1] + 3 * u * u * t * p[3] + 3 * u * t * t * p[5] + t * t * t * p[7])
            }
        }
        return out
    }

    /** Even-odd point-in-polygon. */
    fun contains(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = poly.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = poly[2 * i + 1]
            val yj = poly[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (poly[2 * j] - poly[2 * i]) * (y - yi) / (yj - yi) + poly[2 * i]) inside = !inside
            j = i
        }
        return inside
    }

    fun path(poly: FloatArray): Path = Path().apply {
        for (i in 0 until poly.size / 2) if (i == 0) moveTo(poly[0], poly[1]) else lineTo(poly[2 * i], poly[2 * i + 1])
        close()
    }
}

/** Outline of the photo in this slot, not rotated. */
internal fun OverlayRenderer.SlotRect.outline(): FloatArray {
    val m = mosaic ?: return ShapeOutline.of(shape, left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), tilt)
    val whole = ShapeOutline.of(shape, m[0].toFloat(), m[1].toFloat(), m[2].toFloat(), m[3].toFloat())
    return ShapeOutline.clip(whole, left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
}

/**
 * The slot that stands for photo [shot]. A mosaic repeats photos: the most complete tile counts, among equal
 * ones the most central, so that a camera moving from photo to photo stays calm.
 */
internal fun List<OverlayRenderer.SlotRect>.mainSlot(shot: Int): OverlayRenderer.SlotRect? {
    val own = filter { it.shotIndex == shot }
    if (own.size <= 1) return own.firstOrNull()
    val cx = (minOf { it.left } + maxOf { it.right }) / 2f
    val cy = (minOf { it.top } + maxOf { it.bottom }) / 2f
    val areas = own.associateWith { ShapeOutline.area(it.outline()) }
    val largest = areas.values.max()
    return own.filter { areas.getValue(it) >= largest * 0.95f }.minBy { hypot((it.left + it.right) / 2f - cx, (it.top + it.bottom) / 2f - cy) }
}

/** The photo (or with [card] its card) as it lies on the canvas. */
internal fun OverlayRenderer.SlotRect.area(card: Boolean = false): Path {
    val path = if (card && isCard) cardBounds().let { ShapeOutline.path(ShapeOutline.of(PhotoShape.RECT, it[0], it[1], it[2], it[3])) } else ShapeOutline.path(outline())
    if (rotationDeg != 0f) path.transform(Matrix().apply { setRotate(rotationDeg, (left + right) / 2f, (top + bottom) / 2f) })
    return path
}
