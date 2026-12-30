package de.optibooth.usb

import de.optibooth.core.LogTags
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import de.optibooth.core.Log
import androidx.core.content.ContextCompat
import de.optibooth.ptp.PtpTransport
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Typed connect failures so callers can decide between waiting, retrying and asking the user. */
sealed class UsbConnectException(message: String) : Exception(message) {
    /** No camera enumerated. Wait for the next ATTACHED broadcast. */
    class NotFound : UsbConnectException("no camera found on USB")

    /** The user declined the system USB dialog. Never re-ask without an explicit user action. */
    class PermissionDenied(deviceName: String?) :
        UsbConnectException("USB access denied ($deviceName)")

    /** Device present but without a PTP (6/1/1) interface, e.g. camera in mass-storage mode. */
    class NoPtpInterface(deviceName: String?) :
        UsbConnectException("no PTP interface on $deviceName")

    class OpenFailed(reason: String) : UsbConnectException(reason)
}

class UsbCameraConnection(
    private val context: Context,
    knownVendorIds: Set<Int>,
    private val permission: UsbPermissionGate = UsbPermissionGate(SystemClock::elapsedRealtime)
) : UsbLink {

    companion object {
        private const val LOG_TAG = LogTags.APP
        const val ACTION_USB_PERMISSION = "de.optibooth.USB_PERMISSION"
    }

    data class Endpoints(
        val device: UsbDevice,
        val connection: UsbDeviceConnection,
        val usbInterface: UsbInterface,
        val bulkIn: UsbEndpoint,
        val bulkOut: UsbEndpoint,
        val interruptIn: UsbEndpoint?
    ) : UsbLink.Handle {
        override val vendorId: Int get() = device.vendorId
        override val productId: Int get() = device.productId
    }

    private val selection = UsbCameraSelection(knownVendorIds)

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val stateLock = Any()
    private val connectLock = Any()

    @Volatile
    private var receiverRegistered = false

    // Permission prompt state (see UsbPermissionGate): a denial must not turn into a dialog loop
    // that locks the kiosk, and a lost result must not leave us "Connecting" forever.

    @Volatile
    private var lastEnumSignature: String? = null

    private val connectListeners = CopyOnWriteArrayList<(Result<UsbLink.Handle>) -> Unit>()
    private val detachListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    private var activeEndpoints: Endpoints? = null

    private fun notifyConnect(result: Result<UsbLink.Handle>) {
        for (listener in connectListeners) {
            runCatching { listener(result) }
        }
    }

    private fun notifyDetached() {
        for (listener in detachListeners) {
            runCatching { listener() }
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = getDeviceExtra(intent)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    Log.i(LOG_TAG, "USB_PERMISSION_RESULT granted=$granted device=${device?.deviceName}")
                    permission.onResult(granted && device != null)
                    if (granted && device != null) {
                        // Not this device blindly: a late answer must not replace a camera that
                        // connected in the meantime.
                        attemptConnect()
                    } else {
                        notifyConnect(Result.failure(UsbConnectException.PermissionDenied(device?.deviceName)))
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getDeviceExtra(intent) ?: return
                    Log.w(LOG_TAG, "USB_DETACHED device=${device.deviceName}")
                    rejected -= idOf(device)
                    if (device.deviceId == activeEndpoints?.device?.deviceId) {
                        close()
                        notifyDetached()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = getDeviceExtra(intent) ?: return
                    Log.i(LOG_TAG, "USB_ATTACHED device=${device.deviceName}")
                    if (isCamera(device) && activeEndpoints == null) {
                        // A fresh plug-in is a deliberate user action: allow one new permission prompt.
                        permission.onAttached()
                        if (connectListeners.isNotEmpty()) {
                            attemptConnect()
                        }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getDeviceExtra(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    fun register() = synchronized(stateLock) {
        if (receiverRegistered) return@synchronized
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    override fun unregister() = synchronized(stateLock) {
        if (!receiverRegistered) return@synchronized
        runCatching { context.unregisterReceiver(usbReceiver) }
        receiverRegistered = false
        // A permission result that arrives while unregistered is lost; never stay stuck in
        // "request pending" because of it.
        permission.onUnregistered()
        connectListeners.clear()
        detachListeners.clear()
    }

    /**
     * @param userInitiated true for explicit user actions ("Neu verbinden", USB-attach intent).
     *   Only those may re-open the permission dialog after a previous denial.
     */
    override fun connect(
        onResult: (Result<UsbLink.Handle>) -> Unit,
        onDetached: () -> Unit,
        userInitiated: Boolean
    ) {
        register()
        connectListeners.addIfAbsent(onResult)
        detachListeners.addIfAbsent(onDetached)
        if (userInitiated) permission.onUserInitiated()
        attemptConnect()
    }

    override fun isPhysicallyConnected(): Boolean = runCatching {
        pluggedDevices().any(::isCamera)
    }.getOrDefault(false)

    override fun pluggedVendorId(): Int? = runCatching { pickCamera(pluggedDevices())?.vendorId }.getOrNull()

    /**
     * [reject]ed devices until they are unplugged. Kept while the USB camera is not in use, or a
     * charging phone would be offered as a new camera again and again. With vendor and product: an
     * id is only bus and device number, so another device can get it later.
     */
    private val rejected: MutableSet<Triple<Int, Int, Int>> = ConcurrentHashMap.newKeySet()

    private fun idOf(device: UsbDevice) = Triple(device.deviceId, device.vendorId, device.productId)

    /** Unplugging goes unnoticed while no receiver is registered. */
    private fun pluggedDevices(): Collection<UsbDevice> = usbManager.deviceList.values.also { devices ->
        rejected.retainAll(devices.mapTo(HashSet(), ::idOf))
    }

    override fun reject(handle: UsbLink.Handle) {
        rejected += idOf((handle as Endpoints).device)
    }

    private fun candidate(device: UsbDevice) = UsbCameraSelection.Candidate(
        vendorId = device.vendorId,
        hasPtp = findStillImageInterface(device) != null,
        rejected = idOf(device) in rejected
    )

    private fun isCamera(device: UsbDevice) = selection.isCamera(candidate(device))

    private fun pickCamera(devices: Collection<UsbDevice>): UsbDevice? =
        selection.pick(devices, ::candidate)

    override fun openTransport(handle: UsbLink.Handle): PtpTransport = UsbPtpTransport(handle as Endpoints)

    private fun attemptConnect() = synchronized(connectLock) {
        // Fast path: if we already hold a live connection to the camera, just re-notify listeners.
        // This happens when ACTION_USB_DEVICE_ATTACHED races with a scheduled reconnect.
        activeEndpoints?.let { existing ->
            notifyConnect(Result.success(existing))
            return@synchronized
        }

        val devices = pluggedDevices()
        logEnumerationIfChanged(devices)

        val target = pickCamera(devices)

        if (target == null) {
            notifyConnect(Result.failure(UsbConnectException.NotFound()))
            return@synchronized
        }

        // Interface descriptors are readable without permission: detect a camera in the wrong
        // USB mode (e.g. mass storage) before bothering the user with a permission prompt.
        if (findStillImageInterface(target) == null) {
            notifyConnect(Result.failure(UsbConnectException.NoPtpInterface(target.deviceName)))
            return@synchronized
        }

        if (usbManager.hasPermission(target)) {
            openAndClaim(target)
            return@synchronized
        }
        when (permission.decide()) {
            UsbPermissionGate.Decision.DENIED ->
                notifyConnect(Result.failure(UsbConnectException.PermissionDenied(target.deviceName)))
            UsbPermissionGate.Decision.PENDING ->
                Log.i(LOG_TAG, "USB_PERMISSION_PENDING device=${target.deviceName}")
            UsbPermissionGate.Decision.REQUEST, UsbPermissionGate.Decision.REQUEST_AFTER_TIMEOUT -> {
                Log.i(LOG_TAG, "USB_PERMISSION_REQUEST device=${target.deviceName} nextTimeoutMs=${permission.currentTimeoutMs()}")
                val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
                // FLAG_MUTABLE is required: the system fills in EXTRA_DEVICE / EXTRA_PERMISSION_GRANTED.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
                usbManager.requestPermission(target, pi)
            }
        }
    }

    /** Logs the USB device list only when it changed, so periodic retries don't spam logcat. */
    private fun logEnumerationIfChanged(devices: Collection<UsbDevice>) {
        val signature = devices.joinToString("|") {
            "${it.deviceName}:${it.vendorId.toString(16)}:${it.productId.toString(16)}"
        }
        if (signature == lastEnumSignature) return
        lastEnumSignature = signature
        Log.i(LOG_TAG, "USB_ENUM count=${devices.size} devices=[$signature]")
    }

    private fun findStillImageInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE &&
                intf.interfaceSubclass == 1 &&
                intf.interfaceProtocol == 1
            ) {
                return intf
            }
        }
        return null
    }

    private fun openAndClaim(device: UsbDevice) = synchronized(connectLock) {
        // Dedup: if another path (scheduled reconnect, attach broadcast) already acquired the
        // endpoint for this device, re-notify with the live handle instead of opening a second
        // UsbDeviceConnection (which would leak and race with the live PtpSession).
        activeEndpoints?.let { existing ->
            if (existing.device.deviceId == device.deviceId) {
                notifyConnect(Result.success(existing))
                return@synchronized
            }
            // Different device became active in the meantime — close it and claim the new one.
            closeInternal()
        }

        val intf = findStillImageInterface(device)
        if (intf == null) {
            notifyConnect(Result.failure(UsbConnectException.NoPtpInterface(device.productName ?: device.deviceName)))
            return@synchronized
        }

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            notifyConnect(Result.failure(UsbConnectException.OpenFailed("usbManager.openDevice returned null")))
            return@synchronized
        }

        val claimed = connection.claimInterface(intf, true)
        if (!claimed) {
            connection.close()
            notifyConnect(Result.failure(UsbConnectException.OpenFailed("claimInterface(${intf.id}) failed")))
            return@synchronized
        }

        var bulkIn: UsbEndpoint? = null
        var bulkOut: UsbEndpoint? = null
        var interruptIn: UsbEndpoint? = null

        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            when (ep.type) {
                UsbConstants.USB_ENDPOINT_XFER_BULK -> {
                    if (ep.direction == UsbConstants.USB_DIR_IN) bulkIn = ep
                    else if (ep.direction == UsbConstants.USB_DIR_OUT) bulkOut = ep
                }
                UsbConstants.USB_ENDPOINT_XFER_INT -> {
                    if (ep.direction == UsbConstants.USB_DIR_IN) interruptIn = ep
                }
            }
        }

        if (bulkIn == null || bulkOut == null) {
            connection.releaseInterface(intf)
            connection.close()
            notifyConnect(Result.failure(UsbConnectException.OpenFailed("Missing bulk IN/OUT endpoints")))
            return@synchronized
        }

        val ep = Endpoints(device, connection, intf, bulkIn, bulkOut, interruptIn)
        activeEndpoints = ep
        Log.i(
            LOG_TAG,
            "USB_OK product=${device.productName} intf=${intf.id} " +
                "bulkIn=0x${bulkIn.address.toString(16)}(${bulkIn.maxPacketSize}) " +
                "bulkOut=0x${bulkOut.address.toString(16)}(${bulkOut.maxPacketSize}) " +
                "intIn=${interruptIn?.let { "0x${it.address.toString(16)}(${it.maxPacketSize})" }}"
        )
        notifyConnect(Result.success(ep))
    }

    /** Closes the active connection. */
    override fun close() = synchronized(connectLock) {
        closeInternal()
    }

    /**
     * Closes [handle] only if they are still the active connection. A stale session loop
     * failing late must not tear down the connection a newer session is already using.
     *
     * @return true if [handle] was the active connection and has been closed.
     */
    override fun closeIfActive(handle: UsbLink.Handle): Boolean = synchronized(connectLock) {
        if (activeEndpoints !== handle) return@synchronized false
        closeInternal()
        true
    }

    private fun closeInternal() {
        activeEndpoints?.let { ep ->
            runCatching { ep.connection.releaseInterface(ep.usbInterface) }
            runCatching { ep.connection.close() }
            Log.i(LOG_TAG, "USB_CLOSED")
        }
        activeEndpoints = null
    }
}
