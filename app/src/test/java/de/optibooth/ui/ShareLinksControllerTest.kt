package de.optibooth.ui

import de.optibooth.core.DispatcherProvider
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.WifiSecurity
import de.optibooth.share.AppHotspotState
import de.optibooth.share.GuestWifiCredentials
import de.optibooth.share.LocalPhotoServer
import de.optibooth.share.PhotoServerFactory
import de.optibooth.share.PhotoShareCoordinator
import de.optibooth.ui.settings.operatorNetwork
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ShareLinksControllerTest {

    private val addresses = MutableSharedFlow<Set<String>>(extraBufferCapacity = 16)
    private val state = SubState.detached(ShareLinksUiState())
    private var loaded: OptiboothSettings? = OptiboothSettings(frameUploadWebEnabled = true)
    private var refreshes = 0

    private fun TestScope.follow(): PhotoShareCoordinator {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        // Never started: links are null, only the address comes from the machine.
        val share = PhotoShareCoordinator(
            photoServerFactory = PhotoServerFactory { onFramesUpdated, getActiveFrameId ->
                LocalPhotoServer({ File("unused") }, NoFrames, onFramesUpdated, getActiveFrameId, port = 8080)
            },
            onFramesUpdated = {},
            getActiveFrameId = { "none" },
            dispatchers = dispatchers
        )
        val controller = ShareLinksController(share, backgroundScope, dispatchers, state, onBanner = { _, _ -> })
        backgroundScope.launch { controller.followNetwork(addresses, { loaded }, { refreshes++ }) }
        runCurrent()
        return share
    }

    private fun TestScope.settle() {
        advanceTimeBy(ShareLinksController.NETWORK_SETTLE_MS + 1)
        runCurrent()
    }

    @Test
    fun aNewAddressReplacesTheLinksAndTheFooterAddressWithPort() = runTest {
        val share = follow()
        state.update { it.copy(serverIp = "old", frameUploadUrl = "http://old/frames") }
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        assertEquals(1, refreshes)
        assertNull("the link of the old network must be gone", state.value.frameUploadUrl)
        assertEquals("the footer shows ip:port like every link", share.getServerAddress(), state.value.serverIp)
    }

    @Test
    fun theStepsOfOneWifiSwitchRefreshOnce() = runTest {
        follow()
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        for (step in listOf(emptySet(), setOf("10.0.0.7"), setOf("10.0.0.8"))) {
            addresses.tryEmit(step)
            advanceTimeBy(ShareLinksController.NETWORK_SETTLE_MS / 2)
        }
        assertEquals("still settling", 1, refreshes)
        settle()
        assertEquals(2, refreshes)
    }

    @Test
    fun aShortDropoutWithTheSameAddressChangesNothing() = runTest {
        follow()
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        addresses.tryEmit(emptySet())
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        assertEquals(1, refreshes)
    }

    @Test
    fun losingTheNetworkRefreshesToo() = runTest {
        follow()
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        addresses.tryEmit(emptySet())
        settle()
        assertEquals(2, refreshes)
    }

    @Test
    fun nothingIsBuiltBeforeTheSettingsAreLoaded() = runTest {
        loaded = null
        follow()
        state.update { it.copy(serverIp = "untouched") }
        addresses.tryEmit(setOf("192.168.1.20"))
        settle()
        assertEquals(0, refreshes)
        assertEquals("untouched", state.value.serverIp)
    }

    @Test
    fun theDialogNamesTheNetworkOfTheLink() {
        val hotspot = AppHotspotState.Active(GuestWifiCredentials("DIRECT-ab", "xyzxyzxyz", WifiSecurity.WPA))
        val manual = OptiboothSettings(guestWifiMode = GuestWifiMode.MANUAL, guestWifiSsid = "Venue", guestWifiPassword = "secret123")
        assertEquals("links prefer the hotspot interface", hotspot.credentials, operatorNetwork(manual, hotspot))
        assertEquals("Venue", operatorNetwork(manual, AppHotspotState.Off)?.ssid)
        val hotspotMode = manual.copy(guestWifiMode = GuestWifiMode.APP_HOTSPOT)
        assertNull("the hotspot is not up: the link belongs to an unknown Wi-Fi", operatorNetwork(hotspotMode, AppHotspotState.Starting))
        assertNull(operatorNetwork(manual.copy(guestWifiMode = GuestWifiMode.OFF), AppHotspotState.Off))
    }

    private object NoFrames : FrameOverlayStore {
        override fun listFrames(): List<FrameOption> = emptyList()
        override fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption? = null
        override fun deleteCustomOverlay(frameId: String) {}
    }
}
