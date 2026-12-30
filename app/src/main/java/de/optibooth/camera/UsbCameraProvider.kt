package de.optibooth.camera

import de.optibooth.core.LocalizedException
import de.optibooth.R
import de.optibooth.core.LogTags
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import de.optibooth.core.Log
import androidx.annotation.StringRes
import de.optibooth.camera.driver.CameraDriver
import de.optibooth.camera.driver.CameraDrivers
import de.optibooth.camera.driver.FileBodyMemory
import de.optibooth.camera.driver.CameraNotControllableException
import de.optibooth.camera.driver.FocusPoint
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.ptp.PtpSession
import de.optibooth.ptp.PtpTransport
import de.optibooth.ptp.PtpTransportException
import de.optibooth.settings.CameraLook
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.SkinSmoothing
import de.optibooth.usb.UsbCameraConnection
import de.optibooth.usb.UsbConnectException
import de.optibooth.usb.UsbLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Any system camera on USB: connection, reconnects, live view decoding and the queue of guest
 * requests. What is said to the body is up to the [CameraDriver] that [CameraDrivers] finds for it.
 */
class UsbCameraProvider internal constructor(
    private val link: UsbLink,
    displayName: String,
    private val drivers: CameraDrivers = CameraDrivers(),
    private val timings: Timings = Timings(),
    private val sessionFactory: (PtpTransport) -> PtpSession = { PtpSession(it) }
) : CameraProvider {

    constructor(context: Context, drivers: CameraDrivers = CameraDrivers(memory = FileBodyMemory(File(context.filesDir, "camera_restore.json")))) :
        this(UsbCameraConnection(context, drivers.usbVendorIds), context.getString(R.string.camera_usb), drivers)

    /** Delays of the session/reconnect state machine (shortened in JVM tests). */
    internal data class Timings(
        /** Slow fallback poll while no camera is plugged in; ATTACHED broadcasts are the fast path. */
        val notFoundRetryMs: Long = 5_000L,
        val errorRetryMs: Long = 1_500L,
        val captureTimeoutMs: Long = 30_000L,
        val photoWaitMs: Long = 6_000L,
        /** Exposure readback while idle: catches changes made on the body (dials, menu). */
        val exposurePollMs: Long = 2_500L,
        /**
         * How long the body may answer without a live view (still starting up, menu, playback,
         * mode dial) before the session is renewed. Shorter than [LiveViewWatchdog.STALL_MS].
         */
        val liveViewEmptyMs: Long = 8_000L,
        /**
         * A body that was just plugged in enumerates without PTP first (ILCE-7M4: 6 s) and then
         * switches by itself: no wrong-mode hint before this.
         */
        val usbModeGraceMs: Long = 9_000L
    )

    companion object {
        /** Persisted in the settings since Sony was the only USB camera: never change it. */
        const val ID = "sony_ptp"
        private const val TAG = LogTags.APP
        private const val LIVE_VIEW_RING = 3
        private const val LIVE_VIEW_GAP_LOG_MS = 1_000L
        private const val FACE_HOLD_MS = 400L
        /** A face that comes back within this time does not start the focus from scratch. */
        private const val FOCUS_HOLD_MS = 1_500L
        /** While it searches the focus, the ILCE-7M4 reports no faces: their marks outlast the search. */
        private const val SEARCHING_FACE_HOLD_MS = FOCUS_HOLD_MS + FACE_HOLD_MS

        /** Pure mapping of connect failures to UI state; unit-testable. */
        internal fun stateForConnectFailure(err: Throwable, @StringRes usbModeHintRes: Int? = null): CameraState = when (err) {
            is UsbConnectException.PermissionDenied ->
                CameraState.Error("USB access to the camera was denied", CameraErrorReason.USB_PERMISSION_DENIED)
            is UsbConnectException.NoPtpInterface, is CameraNotControllableException ->
                CameraState.Error("camera is not in remote control mode", CameraErrorReason.USB_WRONG_MODE, usbModeHintRes)
            else -> CameraState.Disconnected
        }

        /** Delay until the next automatic attempt, or null if only a user action may retry. */
        internal fun retryDelayFor(err: Throwable, timings: Timings = Timings()): Long? = when (err) {
            is UsbConnectException.PermissionDenied -> null
            is UsbConnectException.NotFound -> timings.notFoundRetryMs
            is UsbConnectException.NoPtpInterface, is CameraNotControllableException -> timings.notFoundRetryMs
            else -> timings.errorRetryMs
        }
    }

    override val info = CameraProviderInfo(
        id = ID,
        displayName = displayName,
        requiresUsb = true,
        requiresCameraPermission = false,
        kind = CameraKind.USB_PTP,
        priority = CameraProviderInfo.PRIORITY_EXTERNAL
    )

    private val executorLock = Any()
    @Volatile
    private var ioExecutor: ExecutorService? = null
    @Volatile
    private var reconnectScheduler: ScheduledExecutorService? = null
    @Volatile
    private var reconnectFuture: ScheduledFuture<*>? = null

    private val _cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
    override val cameraState: StateFlow<CameraState> = _cameraState.asStateFlow()

    private val _liveViewBitmap = MutableStateFlow<Bitmap?>(null)
    override val liveViewBitmap: StateFlow<Bitmap?> = _liveViewBitmap.asStateFlow()

    private val _faces = MutableStateFlow<List<FocusArea>>(emptyList())
    override val faces: StateFlow<List<FocusArea>> = _faces.asStateFlow()
    private var facesSeenAt = 0L
    /** The focus is held on a face since the last frame; 0 = not held. */
    private var focusHeldAt = 0L
    private var searchEndedAt = 0L

    private val _focusProblems = MutableStateFlow<Set<FocusProblem>>(emptySet())
    override val focusProblems: StateFlow<Set<FocusProblem>> = _focusProblems.asStateFlow()

    private val _health = MutableStateFlow(CameraHealth.UNKNOWN)
    override val health: StateFlow<CameraHealth> = _health.asStateFlow()

    private val _looks = MutableStateFlow(CameraLooks.NONE)
    override val looks: StateFlow<CameraLooks> = _looks.asStateFlow()

    /** Set by the operator, sent to every body that connects. */
    @Volatile
    private var desiredLook: Pair<CameraLook?, SkinSmoothing?> = null to null
    private val lookChanged = AtomicBoolean(false)
    private val pace = LiveViewPace()

    private val _exposureSummary = MutableStateFlow<String?>(null)
    override val exposureSummary: StateFlow<String?> = _exposureSummary.asStateFlow()

    private val _exposureControls = MutableStateFlow<ExposureState?>(null)
    override val exposureControls: StateFlow<ExposureState?> = _exposureControls.asStateFlow()

    private val pendingExposure = java.util.concurrent.ConcurrentLinkedQueue<Pair<ExposureParam, Long>>()

    private val running = AtomicBoolean(false)
    private val focusRequested = AtomicBoolean(false)
    private val focusClearRequested = AtomicBoolean(false)
    private val diagRequested = AtomicBoolean(false)

    /**
     * Guards "is this loop still current?" + the state write that depends on it, so a detach or
     * reconnect between check and write can never be overwritten by a stale loop (e.g. a late
     * Ready after Disconnected).
     */
    private val stateLock = Any()

    /**
     * Endpoints owned by the current session loop. Exactly one loop may own a connection; a loop
     * whose endpoints are no longer current is stale and must exit without touching shared state.
     */
    private val loopEndpoints = AtomicReference<UsbLink.Handle?>(null)

    /** Endpoints of a loop marked stale that has not exited yet: never adopt them again. */
    private val retiredEndpoints = AtomicReference<UsbLink.Handle?>(null)

    /** Reconnect (userInitiated flag) to start once the stale loop released its connection. Guarded by [stateLock]. */
    private var reconnectAfterLoopExit: Boolean? = null

    @Volatile
    private var desiredOriginalQuality = true

    @Volatile
    private var qualityUpdatePending = false

    @Volatile
    private var liveViewQuality = LiveViewQuality.MEDIUM

    @Volatile
    private var liveViewPaused = false

    /** Last tap in the viewfinder, used until [clearFocusPoint]; null = the body decides. */
    @Volatile
    private var focusPoint: FocusPoint? = null

    /** Pending one-shot callbacks: always completed exactly once (result, superseded, or session end). */
    private val focusCallback = AtomicReference<((FocusResult) -> Unit)?>(null)
    private val diagCallback = AtomicReference<((String) -> Unit)?>(null)

    // Live-view decode targets, reused round-robin (inBitmap) to avoid ~25 fresh multi-MB
    // allocations per second. Only touched from the session thread.
    private val liveViewRing = arrayOfNulls<Bitmap>(LIVE_VIEW_RING)
    private var liveViewRingIndex = 0

    private val usbConnectListener: (Result<UsbLink.Handle>) -> Unit = { result ->
        result.fold(
            onSuccess = { ep -> onConnected(ep) },
            onFailure = { err ->
                if (running.get()) {
                    Log.w(TAG, "CAM_USB_WAIT ${err::class.simpleName}: ${err.message}")
                    val graceLeft = usbModeGraceLeft(err)
                    synchronized(stateLock) {
                        if (loopEndpoints.get() == null) {
                            _cameraState.value = if (graceLeft > 0) CameraState.Connecting
                            else stateForConnectFailure(err, drivers.usbModeHintRes(link.pluggedVendorId()))
                        }
                    }
                    if (graceLeft > 0) scheduleReconnect(graceLeft)
                    else retryDelayFor(err, timings)?.let { scheduleReconnect(it) }
                }
            }
        )
    }

    /** When the plugged-in camera was first seen without PTP; null = not in that situation. */
    @Volatile
    private var withoutPtpSince: Long? = null

    private fun usbModeGraceLeft(err: Throwable): Long {
        if (err !is UsbConnectException.NoPtpInterface) {
            withoutPtpSince = null
            return 0
        }
        val now = System.currentTimeMillis()
        val since = withoutPtpSince ?: now.also { withoutPtpSince = it }
        return (since + timings.usbModeGraceMs - now).coerceAtLeast(0)
    }

    private fun onConnected(ep: UsbLink.Handle) {
        withoutPtpSince = null
        if (!running.get()) return
        if (retiredEndpoints.get() === ep) {
            // Fast-path re-notify of a connection whose stale loop has not closed it yet.
            Log.i(TAG, "CAM_SESSION_SKIP_RETIRED")
            return
        }
        // Several notify paths (scheduled reconnect, ATTACHED broadcast, permission grant)
        // can deliver the same endpoints; only the first one starts a loop.
        if (loopEndpoints.getAndSet(ep) === ep) {
            Log.i(TAG, "CAM_SESSION_SKIP_DUP")
            return
        }
        ensureExecutors()
        val started = runCatching { ioExecutor?.execute { runSessionLoop(ep) } != null }.getOrDefault(false)
        if (!started) {
            // stop() may have retired this handle already: without a loop nobody else releases it.
            link.closeIfActive(ep)
            val reconnect = synchronized(stateLock) {
                loopEndpoints.compareAndSet(ep, null)
                takeReconnectRequest(ep)
            }
            reconnect?.let { connectLoop(it) }
        }
    }

    private val usbDetachListener: () -> Unit = {
        Log.w(TAG, "CAM_USB_DETACHED")
        synchronized(stateLock) {
            loopEndpoints.set(null)
            _cameraState.value = CameraState.Disconnected
        }
        _liveViewBitmap.value = null
        _faces.value = emptyList()
        _exposureSummary.value = null
        _exposureControls.value = null
        _focusProblems.value = emptySet()
        _health.value = CameraHealth.UNKNOWN
        _looks.value = CameraLooks.NONE
        scheduleReconnect(timings.errorRetryMs)
    }

    private class CaptureRequest(
        val useAf: Boolean,
        val onAfState: (AfUpdate) -> Unit,
        val onShutterFired: () -> Unit,
        /** Takes the photo(s) with the driver; the answer of a burst is empty. */
        val take: (CameraDriver, ShotRequest) -> ByteArray,
        val deferred: CompletableDeferred<ByteArray> = CompletableDeferred()
    )

    private val pendingCapture = AtomicReference<CaptureRequest?>(null)

    private fun ensureExecutors() = synchronized(executorLock) {
        if (ioExecutor == null || ioExecutor!!.isShutdown) {
            ioExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "usb-cam-io").apply { isDaemon = true }
            }
        }
        if (reconnectScheduler == null || reconnectScheduler!!.isShutdown) {
            reconnectScheduler = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "usb-cam-reconnect").apply { isDaemon = true }
            }
        }
    }

    override fun start() {
        if (running.getAndSet(true)) return
        ensureExecutors()
        val previousLoopStillClosing = synchronized(stateLock) {
            (retiredEndpoints.get() != null).also { closing ->
                if (closing) {
                    reconnectAfterLoopExit = false
                    _cameraState.value = CameraState.Connecting
                }
            }
        }
        if (!previousLoopStillClosing) connectLoop(userInitiated = false)
    }

    /**
     * Returns at once; a running loop finishes its in-flight transfer, closes the PTP session and
     * then its own connection. Cutting a transfer off leaves stale bytes in the body's pipe.
     */
    override fun stop() {
        reconnectFuture?.cancel(false)
        reconnectFuture = null
        val loopIsClosing = synchronized(stateLock) {
            withoutPtpSince = null
            running.set(false) // with the handover below: a loop ending right now sees both or neither
            loopEndpoints.getAndSet(null)?.let { retiredEndpoints.set(it) }
            reconnectAfterLoopExit = null
            retiredEndpoints.get() != null
        }
        failPendingWork(LocalizedException(R.string.capture_error_disconnected, "camera stopped"))
        if (!loopIsClosing) link.close()
        link.unregister()
        synchronized(executorLock) {
            runCatching { reconnectScheduler?.shutdownNow() }
            reconnectScheduler = null
            runCatching { ioExecutor?.shutdown() } // no interrupt: the loop ends by itself
            ioExecutor = null
        }
        _liveViewBitmap.value = null
        _faces.value = emptyList()
        _exposureSummary.value = null
        _exposureControls.value = null
        _focusProblems.value = emptySet()
        _health.value = CameraHealth.UNKNOWN
        _looks.value = CameraLooks.NONE
        pendingExposure.clear()
        _cameraState.value = CameraState.Disconnected
    }

    /** Explicit user action: renews the session and may re-ask for USB permission. */
    override fun forceReconnect() = renewSession(userInitiated = true)

    /** Watchdog: same renewal, but never re-opens a permission dialog the user declined. */
    override fun recoverStalled() = renewSession(userInitiated = false)

    /**
     * Marks the running loop stale instead of closing its USB connection under it: an in-flight
     * transfer (photo download) finishes or times out, then the loop closes its own handle and
     * the reconnect starts. Only a physical detach force-closes.
     */
    private fun renewSession(userInitiated: Boolean) {
        if (!running.get()) return
        Log.i(TAG, "CAM_RENEW_SESSION userInitiated=$userInitiated")
        reconnectFuture?.cancel(false)
        reconnectFuture = null
        val hadLoop = synchronized(stateLock) {
            val old = loopEndpoints.getAndSet(null)
            if (old != null) {
                retiredEndpoints.set(old)
                reconnectAfterLoopExit = userInitiated
                _cameraState.value = CameraState.Connecting
            }
            old != null
        }
        _liveViewBitmap.value = null
        _faces.value = emptyList()
        if (!hadLoop) connectLoop(userInitiated)
    }

    /**
     * Lifecycle nudge (onStart, gallery closed). Never interrupts a handshake in progress and
     * never re-opens a permission dialog the user already declined.
     */
    override fun wakeUpIfStale() {
        if (!running.get()) return
        when (val state = _cameraState.value) {
            is CameraState.Ready, is CameraState.Capturing, is CameraState.Connecting -> return
            is CameraState.Error -> if (state.reason == CameraErrorReason.USB_PERMISSION_DENIED) return
            CameraState.Disconnected -> Unit
        }
        Log.i(TAG, "CAM_WAKE_UP state=${_cameraState.value::class.simpleName}")
        connectLoop(userInitiated = false)
    }

    override fun isPhysicallyConnected(): Boolean = runCatching { link.isPhysicallyConnected() }.getOrDefault(false)

    /** The user plugged the camera in and picked this app: counts as an explicit action. */
    override fun onUsbAttachedIntent() {
        if (!running.get()) return
        if (_cameraState.value is CameraState.Disconnected || _cameraState.value is CameraState.Error) {
            connectLoop(userInitiated = true)
        }
    }

    override fun setDownloadQuality(original: Boolean) {
        desiredOriginalQuality = original
        qualityUpdatePending = true
    }

    override fun setLook(look: CameraLook?, skin: SkinSmoothing?) {
        desiredLook = look to skin
        lookChanged.set(true)
    }

    override fun setLiveViewQuality(quality: LiveViewQuality) {
        liveViewQuality = quality
    }

    override fun setLiveViewPaused(paused: Boolean) {
        liveViewPaused = paused
    }

    override fun setExposure(param: ExposureParam, value: Long) {
        if (_cameraState.value !is CameraState.Ready) return
        pendingExposure.removeAll { it.first == param }
        pendingExposure.add(param to value)
    }

    private fun refreshExposure(driver: CameraDriver, ep: UsbLink.Handle) {
        val state = driver.readExposure() ?: return
        if (!isCurrent(ep)) return
        _exposureControls.value = state
        state.summary().takeIf { it.isNotBlank() }?.let { _exposureSummary.value = it }
    }

    private fun refreshHealth(driver: CameraDriver, ep: UsbLink.Handle) {
        val now = driver.readHealth()
        if (!isCurrent(ep)) return
        val before = _health.value
        if (now.warnings != before.warnings) Log.w(TAG, "CAM_HEALTH warnings=${now.warnings} $now")
        _health.value = now
    }

    override fun triggerFocus(xNorm: Float?, yNorm: Float?, onResult: (FocusResult) -> Unit) {
        if (_cameraState.value !is CameraState.Ready) {
            onResult(FocusResult.FAILED)
            return
        }
        if (xNorm != null && yNorm != null) {
            focusPoint = FocusPoint(xNorm.coerceIn(0f, 1f), yNorm.coerceIn(0f, 1f))
        } else {
            focusPoint = null
            focusClearRequested.set(true) // also one touched on the body
        }
        // A newer tap supersedes an unanswered one: the old caller gets FAILED instead of waiting forever.
        focusCallback.getAndSet(onResult)?.invoke(FocusResult.FAILED)
        focusRequested.set(true)
        // The session may have ended between the Ready check and the registration.
        if (_cameraState.value !is CameraState.Ready && _cameraState.value !is CameraState.Capturing) {
            focusCallback.getAndSet(null)?.invoke(FocusResult.FAILED)
        }
    }

    override fun clearFocusPoint() {
        if (focusPoint == null) return
        focusPoint = null
        focusClearRequested.set(true)
    }

    override fun requestDiagnostics(onResult: (String) -> Unit) {
        if (_cameraState.value !is CameraState.Ready) {
            val stateLabel = when (val st = _cameraState.value) {
                is CameraState.Connecting -> "connecting"
                is CameraState.Error -> st.message
                else -> "disconnected"
            }
            onResult("Camera not connected ($stateLabel)")
            return
        }
        diagCallback.getAndSet(onResult)?.invoke("Cancelled (new request)")
        diagRequested.set(true)
        if (_cameraState.value !is CameraState.Ready && _cameraState.value !is CameraState.Capturing) {
            diagCallback.getAndSet(null)?.invoke("Camera disconnected")
        }
    }

    override suspend fun captureRawShot(
        useAf: Boolean,
        onAfState: (AfUpdate) -> Unit,
        onShutterFired: () -> Unit
    ): ByteArray = capture(CaptureRequest(useAf, onAfState, onShutterFired, { driver, shot -> driver.capture(shot) }), timings.captureTimeoutMs)

    override suspend fun captureBurst(durationMs: Long, useAf: Boolean, onShutterFired: () -> Unit, onPhoto: (ByteArray) -> Unit) {
        val take = { driver: CameraDriver, shot: ShotRequest ->
            driver.burst(shot, durationMs, onPhoto)
            ByteArray(0)
        }
        capture(CaptureRequest(useAf, {}, onShutterFired, take), durationMs + timings.captureTimeoutMs)
    }

    private suspend fun capture(request: CaptureRequest, timeoutMs: Long): ByteArray {
        pendingCapture.getAndSet(request)?.deferred?.cancel()
        try {
            // Without a session the request would wait and fire on its own once the camera is back.
            val state = _cameraState.value
            if (state !is CameraState.Ready && state !is CameraState.Capturing) {
                throw LocalizedException(R.string.capture_error_disconnected, "no camera session")
            }
            return withTimeout(timeoutMs) { request.deferred.await() }
        } catch (e: TimeoutCancellationException) {
            throw LocalizedException(R.string.capture_error_timeout, "timed out while taking the photo", e)
        } finally {
            // Cancelled or timed out before the session loop picked it up: withdraw the request.
            pendingCapture.compareAndSet(request, null)
            request.deferred.cancel()
        }
    }

    private fun connectLoop(userInitiated: Boolean) {
        if (!running.get()) return
        synchronized(stateLock) {
            val st = _cameraState.value
            if (st is CameraState.Ready || st is CameraState.Capturing) return
            _cameraState.value = CameraState.Connecting
        }
        link.connect(
            onResult = usbConnectListener,
            onDetached = usbDetachListener,
            userInitiated = userInitiated
        )
    }

    private fun scheduleReconnect(delayMs: Long) {
        if (!running.get()) return
        reconnectFuture?.cancel(false)
        ensureExecutors()
        reconnectFuture = runCatching {
            reconnectScheduler?.schedule({
                val st = _cameraState.value
                val retryable = st is CameraState.Disconnected || withoutPtpSince != null ||
                    (st is CameraState.Error && st.reason != CameraErrorReason.USB_PERMISSION_DENIED)
                if (running.get() && retryable) {
                    connectLoop(userInitiated = false)
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun isCurrent(ep: UsbLink.Handle) = running.get() && loopEndpoints.get() === ep

    /** The only way a session loop changes the camera state. @return false if the loop is stale. */
    private fun publishIfCurrent(ep: UsbLink.Handle, state: CameraState): Boolean = synchronized(stateLock) {
        if (!isCurrent(ep)) return false
        _cameraState.value = state
        true
    }

    /** Completes every pending request (capture, AF, diagnostics) so no caller waits forever. */
    private fun failPendingWork(cause: Throwable) {
        pendingCapture.getAndSet(null)?.deferred?.completeExceptionally(cause)
        focusRequested.set(false)
        focusCallback.getAndSet(null)?.invoke(FocusResult.FAILED)
        diagRequested.set(false)
        diagCallback.getAndSet(null)?.invoke("Camera disconnected (${cause.message})")
    }

    private fun runSessionLoop(ep: UsbLink.Handle) {
        var failure: Throwable? = null
        try {
            runSession(ep)
        } catch (e: InterruptedException) {
            Log.i(TAG, "CAM_SESSION_INTERRUPTED")
        } catch (t: Throwable) {
            // Any Throwable (incl. OutOfMemoryError) ends in the reconnect path: an uncaught one
            // on the executor thread would kill the whole booth.
            failure = t
        } finally {
            endSession(ep, failure)
        }
    }

    /** Forgets a released handle and hands out the reconnect that waited for it. Guarded by [stateLock]. */
    private fun takeReconnectRequest(released: UsbLink.Handle): Boolean? {
        retiredEndpoints.compareAndSet(released, null)
        if (loopEndpoints.get() != null) return null
        return reconnectAfterLoopExit.also { reconnectAfterLoopExit = null }
    }

    private fun endSession(ep: UsbLink.Handle, failure: Throwable?) {
        // Before the error state is published: it makes the camera list look at the devices again.
        if (failure is CameraNotControllableException) link.reject(ep)
        val wasCurrent = synchronized(stateLock) {
            // Always give the handle up, so a stop() after this point never waits for this loop.
            val current = loopEndpoints.compareAndSet(ep, null) && running.get()
            if (current) {
                _cameraState.value = if (failure == null) CameraState.Disconnected
                else stateForConnectFailure(failure, drivers.usbModeHintRes(ep.vendorId))
            }
            current
        }
        runCatching {
            failPendingWork(failure ?: LocalizedException(R.string.capture_error_disconnected, "camera session ended"))
            link.closeIfActive(ep)
        }
        liveViewRing.fill(null)
        // Together with the release of the handle: a start() or renewal sees either a loop that
        // will reconnect for it, or none at all.
        val reconnect = synchronized(stateLock) { takeReconnectRequest(ep) }
        if (!running.get()) return
        if (wasCurrent) {
            Log.e(TAG, "CAM_SESSION_ERR: ${failure?.message}", failure)
            _liveViewBitmap.value = null
            _faces.value = emptyList()
            _exposureSummary.value = null
            _exposureControls.value = null
            _focusProblems.value = emptySet()
            _health.value = CameraHealth.UNKNOWN
            _looks.value = CameraLooks.NONE
            scheduleReconnect(failure?.let { retryDelayFor(it, timings) } ?: timings.errorRetryMs)
        } else {
            Log.i(TAG, "CAM_STALE_SESSION_EXIT: ${failure?.message}")
            reconnect?.let { connectLoop(it) }
        }
    }

    private fun runSession(ep: UsbLink.Handle) {
        if (!isCurrent(ep)) return
        val transport = link.openTransport(ep)
        val ptp = sessionFactory(transport)
        var transportOk = true
        var driver: CameraDriver? = null
        try {
            runSession(ep, ptp) { driver = it }
        } catch (e: PtpTransportException) {
            transportOk = false
            Log.w(TAG, "PTP_TRANSPORT_FAIL ${transport.describePipes()}: ${e.message}")
            throw e
        } finally {
            if (transportOk) runCatching {
                driver?.followFocus(false)
                ptp.closeSession()
            }
        }
    }

    private fun runSession(ep: UsbLink.Handle, ptp: PtpSession, onDriver: (CameraDriver) -> Unit) {
        ptp.drainAndResetIfNeeded()
        val info = try {
            ptp.getDeviceInfo()
        } catch (e: Exception) {
            Log.w(TAG, "CAM_PTP_RESET: ${e.message}")
            ptp.recoverTransport()
            ptp.getDeviceInfo()
        }
        ptp.openSession(1)
        val active = drivers.open(ep.vendorId, info, ptp)
        val driver = active.driver
        onDriver(driver)
        if (!isCurrent(ep)) return
        pace.pause()
        focusHeldAt = 0
        driver.onWaiting { if (!liveViewPaused) showFrame(driver, ep) }

        fun applyQuality() {
            qualityUpdatePending = false
            tolerant("QUALITY_SET") { driver.setDownloadQuality(desiredOriginalQuality) }
        }
        applyQuality()
        fun applyLook() {
            lookChanged.set(false)
            tolerant("LOOK_SET") { desiredLook.let { (look, skin) -> driver.setLook(look, skin) } }
        }
        applyLook()
        val model = info.model.ifBlank { info.manufacturer }.ifBlank { this.info.displayName }
        val ready = CameraState.Ready(model, CameraTraits(driver.hasLiveView, active.support, driver.canBurst))
        // Re-checked atomically with the write: a detach during the handshake wins.
        if (!publishIfCurrent(ep, ready)) return
        Log.i(TAG, "CAM_SESSION_READY model=$model driver=${active.name} support=${active.support} liveView=${driver.hasLiveView} fw=${info.deviceVersion}")

        // The body keeps a touched point beyond our session (app restart, crash): start without one.
        if (focusPoint == null) focusClearRequested.set(true)

        tolerant("EXPOSURE_READ") { refreshExposure(driver, ep) }
        tolerant("HEALTH_READ") { refreshHealth(driver, ep) }
        if (isCurrent(ep)) _looks.value = driver.looks
        var lastExposureRead = System.currentTimeMillis()

        var emptySince: Long? = null
        var gapLogged = false
        while (isCurrent(ep)) {
            val exposureRequest = pendingExposure.poll()
            if (exposureRequest != null) {
                pace.during("exposure")
                tolerant("EXPOSURE_SET") { driver.setExposure(exposureRequest.first, exposureRequest.second) }
                // The body needs a moment before the new value shows in the dataset.
                Thread.sleep(60)
                refreshExposure(driver, ep)
                lastExposureRead = System.currentTimeMillis()
                continue
            }
            if (pendingCapture.get() == null && System.currentTimeMillis() - lastExposureRead > timings.exposurePollMs) {
                lastExposureRead = System.currentTimeMillis()
                pace.during("exposure read")
                tolerant("FOCUS_SETUP") { checkFocusSettings(driver, ep) }
                tolerant("EXPOSURE_READ") { refreshExposure(driver, ep) }
                tolerant("HEALTH_READ") { refreshHealth(driver, ep) }
            }
            if (qualityUpdatePending) applyQuality()
            if (lookChanged.get()) applyLook()
            if (diagRequested.getAndSet(false)) {
                pace.during("diagnostics")
                val cb = diagCallback.getAndSet(null)
                val text = try {
                    describe(ep, info, active)
                } catch (e: PtpTransportException) {
                    cb?.invoke("Error: ${e.message}")
                    throw e
                } catch (e: Exception) {
                    "Error: ${e.message}"
                }
                Log.i(TAG, "CAM_DIAGNOSTICS\n$text") // also readable afterwards, without the tablet at hand
                cb?.invoke(text)
                continue
            }
            // Before a newer tap, which must not be cancelled with the old one.
            if (focusClearRequested.getAndSet(false)) {
                pace.during("focus clear")
                tolerant("FOCUS_CLEAR") { driver.clearFocusPoint() }
            }
            if (focusRequested.getAndSet(false)) {
                pace.during("focus")
                val cb = focusCallback.getAndSet(null)
                val result = try {
                    when {
                        !driver.hasRemoteFocus -> FocusResult.FIXED_FOCUS
                        driver.focus(focusPoint) -> FocusResult.SUCCESS
                        else -> FocusResult.FAILED
                    }
                } catch (e: PtpTransportException) {
                    cb?.invoke(FocusResult.FAILED)
                    throw e
                } catch (e: Exception) {
                    FocusResult.FAILED
                }
                cb?.invoke(result)
                continue
            }
            val req = pendingCapture.getAndSet(null)
            if (req != null) {
                if (!req.deferred.isActive) continue
                if (!publishIfCurrent(ep, CameraState.Capturing)) {
                    req.deferred.completeExceptionally(LocalizedException(R.string.capture_error_disconnected, "camera disconnected"))
                    break
                }
                try {
                    pace.during("focus")
                    val fired = {
                        pace.during(LiveViewPace.PHOTO)
                        req.onShutterFired()
                    }
                    val shot = ShotRequest(req.useAf, focusPoint, req.onAfState, fired, timings.photoWaitMs)
                    req.deferred.complete(req.take(driver, shot))
                    tolerant("CAPTURE_CLEANUP") { driver.afterCapture() }
                } catch (t: Throwable) {
                    req.deferred.completeExceptionally(t)
                    // Transport-level failures leave the PTP stream in an unknown state.
                    if (t is PtpTransportException || t is InterruptedException || t is Error) throw t
                } finally {
                    publishIfCurrent(ep, ready)
                }
                emptySince = null
                continue
            }

            if (liveViewPaused || !driver.hasLiveView) {
                tolerant("FOCUS_RELEASE") { driver.followFocus(false) }
                focusHeldAt = 0
                pace.pause()
                emptySince = null
                Thread.sleep(100)
                continue
            }

            if (showFrame(driver, ep)) {
                emptySince = null
                if (gapLogged) Log.i(TAG, "LIVE_VIEW_BACK")
                gapLogged = false
                tolerant("FOCUS_FOLLOW") { followFaces(driver, ep) }
                val delayMs = liveViewQuality.frameDelayMs
                if (delayMs > 0) Thread.sleep(delayMs)
            } else {
                val now = System.currentTimeMillis()
                val status = driver.liveViewStatus
                // Normal for a few ms between two frames: only a real gap is worth a log line.
                val since = emptySince ?: now.also { emptySince = it }
                if (!gapLogged && now - since > LIVE_VIEW_GAP_LOG_MS) {
                    gapLogged = true
                    Log.w(TAG, "LIVE_VIEW_EMPTY $status")
                }
                if (now - since > timings.liveViewEmptyMs) {
                    throw IllegalStateException("live view interrupted (no frame for ${now - since} ms, $status)")
                }
                Thread.sleep(25)
            }
        }
    }

    /** Shows the next live-view frame with its faces. @return false if the body has none right now. */
    private fun showFrame(driver: CameraDriver, ep: UsbLink.Handle): Boolean {
        val jpeg = driver.liveViewFrame()?.takeIf { it.size > 4 } ?: return false
        pace.frame()?.let { Log.w(TAG, "LIVE_VIEW_LAG ms=${it.ms} during=${it.during}") }
        decodeLiveView(jpeg, liveViewQuality)?.let { if (isCurrent(ep)) _liveViewBitmap.value = it }
        if (isCurrent(ep)) publishFaces(driver.faces)
        return true
    }

    private fun checkFocusSettings(driver: CameraDriver, ep: UsbLink.Handle) {
        val problems = driver.checkFocusSettings(pointWanted = focusPoint != null)
        if (isCurrent(ep)) _focusProblems.value = problems
    }

    /** Focus on faces; a tapped point decides alone, and holding the focus there would hide the faces. */
    private fun followFaces(driver: CameraDriver, ep: UsbLink.Handle) {
        val now = System.currentTimeMillis()
        val wasHeld = focusHeldAt > 0
        if (driver.followFocus(focusPoint == null && now - facesSeenAt < FOCUS_HOLD_MS)) {
            focusHeldAt = now
        } else if (wasHeld) {
            focusHeldAt = 0
            searchEndedAt = System.currentTimeMillis() // the release takes a moment
            // The face is gone, or a point set on the body took the focus: only now it tells.
            checkFocusSettings(driver, ep)
        }
    }

    /** The body loses a face for single frames (turned head, blink): the marks must not flicker with it. */
    private fun publishFaces(faces: List<FocusArea>) {
        val now = System.currentTimeMillis()
        if (faces.isNotEmpty()) {
            facesSeenAt = now
            _faces.value = faces
            return
        }
        val searching = focusHeldAt > 0 || now - searchEndedAt < FACE_HOLD_MS
        val missingMs = now - facesSeenAt
        if (missingMs > (if (searching) SEARCHING_FACE_HOLD_MS else FACE_HOLD_MS)) {
            _faces.value = emptyList()
        } else if (missingMs > FACE_HOLD_MS) {
            _faces.value = _faces.value.map { it.copy(sharp = false) }
        }
    }

    /** Extras (exposure, quality) must not cost the session; only a broken USB stream does. */
    private inline fun tolerant(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: PtpTransportException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "${what}_FAIL: ${e.message}")
        }
    }

    /** Operator diagnostics; complete enough to write a profile for an unknown model. No serial number. */
    private fun describe(ep: UsbLink.Handle, info: PtpSession.DeviceInfo, active: CameraDrivers.Active): String = buildString {
        fun hex(codes: List<Int>) = codes.joinToString(" ") { it.toString(16) }.ifEmpty { "-" }
        appendLine("${info.manufacturer} ${info.model} fw=${info.deviceVersion}")
        appendLine("USB ${"%04x:%04x".format(Locale.US, ep.vendorId, ep.productId)} driver=${active.name} support=${active.support}")
        appendLine("Extension 0x${info.vendorExtensionId.toString(16)} v${info.vendorExtensionVersion} ${info.vendorExtensionDesc}".trimEnd())
        val clock = java.text.SimpleDateFormat("HH:mm:ss", Locale.US)
        appendLine("Live view lags: " + pace.stalls.joinToString { "${clock.format(java.util.Date(it.atWallClockMs))} ${it.ms} ms (${it.during})" }.ifEmpty { "none" })
        active.driver.diagnostics().takeIf { it.isNotBlank() }?.let(::appendLine)
        appendLine("Operations: ${hex(info.operationsSupported)}")
        appendLine("Events: ${hex(info.eventsSupported)}")
        append("Properties: ${hex(info.propertiesSupported)}")
    }

    private fun decodeLiveView(jpeg: ByteArray, lvq: LiveViewQuality): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = lvq.inSampleSize
            inPreferredConfig = if (lvq.rgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            inMutable = true
        }
        // The slot holds the frame published LIVE_VIEW_RING frames ago, which the UI no longer draws.
        val slot = liveViewRing[liveViewRingIndex]
        if (slot != null && !slot.isRecycled && slot.config == opts.inPreferredConfig) {
            opts.inBitmap = slot
        }
        val bmp = try {
            try {
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
            } catch (e: IllegalArgumentException) {
                // Size/config changed (quality switch): fall back to a fresh allocation.
                opts.inBitmap = null
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
            }
        } catch (oom: OutOfMemoryError) {
            // Memory pressure (e.g. a collage render in parallel): drop this frame and the ring
            // instead of the session; the next frame allocates fresh.
            liveViewRing.fill(null)
            Log.w(TAG, "LIVE_VIEW_OOM_DROP bytes=${jpeg.size}")
            return null
        } ?: return null
        liveViewRing[liveViewRingIndex] = bmp
        liveViewRingIndex = (liveViewRingIndex + 1) % LIVE_VIEW_RING
        return bmp
    }
}
