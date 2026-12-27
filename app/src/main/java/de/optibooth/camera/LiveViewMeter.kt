package de.optibooth.camera

/** What the live view really achieves, for the log and the shared diagnostics. One thread adds frames. */
internal class LiveViewMeter {
    data class Result(val framesPerSecond: Double, val delayMs: Long?)

    @Volatile
    var latest: Result? = null
        private set

    private var firstAt = 0L
    private var delaySum = 0L
    private var delays = 0
    private var frames = 0

    /**
     * [takenAt]: when the exposure began, by the camera's clock; [now]: when the frame is ready to be shown.
     * Both in ns. The delay is only known if both clocks are the same. True: [latest] is new.
     */
    fun add(takenAt: Long, now: Long): Boolean {
        if (frames == 0) firstAt = takenAt
        frames++
        (now - takenAt).takeIf { it in 0..MAX_DELAY_NS }?.let { delaySum += it; delays++ }
        if (frames < WINDOW) return false
        val seconds = (takenAt - firstAt) / 1e9
        latest = if (seconds > 0) Result((frames - 1) / seconds, if (delays == frames) delaySum / delays / 1_000_000 else null) else null
        frames = 0
        delaySum = 0
        delays = 0
        return latest != null
    }

    companion object {
        const val WINDOW = 60
        private const val MAX_DELAY_NS = 2_000_000_000L
    }
}
