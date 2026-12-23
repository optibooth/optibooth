package de.optibooth.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where the camera focuses: center and size, normalized to the unmirrored camera image (0..1, origin top left). */
data class FocusArea(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    /** The camera reports this area as in focus. */
    val sharp: Boolean = false
) {
    companion object {
        /** Side of an area of which only the center is known, as a share of the image height. */
        private const val POINT_SIZE = 0.12f

        fun at(x: Float, y: Float) = FocusArea(x, y, POINT_SIZE * 2f / 3f, POINT_SIZE)

        /** Smallest area around all [areas]; null if there are none. */
        fun around(areas: List<FocusArea>): FocusArea? {
            if (areas.size <= 1) return areas.firstOrNull()
            val left = areas.minOf { it.x - it.width / 2f }
            val right = areas.maxOf { it.x + it.width / 2f }
            val top = areas.minOf { it.y - it.height / 2f }
            val bottom = areas.maxOf { it.y + it.height / 2f }
            return FocusArea((left + right) / 2f, (top + bottom) / 2f, right - left, bottom - top, areas.all { it.sharp })
        }
    }
}

/** Faces of a camera that does not recognize any. */
internal val NO_FACES: StateFlow<List<FocusArea>> = MutableStateFlow(emptyList())

/**
 * Autofocus of one shot: [locked] null = focusing, true/false = result. [areas] is empty if the
 * camera does not tell where it focuses.
 */
data class AfUpdate(val locked: Boolean?, val areas: List<FocusArea> = emptyList())
