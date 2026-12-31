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

    private fun gustAt(mood: AttractMood): Long = (PRINTS - 1) * spacingMs(mood) + FALL_MS.toLong() + REST_MS

    fun roundMs(mood: AttractMood): Long = gustAt(mood) + PRINTS * GUST_STEP_MS + GUST_MS.toLong()

    /** Index of the print that lies on top after [ms] of a round. */
    fun top(ms: Long, mood: AttractMood): Int = (ms / spacingMs(mood)).toInt().coerceIn(0, PRINTS - 1)

    /** Print [i] after [ms] of round [round] on a screen of [viewW] x [viewH]; null: not in the air, not on the pile. */
    fun pose(i: Int, ms: Long, round: Int, mood: AttractMood, viewW: Double, viewH: Double): RainPose? {
        val since = ms - i * spacingMs(mood)
        if (since < 0) return null
        val n = i + round * PRINTS
        // Evenly spread without a pattern (R2 sequence).
        val landX = (frac(0.5 + n * 0.7548776662) - 0.5) * viewW * 0.62
        val landY = (frac(0.5 + n * 0.5698402910) - 0.5) * viewH * 0.26
        val side = if (n % 2 == 0) 1 else -1
        val landAngle = side * (3.0 + 11.0 * frac(n * 0.6180339887))
        // The upper prints go first.
        val gust = ((ms - gustAt(mood) - (PRINTS - 1 - i) * GUST_STEP_MS) / GUST_MS).coerceIn(0.0, 1.0)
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
