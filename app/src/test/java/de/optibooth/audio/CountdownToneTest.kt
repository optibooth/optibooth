package de.optibooth.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CountdownToneTest {

    @Test
    fun aToneStartsAndEndsSilentlyAndDoesNotClip() {
        for (hz in listOf(CountdownTone.TICK_HZ, CountdownTone.LAST_HZ)) {
            val s = CountdownTone.samples(hz)
            assertTrue("a jump at the start or the end is heard as a click", abs(s.first().toInt()) < 50 && abs(s.last().toInt()) < 50)
            val peak = s.maxOf { abs(it.toInt()) }
            assertTrue("too quiet for a party or clipped: $peak", peak in 9_000..32_000)
        }
    }
}
