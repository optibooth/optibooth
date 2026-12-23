package de.optibooth.camera

/** Where the camera focuses: center and size, normalized to the unmirrored camera image (0..1, origin top left). */
data class FocusArea(val x: Float, val y: Float, val width: Float, val height: Float) {
    companion object {
        /** Side of an area of which only the center is known, as a share of the image height. */
        private const val POINT_SIZE = 0.12f

        fun at(x: Float, y: Float) = FocusArea(x, y, POINT_SIZE * 2f / 3f, POINT_SIZE)
    }
}

/**
 * Autofocus of one shot: [locked] null = focusing, true/false = result. [areas] is empty if the
 * camera does not tell where it focuses.
 */
data class AfUpdate(val locked: Boolean?, val areas: List<FocusArea> = emptyList())
