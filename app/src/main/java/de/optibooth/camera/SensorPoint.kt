package de.optibooth.camera

/** From the upright picture (not mirrored) to the sensor; both normalized, 0..1 from the top left. */
internal object SensorPoint {
    /** [rotationDegrees]: how far the sensor picture has to be turned clockwise to stand upright. */
    fun of(x: Float, y: Float, rotationDegrees: Int): Pair<Float, Float> = when (rotationDegrees) {
        90 -> y to 1f - x
        180 -> 1f - x to 1f - y
        270 -> 1f - y to x
        else -> x to y
    }
}
