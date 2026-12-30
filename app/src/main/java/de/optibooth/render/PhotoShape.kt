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
    RECT, CIRCLE, STAR, HEART, BALLOON
}

/** Outlines as x,y pairs in pixels of the canvas, before the rotation of the slot. */
internal object ShapeOutline {
    private const val ROUND_POINTS = 360

    /** Depth between the tips of a star: shallow, so that a couple fits in. */
    private const val STAR_WAIST = 0.64f
    private const val STAR_ROUNDING = 0.10f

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
internal fun OverlayRenderer.SlotRect.outline(): FloatArray =
    ShapeOutline.of(shape, left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), tilt)

/** The photo (or with [card] its card) as it lies on the canvas. */
internal fun OverlayRenderer.SlotRect.area(card: Boolean = false): Path {
    val path = if (card && isCard) cardBounds().let { ShapeOutline.path(ShapeOutline.of(PhotoShape.RECT, it[0], it[1], it[2], it[3])) } else ShapeOutline.path(outline())
    if (rotationDeg != 0f) path.transform(Matrix().apply { setRotate(rotationDeg, (left + right) / 2f, (top + bottom) / 2f) })
    return path
}
