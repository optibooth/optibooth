package de.optibooth.camera

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks which of the known camera providers map to hardware that is currently detectable
 * on the device (USB camera enumerated, matching lens-facing camera present). Reacts to
 * USB attach/detach broadcasts so the UI can hide providers whose hardware is not plugged in
 * while still exposing them in a dedicated "supported devices" surface.
 */
class DeviceAvailabilityMonitor(
    private val context: Context,
    private val providers: List<CameraProvider>
) {
    private val _connectedIds = MutableStateFlow(computeConnected())
    val connectedIds: StateFlow<Set<String>> = _connectedIds.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = refresh()
    }

    @Volatile
    private var registered = false

    fun start() = synchronized(this) {
        if (registered) return@synchronized
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            registered = true
        }
        refresh()
    }

    fun stop() = synchronized(this) {
        if (!registered) return@synchronized
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    fun refresh() {
        _connectedIds.value = computeConnected()
    }

    private fun computeConnected(): Set<String> =
        providers.asSequence()
            .filter { runCatching { it.isPhysicallyConnected() }.getOrDefault(false) }
            .mapTo(mutableSetOf()) { it.info.id }
}
