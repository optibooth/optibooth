package de.optibooth.usb

import de.optibooth.ptp.PtpTransport

/**
 * Seam between the camera session loop and Android USB, so connect/detach/reconnect logic is
 * JVM-testable. [UsbCameraConnection] is the real implementation.
 */
interface UsbLink {
    /** A claimed connection; its identity tells sessions apart. */
    interface Handle {
        val vendorId: Int
        val productId: Int
    }

    /**
     * Connects (or re-notifies the live connection). Listeners are kept until [unregister] and
     * may be invoked repeatedly; adding the same instances again is a no-op.
     *
     * @param userInitiated explicit user action: may re-open a previously declined permission dialog.
     */
    fun connect(onResult: (Result<Handle>) -> Unit, onDetached: () -> Unit, userInitiated: Boolean)

    /** Force-closes the active connection (physical detach only). */
    fun close()

    /** Closes [handle] only if it is still the active connection. */
    fun closeIfActive(handle: Handle): Boolean

    /** The device speaks PTP but is no usable camera (phone): do not pick it again until it is replugged. */
    fun reject(handle: Handle)

    fun unregister()

    fun isPhysicallyConnected(): Boolean

    /** USB vendor of the plugged-in camera, also before it can be opened; null = none. */
    fun pluggedVendorId(): Int?

    fun openTransport(handle: Handle): PtpTransport
}

/**
 * Pure state of the USB permission prompt (JVM-tested). A request whose result never arrives
 * (dialog dismissed by the system, broadcast lost) times out, so automatic reconnects may ask
 * again; repeated timeouts back off exponentially so an unattended booth does not stack dialogs.
 * A denial is final until an explicit user action or a fresh plug-in.
 */
class UsbPermissionGate(
    private val clock: () -> Long,
    private val baseTimeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val maxTimeoutMs: Long = MAX_TIMEOUT_MS
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
        const val MAX_TIMEOUT_MS = 10 * 60_000L
    }

    enum class Decision {
        /** Ask the system now. */
        REQUEST,

        /** Previous request timed out: ask again. */
        REQUEST_AFTER_TIMEOUT,

        /** A request is in flight; wait for its result. */
        PENDING,

        /** The user declined; only a user action may ask again. */
        DENIED
    }

    private var requestedAt: Long? = null
    private var denied = false
    private var timeouts = 0

    /** Decides for one connect attempt; REQUEST* marks a request as in flight. */
    @Synchronized
    fun decide(): Decision {
        if (denied) return Decision.DENIED
        val now = clock()
        val at = requestedAt
        val decision = when {
            at == null -> Decision.REQUEST
            now - at < currentTimeoutMs() -> return Decision.PENDING
            else -> {
                timeouts++
                Decision.REQUEST_AFTER_TIMEOUT
            }
        }
        requestedAt = now
        return decision
    }

    @Synchronized
    fun currentTimeoutMs(): Long = (baseTimeoutMs shl timeouts.coerceAtMost(20)).coerceAtMost(maxTimeoutMs)

    @get:Synchronized
    val isDenied: Boolean get() = denied

    @get:Synchronized
    val isPending: Boolean get() = requestedAt != null

    @Synchronized
    fun onResult(granted: Boolean) {
        requestedAt = null
        denied = !granted
        if (granted) timeouts = 0
    }

    /** "Neu verbinden" or the USB-attach intent: forget denial and any stuck request. */
    @Synchronized
    fun onUserInitiated() = reset()

    /** A fresh physical plug-in is a deliberate user action as well. */
    @Synchronized
    fun onAttached() = reset()

    /** A result arriving while unregistered is lost: never stay "pending" because of it. */
    @Synchronized
    fun onUnregistered() {
        requestedAt = null
    }

    private fun reset() {
        denied = false
        requestedAt = null
        timeouts = 0
    }
}
