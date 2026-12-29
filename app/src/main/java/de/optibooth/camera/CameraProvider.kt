package de.optibooth.camera

import android.graphics.Bitmap
import androidx.annotation.StringRes
import de.optibooth.settings.CameraLook
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.SkinSmoothing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

enum class FocusResult {
    SUCCESS,
    FAILED,
    FIXED_FOCUS
}

sealed interface CameraState {
    data object Disconnected : CameraState
    data object Connecting : CameraState
    data class Ready(val model: String, val traits: CameraTraits = CameraTraits()) : CameraState
    data object Capturing : CameraState
    data class Error(
        val message: String,
        val reason: CameraErrorReason = CameraErrorReason.GENERIC,
        /** What the operator has to change on this camera (e.g. the vendor's USB menu path). */
        @param:StringRes val hintRes: Int? = null
    ) : CameraState
}

/** What the connected body can do, as far as the UI has to know. */
data class CameraTraits(
    /** False for bodies driven by standard PTP only: photos work, but there is no viewfinder. */
    val hasLiveView: Boolean = true,
    val support: CameraSupport = CameraSupport.TESTED,
    /** Takes many photos a second, see [CameraProvider.captureBurst]. */
    val canBurst: Boolean = false,
    /** Camera of the phone or tablet itself: photos do not have to come over a cable. */
    val isBuiltIn: Boolean = false
)

/** How well the app knows the connected body; decided by the driver lookup (model, vendor, generic). */
enum class CameraSupport {
    /** Checked on real hardware. */
    TESTED,

    /** The vendor's protocol is known, this model has not been checked. */
    VENDOR,

    /** Unknown vendor: standard PTP only. */
    GENERIC
}

/** Machine-readable cause so the UI can offer the one action that resolves it. */
enum class CameraErrorReason {
    GENERIC,
    CAMERA_PERMISSION,
    USB_PERMISSION_DENIED,
    USB_WRONG_MODE,
    NOT_FOUND,
    /** Another app has the built-in camera. */
    CAMERA_IN_USE,
    START_FAILED
}

/** What kind of camera a provider drives; the UI picks icons and wording from this, never from ids. */
enum class CameraKind { USB_PTP, FRONT, BACK }

data class CameraProviderInfo(
    val id: String,
    val displayName: String,
    val requiresUsb: Boolean,
    val requiresCameraPermission: Boolean,
    val kind: CameraKind,
    /**
     * Preference when the booth picks a camera on its own (lower = preferred): provider order,
     * startup fallback and picker lists sort by it instead of relying on DI set order.
     */
    val priority: Int
) {
    companion object {
        const val PRIORITY_EXTERNAL = 0
        const val PRIORITY_FRONT = 10
        const val PRIORITY_BACK = 20
    }
}

/**
 * Abstraction layer for any camera source (USB-PTP, On-Board Camera2, future UVC/IP/etc.).
 * Providers only supply Live-View frames, AF/Diagnostics, and raw single-shot JPEG bytes;
 * multi-shot collages, overlays, mirroring, and storage are handled uniformly by CameraRepository.
 */
private val NO_EXPOSURE: StateFlow<ExposureState?> = kotlinx.coroutines.flow.MutableStateFlow(null)

interface CameraProvider {
    val info: CameraProviderInfo
    val cameraState: StateFlow<CameraState>
    val liveViewBitmap: StateFlow<Bitmap?>
    val exposureSummary: StateFlow<String?>

    /** Faces the camera follows in the live view, for the marks on it. */
    val faces: StateFlow<List<FocusArea>> get() = NO_FACES

    /** What the operator has to change on the camera so that it focuses on faces. */
    val focusProblems: StateFlow<Set<FocusProblem>> get() = NO_FOCUS_PROBLEMS

    /** Battery, temperature and memory card of the camera body. */
    val health: StateFlow<CameraHealth> get() = NO_CAMERA_HEALTH

    /** Looks the camera body can develop itself. */
    val looks: StateFlow<CameraLooks> get() = NO_CAMERA_LOOKS

    fun start()
    fun stop()
    fun forceReconnect()

    /**
     * Self-healing reconnect requested by the repository's watchdog (stalled live view, stuck
     * connecting). Unlike [forceReconnect] it is not a user action: it must not re-open a
     * permission dialog the user declined.
     */
    fun recoverStalled() = forceReconnect()

    /**
     * Idempotent wake-up: if the provider is running but not currently [CameraState.Ready] /
     * [CameraState.Capturing], trigger a fresh reconnect. Safe to call repeatedly from
     * lifecycle callbacks (e.g. Activity.onStart, gallery close). Does nothing when the
     * provider is already streaming healthy frames or has not been started yet.
     */
    fun wakeUpIfStale() {
        when (cameraState.value) {
            is CameraState.Ready, is CameraState.Capturing -> Unit
            else -> forceReconnect()
        }
    }

    /** Controllable exposure parameters; null while unknown or unsupported. */
    val exposureControls: StateFlow<ExposureState?> get() = NO_EXPOSURE

    /** Requests a new value for [param] (one of [ExposureControl.options]); applied asynchronously. */
    fun setExposure(param: ExposureParam, value: Long) {}

    fun setDownloadQuality(original: Boolean)
    fun setLiveViewQuality(quality: LiveViewQuality)

    /** One of [looks]; null = leave it as it is set on the body. Kept for later connections. */
    fun setLook(look: CameraLook?, skin: SkinSmoothing?) {}

    /**
     * Stops producing live-view frames while keeping the camera session open (power-saver
     * blackout, fullscreen overlays). Capture/AF requests keep working.
     */
    fun setLiveViewPaused(paused: Boolean) {}

    /** Focuses on a point, or without one where the camera sees fit (faces). */
    fun triggerFocus(xNorm: Float?, yNorm: Float?, onResult: (FocusResult) -> Unit)

    /** Forgets the point of the last [triggerFocus]: the next guests stand somewhere else. */
    fun clearFocusPoint() {}
    fun requestDiagnostics(onResult: (String) -> Unit)
    fun onUsbAttachedIntent() {}

    /**
     * True iff the underlying hardware is currently detectable (USB device enumerated,
     * lens-facing camera exists). Independent of whether the provider is active/started.
     */
    fun isPhysicallyConnected(): Boolean = true

    /** From the start of the countdown to the last photo: no restart of the camera that can wait. */
    fun setSessionRunning(running: Boolean) {}

    /** A photo follows in about half a second: a chance to get the exposure ready. Never a promise. */
    fun expectPhotoSoon() {}

    /**
     * Captures one raw JPEG frame. Suspends until the shot is finished or cancellation
     * aborts the underlying request. Throws on failure.
     */
    suspend fun captureRawShot(
        useAf: Boolean,
        onAfState: (AfUpdate) -> Unit,
        onShutterFired: () -> Unit
    ): ByteArray

    /**
     * Photos in quick succession for [durationMs], handed over one by one as they arrive (called on
     * the camera thread). Only with [CameraTraits.canBurst].
     */
    suspend fun captureBurst(durationMs: Long, useAf: Boolean, onShutterFired: () -> Unit, onPhoto: (ByteArray) -> Unit) {
        throw UnsupportedOperationException("no burst")
    }

    /**
     * Keeps live view flowing during pauses between multi-shot collage captures.
     */
    suspend fun pauseBetweenShots(durationMs: Long) {
        delay(durationMs)
    }
}
