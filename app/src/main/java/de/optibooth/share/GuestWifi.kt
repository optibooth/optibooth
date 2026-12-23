package de.optibooth.share

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.optibooth.core.Log
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.WifiSecurity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Network guests join before they can load photos from the booth. */
data class GuestWifiCredentials(
    val ssid: String,
    val password: String,
    val security: WifiSecurity
) {
    /**
     * Standard `WIFI:` payload (ZXing / Android / iOS camera apps). Special characters in SSID and
     * password are backslash-escaped; open networks carry no password field.
     */
    fun toQrPayload(): String = buildString {
        append("WIFI:T:").append(security.qrType)
        append(";S:").append(escape(ssid))
        if (security != WifiSecurity.OPEN) append(";P:").append(escape(password))
        append(";;")
    }

    companion object {
        private val SPECIAL = setOf('\\', ';', ',', ':', '"')

        internal fun escape(value: String): String = buildString(value.length) {
            for (c in value) {
                if (c in SPECIAL) append('\\')
                append(c)
            }
        }

        /** WPA-PSK needs 8..63 characters; WPA3-SAE has no upper bound worth enforcing here. */
        fun isValidPassword(password: String, security: WifiSecurity): Boolean = when (security) {
            WifiSecurity.OPEN -> true
            WifiSecurity.WPA -> password.length in 8..63
            WifiSecurity.WPA3 -> password.length >= 8
        }

        /** Operator-entered network, or null while incomplete (no half-filled QR for guests). */
        fun fromManualSettings(settings: OptiboothSettings): GuestWifiCredentials? {
            if (settings.guestWifiMode != GuestWifiMode.MANUAL) return null
            val ssid = settings.guestWifiSsid.trim()
            if (ssid.isEmpty() || ssid.toByteArray(Charsets.UTF_8).size > 32) return null
            if (!isValidPassword(settings.guestWifiPassword, settings.guestWifiSecurity)) return null
            return GuestWifiCredentials(ssid, settings.guestWifiPassword, settings.guestWifiSecurity)
        }
    }
}

sealed interface AppHotspotState {
    data object Off : AppHotspotState
    data object Starting : AppHotspotState
    data class Active(val credentials: GuestWifiCredentials) : AppHotspotState
    data class Failed(val reason: Reason) : AppHotspotState

    enum class Reason {
        /** NEARBY_WIFI_DEVICES (API 33+) / location (older) missing. */
        PERMISSION,
        /** Tethering hotspot or another app's local hotspot is running. */
        INCOMPATIBLE_MODE,
        /** Wi-Fi off or the chip doesn't support a concurrent access point. */
        NO_CHANNEL,
        GENERIC
    }
}

/** Seam for the app-owned hotspot (fake in JVM tests). */
interface GuestHotspot {
    val state: StateFlow<AppHotspotState>
    fun start()
    fun stop()
}

/** No hotspot support (tests, previews). */
object NoGuestHotspot : GuestHotspot {
    override val state: StateFlow<AppHotspotState> = MutableStateFlow(AppHotspotState.Off)
    override fun start() {}
    override fun stop() {}
}

/**
 * Android local-only hotspot owned by the app: no internet, random name/password chosen by the
 * system, lives as long as the reservation (and the app process). Lets guests join with one QR
 * scan without the operator touching system settings.
 */
class AppHotspotController(context: Context) : GuestHotspot {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val main = Handler(Looper.getMainLooper())
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var wanted = false

    private val _state = MutableStateFlow<AppHotspotState>(AppHotspotState.Off)
    override val state: StateFlow<AppHotspotState> = _state.asStateFlow()

    /** Idempotent; caller must hold the Wi-Fi permission (see [requiredPermission]). */
    @SuppressLint("MissingPermission")
    override fun start() {
        wanted = true
        if (reservation != null || _state.value == AppHotspotState.Starting) return
        val manager = wifi ?: run {
            _state.value = AppHotspotState.Failed(AppHotspotState.Reason.GENERIC)
            return
        }
        _state.value = AppHotspotState.Starting
        val callback = object : WifiManager.LocalOnlyHotspotCallback() {
            override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                if (!wanted) {
                    res.close()
                    _state.value = AppHotspotState.Off
                    return
                }
                reservation = res
                val creds = credentialsOf(res)
                Log.i(TAG, "APP_HOTSPOT_STARTED ssid=${creds?.ssid}")
                _state.value = creds?.let { AppHotspotState.Active(it) }
                    ?: AppHotspotState.Failed(AppHotspotState.Reason.GENERIC)
            }

            override fun onStopped() {
                Log.i(TAG, "APP_HOTSPOT_STOPPED")
                reservation = null
                _state.value = AppHotspotState.Off
            }

            override fun onFailed(reason: Int) {
                Log.w(TAG, "APP_HOTSPOT_FAILED reason=$reason")
                reservation = null
                _state.value = AppHotspotState.Failed(
                    when (reason) {
                        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE,
                        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> AppHotspotState.Reason.INCOMPATIBLE_MODE
                        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> AppHotspotState.Reason.NO_CHANNEL
                        else -> AppHotspotState.Reason.GENERIC
                    }
                )
            }
        }
        try {
            manager.startLocalOnlyHotspot(callback, main)
        } catch (e: SecurityException) {
            Log.w(TAG, "APP_HOTSPOT_PERMISSION ${e.message}")
            _state.value = AppHotspotState.Failed(AppHotspotState.Reason.PERMISSION)
        } catch (e: IllegalStateException) {
            // Thrown if this app already holds a request (e.g. after a quick stop/start).
            Log.w(TAG, "APP_HOTSPOT_BUSY ${e.message}")
            _state.value = AppHotspotState.Failed(AppHotspotState.Reason.INCOMPATIBLE_MODE)
        }
    }

    override fun stop() {
        wanted = false
        reservation?.close()
        reservation = null
        if (_state.value != AppHotspotState.Starting) _state.value = AppHotspotState.Off
    }

    @Suppress("DEPRECATION")
    private fun credentialsOf(res: WifiManager.LocalOnlyHotspotReservation): GuestWifiCredentials? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg: SoftApConfiguration = res.softApConfiguration
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cfg.wifiSsid?.toString()?.removeSurrounding("\"")
            } else {
                cfg.ssid
            } ?: return null
            val security = when (cfg.securityType) {
                SoftApConfiguration.SECURITY_TYPE_OPEN -> WifiSecurity.OPEN
                SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> WifiSecurity.WPA3
                else -> WifiSecurity.WPA
            }
            GuestWifiCredentials(ssid, cfg.passphrase.orEmpty(), security)
        } else {
            val cfg = res.wifiConfiguration ?: return null
            GuestWifiCredentials(cfg.SSID.removeSurrounding("\""), cfg.preSharedKey.orEmpty().removeSurrounding("\""), WifiSecurity.WPA)
        }
    }

    companion object {
        private const val TAG = "AppHotspot"

        /** Runtime permission [start] needs on this OS version. */
        val requiredPermission: String
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                android.Manifest.permission.NEARBY_WIFI_DEVICES
            } else {
                android.Manifest.permission.ACCESS_FINE_LOCATION
            }
    }
}
