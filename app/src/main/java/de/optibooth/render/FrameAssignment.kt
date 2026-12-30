package de.optibooth.render

import de.optibooth.render.frame.FrameStore

/**
 * Per-photo frame assignment for collages with a frame pool. Deterministic for a seed, so the
 * live/intermediate previews, the editor preview, the final render and a later re-edit (seed is
 * persisted in the recipe) all show the same frame on the same photo.
 */
object FrameAssignment {

    /** Seed derived from the first photo (identical for preview, final render and recipe). */
    fun seedFor(firstShotBytes: ByteArray): Long = ImageMath.fingerprint(firstShotBytes)

    fun assign(shotCount: Int, defaultFrameId: String, framePool: Collection<String>, seed: Long): List<String> {
        if (shotCount <= 0) return emptyList()
        val pool = framePool.filter { it.isNotBlank() }.distinct().sorted()
        if (pool.isEmpty()) return List(shotCount) { defaultFrameId }
        if (pool.size == 1) return List(shotCount) { pool.first() }
        val rnd = java.util.Random(seed)
        val out = ArrayList<String>(shotCount)
        val cycle = pool.toMutableList()
        while (out.size < shotCount) {
            java.util.Collections.shuffle(cycle, rnd)
            // no identical neighbours across cycle boundaries
            if (out.isNotEmpty() && cycle.first() == out.last()) java.util.Collections.swap(cycle, 0, cycle.size - 1)
            for (f in cycle) {
                if (out.size == shotCount) break
                out += f
            }
        }
        return out
    }

    /**
     * Frames for [shotCount] photos: [fixed] per photo when given (missing entries fall back to
     * [defaultFrameId]), otherwise the seeded pool assignment of [assign].
     */
    fun resolve(shotCount: Int, defaultFrameId: String, framePool: Collection<String>, seed: Long, fixed: List<String>?): List<String> =
        if (fixed != null) List(shotCount) { fixed.getOrNull(it) ?: defaultFrameId } else assign(shotCount, defaultFrameId, framePool, seed)

    /** A concrete frame id: the random pseudo option resolves to no frame outside of a capture. */
    fun fixed(frameId: String): String = if (frameId == FrameStore.RANDOM_FRAME_ID || frameId.isBlank()) "none" else frameId
}
