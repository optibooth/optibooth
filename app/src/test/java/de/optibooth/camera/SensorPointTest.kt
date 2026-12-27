package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorPointTest {

    /** Turns a sensor picture clockwise until it stands upright. */
    private fun upright(sensor: Pair<Float, Float>, degrees: Int): Pair<Float, Float> =
        (0 until degrees / 90).fold(sensor) { (x, y), _ -> 1f - y to x }

    @Test
    fun aTapIsMeasuredWhereItWasMade() {
        val tap = 0.2f to 0.7f
        for (degrees in listOf(0, 90, 180, 270)) {
            val back = upright(SensorPoint.of(tap.first, tap.second, degrees), degrees)
            assertEquals("$degrees°: x", tap.first, back.first, 1e-6f)
            assertEquals("$degrees°: y", tap.second, back.second, 1e-6f)
        }
    }
}
