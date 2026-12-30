package de.optibooth.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colors as packed ARGB ints, without Android (JVM-testable). */
internal object ColorMath {

    /** Hue 0..6, saturation and lightness 0..1. */
    private fun hsl(color: Int): FloatArray {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2f
        val d = hi - lo
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val h = when (hi) {
            r -> ((g - b) / d + 6f) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        return floatArrayOf(h, d / (1f - abs(2f * l - 1f)), l)
    }

    private fun rgb(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(h % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return argb(channel(r), channel(g), channel(b))
    }

    fun lightness(color: Int): Float = hsl(color)[2]

    /** Lighter or darker by [by], a little paler the further it goes. */
    fun shifted(color: Int, by: Float): Int {
        val (h, s, l) = hsl(color)
        return rgb(h, s * (1f - abs(by) * 0.5f), (l + by).coerceIn(0.03f, 0.98f))
    }

    fun withLightness(color: Int, lightness: Float, saturation: Float): Int {
        val (h, s, _) = hsl(color)
        return rgb(h, s * saturation, lightness)
    }

    /** WCAG contrast 1..21. */
    fun contrast(a: Int, b: Int): Float {
        fun luminance(c: Int): Double {
            fun channel(shift: Int) = ((c shr shift and 0xFF) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
        val x = luminance(a)
        val y = luminance(b)
        return ((max(x, y) + 0.05) / (min(x, y) + 0.05)).toFloat()
    }
}
