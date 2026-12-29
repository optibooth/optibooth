package de.optibooth.share

import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.WifiSecurity
import de.optibooth.core.DispatcherProvider
import de.optibooth.ui.GuestWifiController
import de.optibooth.ui.GuestWifiUiState
import de.optibooth.ui.SubState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GuestWifiTest {

    @Test
    fun qrPayloadFollowsTheWifiSchemeAndEscapesSpecialCharacters() {
        val creds = GuestWifiCredentials("Party;Booth", "pa:ss\\w\"rd,1", WifiSecurity.WPA)
        assertEquals("WIFI:T:WPA;S:Party\\;Booth;P:pa\\:ss\\\\w\\\"rd\\,1;;", creds.toQrPayload())
        assertEquals("WIFI:T:SAE;S:X;P:12345678;;", GuestWifiCredentials("X", "12345678", WifiSecurity.WPA3).toQrPayload())
        assertEquals("WIFI:T:nopass;S:Open Net;;", GuestWifiCredentials("Open Net", "ignored", WifiSecurity.OPEN).toQrPayload())
    }

    @Test
    fun passwordRulesMatchWpa() {
        assertFalse(GuestWifiCredentials.isValidPassword("1234567", WifiSecurity.WPA))
        assertTrue(GuestWifiCredentials.isValidPassword("12345678", WifiSecurity.WPA))
        assertFalse(GuestWifiCredentials.isValidPassword("x".repeat(64), WifiSecurity.WPA))
        assertTrue(GuestWifiCredentials.isValidPassword("", WifiSecurity.OPEN))
    }

    @Test
    fun manualCredentialsOnlyWhenComplete() {
        val base = OptiboothSettings(guestWifiMode = GuestWifiMode.MANUAL, guestWifiSsid = " Booth ", guestWifiPassword = "secret123")
        assertEquals(GuestWifiCredentials("Booth", "secret123", WifiSecurity.WPA), GuestWifiCredentials.fromManualSettings(base))
        assertNull(GuestWifiCredentials.fromManualSettings(base.copy(guestWifiSsid = "  ")))
        assertNull(GuestWifiCredentials.fromManualSettings(base.copy(guestWifiPassword = "short")))
        assertNull(GuestWifiCredentials.fromManualSettings(base.copy(guestWifiMode = GuestWifiMode.OFF)))
        assertNull("SSID > 32 bytes", GuestWifiCredentials.fromManualSettings(base.copy(guestWifiSsid = "ä".repeat(17))))
    }

    private class FakeHotspot : GuestHotspot {
        override val state = MutableStateFlow<AppHotspotState>(AppHotspotState.Off)
        var starts = 0
        override var isSupported = true
        var onStart: () -> AppHotspotState = { AppHotspotState.Starting }
        override fun start() { starts++; state.value = onStart() }
        override fun stop() { state.value = AppHotspotState.Off }
    }

    @Test
    fun aHotspotEndedByTheSystemComesBackUntilTheOperatorSwitchesItOff() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        val hotspot = FakeHotspot()
        val controller = GuestWifiController(hotspot, backgroundScope, dispatchers, SubState.detached(GuestWifiUiState()), {})
        val wanted = OptiboothSettings(httpShareEnabled = true, guestWifiMode = GuestWifiMode.APP_HOTSPOT)
        controller.apply(wanted)
        runCurrent()
        assertEquals(1, hotspot.starts)

        hotspot.onStart = { AppHotspotState.Failed(AppHotspotState.Reason.NO_CHANNEL) }
        hotspot.state.value = AppHotspotState.Off // ended by Android
        advanceTimeBy(200_000)
        assertTrue("one failed attempt must not be the last one", hotspot.starts in 4..8)

        controller.apply(wanted.copy(guestWifiMode = GuestWifiMode.OFF))
        val before = hotspot.starts
        advanceTimeBy(200_000)
        assertEquals("switched off by the operator", before, hotspot.starts)
    }

    @Test
    fun withoutSupportTheHotspotIsNeitherStartedNorOffered() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        val hotspot = FakeHotspot().apply { isSupported = false }
        val state = SubState.detached(GuestWifiUiState())
        val controller = GuestWifiController(hotspot, backgroundScope, dispatchers, state, {})
        // Set with a version of the app that still offered it on Android 12.
        controller.apply(OptiboothSettings(httpShareEnabled = true, guestWifiMode = GuestWifiMode.APP_HOTSPOT))
        advanceTimeBy(200_000)
        assertEquals(0, hotspot.starts)
        assertEquals(false, state.value.canOpenHotspot)
    }

    @Test
    fun controllerResolvesCredentialsPerMode() {
        val active = AppHotspotState.Active(GuestWifiCredentials("DIRECT-ab", "xyzxyzxyz", WifiSecurity.WPA))
        val hotspot = OptiboothSettings(guestWifiMode = GuestWifiMode.APP_HOTSPOT)
        assertEquals(active.credentials, GuestWifiController.credentialsFor(hotspot, active))
        assertNull(GuestWifiController.credentialsFor(hotspot, AppHotspotState.Starting))
        assertNull("no Wi-Fi step while sharing is off", GuestWifiController.credentialsFor(hotspot.copy(httpShareEnabled = false), active))
        assertNull(GuestWifiController.credentialsFor(OptiboothSettings(), active))
    }
}
