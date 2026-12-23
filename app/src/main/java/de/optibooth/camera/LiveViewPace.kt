package de.optibooth.camera

/**
 * Notices when the live image stands still and what the session was doing meanwhile, so that a
 * "it lags now and then" can be read from the log and the diagnostics panel.
 */
internal class LiveViewPace(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    class Stall(val ms: Long, val during: String, val atWallClockMs: Long)

    private var lastFrameAt: Long? = null
    private val steps = LinkedHashSet<String>()
    private val recent = ArrayDeque<Stall>()

    /** The session does something other than fetching frames until the next [frame]. */
    fun during(step: String) {
        steps += step
    }

    /** A frame is on its way to the screen. @return the stall that ended with it, if it was a visible one. */
    fun frame(wallClockMs: Long = System.currentTimeMillis()): Stall? {
        val now = nowMs()
        val gap = lastFrameAt?.let { now - it } ?: 0
        val during = steps.joinToString("+").ifEmpty { "waiting for the frame" }
        val expected = PHOTO in steps // the body sends no live view while it takes and transfers a photo
        lastFrameAt = now
        steps.clear()
        if (gap < VISIBLE_MS || expected) return null
        return Stall(gap, during, wallClockMs).also {
            recent += it
            if (recent.size > KEEP) recent.removeFirst()
        }
    }

    /** The live view was switched off on purpose. */
    fun pause() {
        lastFrameAt = null
        steps.clear()
    }

    val stalls: List<Stall> get() = recent.toList()

    companion object {
        const val PHOTO = "photo"

        /** Five missing frames: people notice. */
        const val VISIBLE_MS = 200L
        private const val KEEP = 8
    }
}
