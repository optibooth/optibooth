package de.optibooth.ui.powersave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSaverControllerTest {

    private class FakeClock(var now: Long = 0L) {
        fun advance(ms: Long) { now += ms }
        operator fun invoke(): Long = now
    }

    @Test
    fun startsAwakeAndDisabled() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        assertEquals(PowerSaveState.AWAKE, c.state.value)
        assertFalse(c.isEnabled)
        assertFalse(c.isBlackout)
    }

    @Test
    fun tickWithoutEnabledNeverTransitionsToBlackout() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        clock.advance(1_000_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)
    }

    @Test
    fun tickBeforeIdleStaysAwakeAndThenBlacksOut() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)

        clock.advance(5_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)

        clock.advance(5_000L)
        c.tick()
        assertEquals(PowerSaveState.BLACKOUT, c.state.value)
        assertTrue(c.isBlackout)
        assertEquals(0L, c.remainingMs())
    }

    @Test
    fun interactionResetsCountdown() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)

        clock.advance(8_000L)
        c.onInteraction()
        clock.advance(5_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)

        clock.advance(6_000L)
        c.tick()
        assertEquals(PowerSaveState.BLACKOUT, c.state.value)
    }

    @Test
    fun interactionDuringBlackoutWakesImmediately() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 1_000L)
        clock.advance(2_000L)
        c.tick()
        assertTrue(c.isBlackout)

        c.onInteraction()
        assertEquals(PowerSaveState.AWAKE, c.state.value)
    }

    @Test
    fun disablingWhileBlackoutForcesWake() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 1_000L)
        clock.advance(2_000L)
        c.tick()
        assertTrue(c.isBlackout)

        c.configure(enabled = false, idleMs = 1_000L)
        assertEquals(PowerSaveState.AWAKE, c.state.value)
        assertFalse(c.isEnabled)
    }

    @Test
    fun remainingMsCountsDownWhileAwake() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)
        assertEquals(10_000L, c.remainingMs())
        clock.advance(3_000L)
        assertEquals(7_000L, c.remainingMs())
        clock.advance(10_000L)
        assertEquals(0L, c.remainingMs())
    }

    @Test
    fun idleMsIsClampedToMinimum() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10L)
        clock.advance(500L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)

        clock.advance(600L)
        c.tick()
        assertEquals(PowerSaveState.BLACKOUT, c.state.value)
    }

    @Test
    fun forceBlackoutRequiresEnabled() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.forceBlackout()
        assertEquals(PowerSaveState.AWAKE, c.state.value)

        c.configure(enabled = true, idleMs = 60_000L)
        c.forceBlackout()
        assertEquals(PowerSaveState.BLACKOUT, c.state.value)
    }

    @Test
    fun reconfigureResetsIdleCountdown() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)
        clock.advance(9_000L)
        c.configure(enabled = true, idleMs = 10_000L)
        clock.advance(5_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)
    }

    @Test
    fun holdPreventsBlackoutDuringCaptureSession() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)

        c.setHold(true)
        clock.advance(120_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)
        assertEquals(Long.MAX_VALUE, c.remainingMs())
        c.forceBlackout()
        assertEquals(PowerSaveState.AWAKE, c.state.value)
    }

    @Test
    fun releasingHoldStartsFreshIdleWindow() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)
        clock.advance(9_000L)
        c.setHold(true)
        clock.advance(60_000L)
        c.setHold(false)

        clock.advance(9_000L)
        c.tick()
        assertEquals(PowerSaveState.AWAKE, c.state.value)

        clock.advance(1_000L)
        c.tick()
        assertEquals(PowerSaveState.BLACKOUT, c.state.value)
    }

    @Test
    fun holdWakesAnActiveBlackout() {
        val clock = FakeClock()
        val c = PowerSaverController { clock() }
        c.configure(enabled = true, idleMs = 10_000L)
        clock.advance(10_000L)
        c.tick()
        assertTrue(c.isBlackout)

        c.setHold(true)
        assertFalse(c.isBlackout)
        assertTrue(c.isHeld)
    }
}
