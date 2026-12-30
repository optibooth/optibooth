package de.optibooth.camera

import android.graphics.Bitmap
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CameraLook
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.SkinSmoothing
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.OverlayRenderer

/**
 * Progress and result events emitted during a single or multi-shot photo capture.
 */
sealed interface CaptureEvent {
    data class ShotProgress(val index: Int, val total: Int) : CaptureEvent
    data class InterShotCountdown(val seconds: Int?) : CaptureEvent
    data class AfState(val locked: Boolean?, val areas: List<FocusArea> = emptyList()) : CaptureEvent
    data object ShutterFired : CaptureEvent
    data class IntermediateShot(val bitmap: Bitmap) : CaptureEvent
    /** Immersive capture: template base with the first [filled] shots and holes for the rest. */
    data class CollageProgress(val base: CollagePreviewResult, val filled: Int) : CaptureEvent
    data class ShotRetaken(val index: Int) : CaptureEvent
    /** Photo [index] of a collage failed and is taken again; the earlier ones are kept. */
    data class ShotFailed(val index: Int) : CaptureEvent
    /** The collage was not finished; its first [count] photos are now photos of their own. */
    data class ShotsKept(val count: Int) : CaptureEvent
    data class Completed(val result: Result<File>) : CaptureEvent
    /** Boomerang: recording progress 0..1, or null once recording ended and the clip is encoded. */
    data class Recording(val progress: Float?) : CaptureEvent

    /** Boomerang: all pictures are there, the camera is not needed any more. */
    data object Recorded : CaptureEvent
}


/**
 * Camera control: provider selection and lifecycle, live view, exposure, focus and capture.
 * Photo files are [de.optibooth.storage.PhotoLibrary]'s, collage editing is
 * [de.optibooth.collage.CollageService]'s.
 */
interface CameraController {
    val availableProviders: List<CameraProviderInfo>
    val connectedProviderIds: StateFlow<Set<String>>
    val cameraState: StateFlow<CameraState>
    val liveViewBitmap: StateFlow<Bitmap?>
    val exposureSummary: StateFlow<String?>

    /** Faces the active camera follows in the live view; empty if it sees none or does not tell. */
    val faces: StateFlow<List<FocusArea>> get() = NO_FACES

    /** What the operator has to change on the active camera so that it focuses on faces. */
    val focusProblems: StateFlow<Set<FocusProblem>> get() = NO_FOCUS_PROBLEMS

    /** Battery, temperature and memory card of the active camera. */
    val cameraHealth: StateFlow<CameraHealth> get() = NO_CAMERA_HEALTH

    /** Looks the active camera can develop itself. */
    val cameraLooks: StateFlow<CameraLooks> get() = NO_CAMERA_LOOKS
    val activeProviderInfo: StateFlow<CameraProviderInfo>
    val capturePaused: StateFlow<Boolean>

    /** Exposure controls of the active provider; null while unknown/unsupported. */
    val exposureControls: StateFlow<ExposureState?>
        get() = kotlinx.coroutines.flow.MutableStateFlow(null)

    fun setExposure(param: ExposureParam, value: Long) {}

    fun setCapturePaused(paused: Boolean)

    /** Pauses live-view frames (blackout, app in background) without dropping the camera session. */
    fun setLiveViewPaused(paused: Boolean) {}

    /**
     * App visibility. Backgrounded: release the camera (USB session, CameraX) so it neither drains
     * the battery nor goes stale. Foreground: restart or nudge the active provider.
     */
    fun setInForeground(foreground: Boolean) {
        if (foreground) wakeUpIfStale()
    }

    fun requestRetakeLastShot()

    fun start(initialProviderId: String = UsbCameraProvider.ID)
    fun stop()
    fun setProvider(providerId: String)
    fun setDownloadQuality(original: Boolean)
    fun setLiveViewQuality(quality: LiveViewQuality)

    /** null = leave it as it is set on the camera. */
    fun setCameraLook(look: CameraLook?, skin: SkinSmoothing?) {}
    suspend fun triggerFocus(xNorm: Float? = null, yNorm: Float? = null): FocusResult
    suspend fun requestDiagnostics(): String
    fun forceReconnect()

    /**
     * Idempotent wake-up for the currently active provider: force a reconnect if the camera
     * is not actively streaming. Intended for lifecycle resume paths (Activity.onStart,
     * returning from gallery/photo viewer) where the USB session may have silently stalled.
     */
    fun wakeUpIfStale()

    fun onUsbAttachedIntent()

    /** From the start of the countdown to the last photo: no restart of the camera that can wait. */
    fun setSessionRunning(running: Boolean) {}

    /** Should the running collage be broken off: keep its photos. A guest who cancels does not want them. */
    fun keepShotsWhenCancelled() {}

    /** A photo follows in about half a second: a chance to get the exposure ready. Never a promise. */
    fun expectPhotoSoon() {}

    fun capturePhoto(
        frameId: String,
        frameText: String = OverlayRenderer.DEFAULT_FRAME_TEXT,
        afBeforeShutter: Boolean = true,
        mirrorPhoto: Boolean = true,
        mode: CaptureMode = CaptureMode.SINGLE,
        quality: PhotoQuality = PhotoQuality.LOW,
        collageConfig: CollageConfig = CollageConfig(footerText = frameText),
        outputFormat: OutputFormat = OutputFormat.JPEG,
        maxFileSizeBytes: Int = 0,
        interShotSec: Int = 2,
        /** > 0: immersive capture, emit [CaptureEvent.CollageProgress] bases of this long side instead of [CaptureEvent.IntermediateShot]. */
        collageBaseMaxPx: Int = 0,
        /** Boomerangs of photos in quick succession, where the camera can; otherwise of the live view. */
        burstBoomerang: Boolean = true,
        /** How long a boomerang is recorded. */
        boomerangMs: Long = 2_000L
    ): Flow<CaptureEvent>
}
