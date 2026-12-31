package de.optibooth.ui.attract

import androidx.compose.runtime.Immutable
import de.optibooth.render.ColorMath
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Three opaque colors (ARGB) that set the mood of a photo, most important first. Unit-tested. */
@Immutable
internal data class PhotoColors(val first: Int, val second: Int, val third: Int) {
    companion object {
        /** Champagne, rose and night blue: before any photo is there. */
        val DEFAULT = PhotoColors(0xFFB98A4A.toInt(), 0xFF8A4B5E.toInt(), 0xFF2F4A72.toInt())

        private const val BINS = 12
        private const val MIN_SHARE = 0.04f

        /** The hues with the most vivid area. Gray pictures get [DEFAULT]; too few hues are filled with neighbors. */
        fun of(pixels: IntArray): PhotoColors {
            val weight = FloatArray(BINS)
            val sum = Array(BINS) { FloatArray(3) }
            for (c in pixels) {
                val r = (c shr 16 and 0xFF) / 255f
                val g = (c shr 8 and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val hi = max(r, max(g, b))
                val chroma = hi - min(r, min(g, b))
                if (chroma < 0.08f) continue
                val hue = when (hi) {
                    r -> ((g - b) / chroma + 6f) % 6f
                    g -> (b - r) / chroma + 2f
                    else -> (r - g) / chroma + 4f
                }
                val bin = (hue * BINS / 6f).toInt().coerceIn(0, BINS - 1)
                val w = chroma * hi
                weight[bin] += w
                sum[bin][0] += r * w
                sum[bin][1] += g * w
                sum[bin][2] += b * w
            }
            val total = weight.sum()
            if (total < pixels.size * 0.01f) return DEFAULT
            val picked = mutableListOf<Int>()
            for (bin in weight.indices.sortedByDescending { weight[it] }) {
                if (weight[bin] < total * MIN_SHARE) break
                if (picked.all { distance(it, bin) >= 2 }) picked += bin
            }
            val colors = picked.take(3).map { bin ->
                val (r, g, b) = sum[bin].map { (it / weight[bin] * 255f).toInt().coerceIn(0, 255) }
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            return PhotoColors(
                colors[0],
                colors.getOrElse(1) { ColorMath.shifted(colors[0], 0.14f) },
                colors.getOrElse(2) { ColorMath.shifted(colors[0], -0.18f) }
            )
        }

        private fun distance(a: Int, b: Int): Int = abs(a - b).let { min(it, BINS - it) }
    }
}
