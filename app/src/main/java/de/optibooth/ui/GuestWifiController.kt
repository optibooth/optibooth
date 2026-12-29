package de.optibooth.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.share.AppHotspotState
import de.optibooth.share.GuestHotspot
import de.optibooth.share.GuestWifiCredentials
import de.optibooth.share.QrCodeGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Wi-Fi step shown in front of every photo QR (and as preview in the settings). */
@Immutable
data class GuestWifiUiState(
    val credentials: GuestWifiCredentials? = null,
    val qr: Bitmap? = null,
    /** Only meaningful in [GuestWifiMode.APP_HOTSPOT]. */
    val hotspot: AppHotspotState = AppHotspotState.Off,
    /** False: this Android version cannot open one, see [GuestHotspot.isSupported]. */
    val canOpenHotspot: Boolean = true
)

/**
 * Resolves the guest network from the settings (manual entry) or the app-owned hotspot and keeps
 * its `WIFI:` QR ready. Owns the hotspot lifecycle: running exactly while the mode asks for it and
 * photo sharing is on.
 */
internal class GuestWifiController(
    private val hotspot: GuestHotspot,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<GuestWifiUiState>,
    private val onPermissionNeeded: () -> Unit
) {
    private var settings: OptiboothSettings? = null
    private var qrJob: Job? = null
    private var permissionAsked = false
    private var restartJob: Job? = null

    init {
        state.update { it.copy(canOpenHotspot = hotspot.isSupported) }
        scope.launch {
            hotspot.state.collect { hs ->
                state.update { it.copy(hotspot = hs) }
                if (hs is AppHotspotState.Failed && hs.reason == AppHotspotState.Reason.PERMISSION && !permissionAsked) {
                    permissionAsked = true
                    onPermissionNeeded()
                }
                settings?.let { refresh(it) }
                if (hs is AppHotspotState.Active) restartJob?.cancel() else restartWhileDown()
            }
        }
    }

    private fun wantsHotspot(s: OptiboothSettings?): Boolean =
        hotspot.isSupported && s != null && s.httpShareEnabled && s.guestWifiMode == GuestWifiMode.APP_HOTSPOT

    /**
     * Android ends the hotspot on its own (Wi-Fi toggled, tethering, failed start). Without it guests
     * cannot load their photos, and nobody at the party opens the settings: keep trying.
     */
    private fun restartWhileDown() {
        if (restartJob?.isActive == true || !wantsHotspot(settings)) return
        restartJob = scope.launch {
            var wait = RESTART_MIN_MS
            while (true) {
                delay(wait)
                val hs = hotspot.state.value
                val denied = hs is AppHotspotState.Failed && hs.reason == AppHotspotState.Reason.PERMISSION
                if (!wantsHotspot(settings) || hs is AppHotspotState.Active || denied) return@launch
                if (hs != AppHotspotState.Starting) hotspot.start()
                wait = (wait * 2).coerceAtMost(RESTART_MAX_MS)
            }
        }
    }

    fun apply(newSettings: OptiboothSettings) {
        val prev = settings
        settings = newSettings
        val wants = wantsHotspot(newSettings)
        val wanted = wantsHotspot(prev)
        if (wants && !wanted) {
            permissionAsked = false
            hotspot.start()
        } else if (!wants && wanted) {
            restartJob?.cancel()
            hotspot.stop()
        }
        refresh(newSettings)
    }

    /** Runtime permission granted after [onPermissionNeeded]: try again. */
    fun onPermissionGranted() {
        if (wantsHotspot(settings)) hotspot.start()
    }

    fun retryHotspot() {
        permissionAsked = false
        hotspot.stop()
        onPermissionGranted()
    }

    fun stop() {
        restartJob?.cancel()
        hotspot.stop()
    }

    private fun refresh(s: OptiboothSettings) {
        val creds = credentialsFor(s, state.value.hotspot)
        qrJob?.cancel() // first: a pending code may belong to a network that is gone
        if (creds == state.value.credentials && (creds == null) == (state.value.qr == null)) return
        if (creds == null) {
            state.update { it.copy(credentials = null, qr = null) }
            return
        }
        qrJob = scope.launch {
            val qr = withContext(dispatchers.default) { QrCodeGenerator.generate(creds.toQrPayload(), 280) }
            state.update { it.copy(credentials = creds, qr = qr) }
        }
    }

    companion object {
        private const val RESTART_MIN_MS = 5_000L
        private const val RESTART_MAX_MS = 60_000L

        internal fun credentialsFor(s: OptiboothSettings, hotspot: AppHotspotState): GuestWifiCredentials? {
            if (!s.httpShareEnabled) return null
            return when (s.guestWifiMode) {
                GuestWifiMode.OFF -> null
                GuestWifiMode.MANUAL -> GuestWifiCredentials.fromManualSettings(s)
                GuestWifiMode.APP_HOTSPOT -> (hotspot as? AppHotspotState.Active)?.credentials
            }
        }
    }
}
