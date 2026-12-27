package de.optibooth.camera

/**
 * How many pictures a second the live view asks for. Left to itself a camera exposes longer in a dim room
 * and drops to 15 or even 10: whoever poses sees themselves late. The camera then has to amplify more.
 */
internal object LiveViewRate {
    private const val SMOOTH = 30
    /** Below this a movement visibly lags. A little less than 30 leaves the camera more light. */
    private const val STILL_FLUENT = 24

    /** null: nothing suitable offered, the camera decides. */
    fun choose(offered: Collection<IntRange>): IntRange? =
        offered.filter { it.last == SMOOTH && it.first >= STILL_FLUENT }.minByOrNull { it.first }

    /** Some cameras never go below 30: no use waiting for more light there. */
    fun allowsLongerExposure(offered: Collection<IntRange>): Boolean = offered.any { it.last >= SMOOTH && it.first < STILL_FLUENT }

    /** The exposure is as long as [rate] allows: the camera would probably like more light. */
    fun isLimiting(exposureNs: Long, rate: IntRange): Boolean = exposureNs >= longestNs(rate) * 9 / 10

    fun fits(exposureNs: Long, rate: IntRange): Boolean = exposureNs <= longestNs(rate)

    private fun longestNs(rate: IntRange) = 1_000_000_000L / rate.first
}

/** Exposure of the live view and for how many frames it has not changed. */
internal data class LiveExposure(val timeNs: Long, val steadyFrames: Int) {
    companion object {
        const val STEADY = 3

        fun next(before: LiveExposure?, timeNs: Long): LiveExposure {
            val same = before != null && kotlin.math.abs(timeNs - before.timeNs) <= before.timeNs / 50
            return LiveExposure(timeNs, if (same) before.steadyFrames + 1 else 1)
        }
    }
}
