package de.optibooth.ui.attract

import de.optibooth.settings.AttractMood
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** Pose of a falling print: offset from the middle in short sides of the screen, degrees. */
internal class RainPose(val x: Double, val y: Double, val angle: Double, val scale: Double)

/** Prints that sail down onto a pile until a gust blows them away; a function of time only. Unit-tested. */
internal object RainMotion {
    /** Prints of one round. */
    const val PRINTS = 9

    /** Long side of a print. */
    const val PRINT_SIDE = 0.62

    private const val FALL_MS = 1_500.0
    private const val REST_MS = 2_200L
    private const val GUST_MS = 1_000.0
    private const val GUST_STEP_MS = 70L

    fun spacingMs(mood: AttractMood): Long = if (mood == AttractMood.PARTY) 1_000L else 1_900L

    /** From the start of the last print to the gust, and from there to an empty screen. */
    const val PILE_MS = 1_500L + REST_MS
    const val CLEAR_MS = PRINTS * GUST_STEP_MS + 1_000L

    /** A whole round if every print is loaded in time. */
    fun roundMs(mood: AttractMood): Long = (PRINTS - 1) * spacingMs(mood) + PILE_MS + CLEAR_MS

    /**
     * Print [i] of round [round], [since] ms after it started to fall and [gustSince] ms after the
     * gust began (negative: not yet), on a screen of [viewW] x [viewH]; null: not in sight.
     */
    fun pose(i: Int, since: Long, gustSince: Long, round: Int, viewW: Double, viewH: Double): RainPose? {
        if (since < 0) return null
        val n = i + round * PRINTS
        // Evenly spread without a pattern (R2 sequence).
        val landX = (frac(0.5 + n * 0.7548776662) - 0.5) * viewW * 0.62
        val landY = (frac(0.5 + n * 0.5698402910) - 0.5) * viewH * 0.24 - viewH * 0.01
        val side = if (n % 2 == 0) 1 else -1
        val landAngle = side * (3.0 + 11.0 * frac(n * 0.6180339887))
        // The upper prints go first.
        val gust = ((gustSince - (PRINTS - 1 - i) * GUST_STEP_MS) / GUST_MS).coerceIn(0.0, 1.0)
        if (gust >= 1.0) return null
        val p = (since / FALL_MS).coerceIn(0.0, 1.0)
        val left = (1 - p).pow(2.4)
        val away = gust.pow(2.2)
        return RainPose(
            x = landX + side * sin(p * 2 * PI) * 0.13 * (1 - p) + away * (viewW + PRINT_SIDE * 1.6),
            y = landY - left * (viewH / 2 + PRINT_SIDE + viewH * 0.13) - away * viewH * 0.35,
            angle = landAngle + side * left * 38 + sin(p * 3 * PI) * 9 * (1 - p) + away * 70,
            scale = 1 + left * 0.35
        )
    }

    private fun frac(v: Double) = v - kotlin.math.floor(v)
}
