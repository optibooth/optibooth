package de.optibooth.usb

import de.optibooth.usb.UsbPermissionGate.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPermissionGateTest {

    private var now = 1_000L
    private val gate = UsbPermissionGate(clock = { now }, baseTimeoutMs = 30_000, maxTimeoutMs = 120_000)

    @Test
    fun requestIsPendingUntilItsResultArrives() {
        assertEquals(Decision.REQUEST, gate.decide())
        now += 29_999
        assertEquals("no second dialog while the first is open", Decision.PENDING, gate.decide())
        gate.onResult(granted = true)
        assertFalse(gate.isPending)
        assertEquals(Decision.REQUEST, gate.decide())
    }

    @Test
    fun lostResultTimesOutSoTheBoothIsNotStuckConnecting() {
        gate.decide()
        now += 30_000
        assertEquals(Decision.REQUEST_AFTER_TIMEOUT, gate.decide())
    }

    @Test
    fun repeatedTimeoutsBackOffUpToTheCap() {
        gate.decide()
        now += 30_000
        assertEquals(Decision.REQUEST_AFTER_TIMEOUT, gate.decide())
        now += 59_999
        assertEquals("second request waits twice as long", Decision.PENDING, gate.decide())
        now += 1
        assertEquals(Decision.REQUEST_AFTER_TIMEOUT, gate.decide())
        assertEquals(120_000, gate.currentTimeoutMs())
        now += 120_000
        assertEquals(Decision.REQUEST_AFTER_TIMEOUT, gate.decide())
        assertEquals("capped", 120_000, gate.currentTimeoutMs())
    }

    @Test
    fun denialIsFinalForAutomaticAttempts() {
        gate.decide()
        gate.onResult(granted = false)
        now += 3_600_000
        assertEquals(Decision.DENIED, gate.decide())
        assertTrue(gate.isDenied)
    }

    @Test
    fun userActionResetsDenialPendingRequestAndBackoff() {
        gate.decide()
        now += 30_000
        gate.decide() // timeout → backoff 60 s
        gate.onUserInitiated()
        assertEquals(Decision.REQUEST, gate.decide())
        assertEquals(30_000, gate.currentTimeoutMs())

        gate.onResult(granted = false)
        gate.onUserInitiated()
        assertEquals(Decision.REQUEST, gate.decide())
    }

    @Test
    fun freshPlugInAllowsOneNewPrompt() {
        gate.decide()
        gate.onResult(granted = false)
        gate.onAttached()
        assertEquals(Decision.REQUEST, gate.decide())
    }

    @Test
    fun unregisterDropsAPendingRequest() {
        gate.decide()
        gate.onUnregistered()
        assertEquals(Decision.REQUEST, gate.decide())
    }
}
