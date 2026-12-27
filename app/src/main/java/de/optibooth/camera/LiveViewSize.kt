package de.optibooth.camera

import de.optibooth.settings.LiveViewQuality

/**
 * Size of the live view of a built-in camera (4:3 like the photo). It fills the screen, so it starts
 * large; a device that cannot keep up gets a smaller one, see [isTooSlow].
 */
internal object LiveViewSize {
    /** Smallest first; every step has a bit more than half the pixels of the next. */
    private val STEPS = listOf(640 to 480, 960 to 720, 1280 to 960, 1440 to 1080, 1920 to 1440)

    /** Frames until the speed is judged; the first ones include the start of the camera. */
    const val SAMPLE_FRAMES = 60

    /** Leaves room for 20 frames a second. Only the work of the app counts: in the dark the camera itself gets slower. */
    private const val MAX_FRAME_MS = 45L

    /** [stepsDown]: how often this device was too slow so far. */
    fun of(quality: LiveViewQuality, stepsDown: Int): Pair<Int, Int> {
        val wanted = when (quality) {
            LiveViewQuality.LOW -> 0
            LiveViewQuality.MEDIUM -> 3
            LiveViewQuality.FULL -> 4
        }
        return STEPS[(wanted - stepsDown).coerceAtLeast(0)]
    }

    fun canStepDown(quality: LiveViewQuality, stepsDown: Int): Boolean = of(quality, stepsDown) != STEPS.first()

    fun isTooSlow(totalMs: Long, frames: Int): Boolean = frames > 0 && totalMs / frames > MAX_FRAME_MS
}
