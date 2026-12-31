package de.optibooth.ui

import de.optibooth.settings.BoothStyle
import de.optibooth.R
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraLooks
import de.optibooth.camera.CameraProviderInfo
import de.optibooth.camera.CameraState
import de.optibooth.camera.CameraTraits
import de.optibooth.camera.FocusProblem
import de.optibooth.camera.FocusArea
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.RemoteTriggerAccess
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

enum class AfStatus { IDLE, FOCUSING, SUCCESS, FAILED, FIXED_FOCUS }

@Immutable
data class AfIndicatorState(
    val xNorm: Float,
    val yNorm: Float,
    val status: AfStatus
)

@Immutable
data class BannerMessage(
    val text: UiText,
    val isError: Boolean = true,
    /** The photo booth crashed: the banner offers to send the report. */
    val offersCrashReport: Boolean = false
)

/** Everything a running capture session (countdown → shots → review) shows on screen. */
@Immutable
data class CaptureUiState(
    val afStatus: AfStatus? = null,
    val afIndicator: AfIndicatorState? = null,
    /** Where the running shot focuses; empty if the camera does not tell. */
    val focusAreas: ImmutableList<FocusArea> = persistentListOf(),
    val countdown: Int? = null,
    val showFlash: Boolean = false,
    val miniPreviewBitmap: Bitmap? = null,
    val miniPreviewFile: File? = null,
    val miniPreviewInteractive: Boolean = false,
    val miniPreviewRemainingSec: Int = 0,
    val isCapturePaused: Boolean = false,
    val canRetakeLastShot: Boolean = false,
    val shotProgressText: UiText? = null,
    val collageShotIndex: Int = 0,
    val collageShotTotal: Int = 0,
    /** Index of the photo that is taken next: the live image shows its frame and its crop. */
    val nextPhoto: Int = 0,
    /** Decides which frames "random" gives the next picture; the live image shows them before. */
    val frameSeed: Long = 0L,
    val flyingPhotoBitmap: Bitmap? = null,
    /** Boomerang recording progress 0..1 while the clip is being recorded. */
    val boomerangRecording: Float? = null,
    /** Boomerang recorded, MP4 being encoded. */
    val boomerangProcessing: Boolean = false,
    /** The boomerang is recorded; losing the camera no longer matters. */
    val boomerangRecorded: Boolean = false,
    /** True from the shutter press until the capture flow ends (countdown, shots, processing). */
    val isCaptureActive: Boolean = false,
    /** The last photo is taken, the finished picture is being made. */
    val isRendering: Boolean = false,
    /** Experimental immersive collage capture; null = classic viewfinder + mini preview. */
    val immersive: ImmersiveCaptureState? = null,
    /** A finished collage fills the screen; null for single photos and clips, which are reviewed small. */
    val collageReview: CollageReview? = null,
    /** The flying photo starts as the full-screen review (collages) instead of the mini preview. */
    val flyingFromFullscreen: Boolean = false
) {
    val keepsScreenAwake: Boolean
        get() = isCaptureActive || countdown != null || isCapturePaused ||
            miniPreviewBitmap != null || flyingPhotoBitmap != null || immersive != null
}

/** Review of a collage: its style can still be changed. */
@Immutable
data class CollageReview(
    val mode: CaptureMode,
    val look: CollageLook,
    /** How long it stays without a touch. */
    val totalSec: Int,
    val qr: Bitmap? = null,
    /** Sharing is on, but the booth has no network: there is no link to show. */
    val isOffline: Boolean = false,
    /** Somebody touched the screen: the time stands still. */
    val isHeld: Boolean = false,
    /** Another style is being made. */
    val isRendering: Boolean = false
)

/**
 * Immersive collage capture: the template fills the screen and the live view sits in the slot
 * of the current shot; after each shot the view travels to the next slot.
 */
@Immutable
data class ImmersiveCaptureState(
    val mode: CaptureMode,
    val shotTotal: Int,
    /** Template with the first [filled] photos and holes for the rest; null while rendering. */
    val base: CollagePreviewResult? = null,
    val filled: Int = 0,
    /** Shot whose slot the view frames (0-based); [shotTotal] = whole collage (reveal). */
    val focusShot: Int = 0,
    /** Live-view stills taken at the shutter, shown in their slot until [base] holds the photo. */
    val frozen: ImmutableMap<Int, Bitmap> = persistentMapOf(),
    /** The saved collage (review). */
    val result: Bitmap? = null,
    val timing: ImmersiveTiming = ImmersiveTiming()
) {
    val isRevealed: Boolean get() = focusShot >= shotTotal
}

/** [qr] null: no network, there is no link to show. */
@Immutable
data class MarkedShare(val count: Int, val qr: Bitmap?)

/** [shotsLeft]: originals that stay behind unless they are to go as well. */
@Immutable
data class DeleteRequest(val files: ImmutableList<File>, val areOriginals: Boolean, val shotsLeft: Int)

@Immutable
data class GalleryUiState(
    val isOpen: Boolean = false,
    /** The unedited shots are on show instead of the finished photos. */
    val showsOriginals: Boolean = false,
    /** What is on show: finished photos or originals. */
    val files: ImmutableList<File> = persistentListOf(),
    /** lastModified per path, read on IO with the listing: image caches key on it after re-saves. */
    val versions: Map<String, Long> = emptyMap(),
    /** Marked for a common action, in the order they were tapped; null: a tap opens the photo. */
    val marked: ImmutableSet<File>? = null,
    /** QR code for all marked photos; null: not on show. */
    val markedShare: MarkedShare? = null,
    /** Waits for the operator to confirm. */
    val deleteRequest: DeleteRequest? = null,
    val selectedFile: File? = null,
    val selectedQr: Bitmap? = null,
    val selectedUrl: String? = null,
    /** Sharing is on, but the booth has no network: there is no link to show. */
    val isOffline: Boolean = false,
    /** Opened from the preview of a photo just taken: "done" leads back to the camera, not to all photos. */
    val fromReview: Boolean = false
)

@Immutable
data class OptiboothUiState(
    val cameraState: CameraState = CameraState.Disconnected,
    /** Traits of the connected body; set together with [cameraState] by [withCamera]. */
    val cameraTraits: CameraTraits = CameraTraits(),
    /** Bumped whenever a frame's adaptive layout changes (live overlay / tiles reload). */
    val frameRevision: Int = 0,
    val frameEditor: FrameEditorUiState? = null,
    val availableFrames: ImmutableList<FrameOption> = persistentListOf(),
    val capture: CaptureUiState = CaptureUiState(),
    val gallery: GalleryUiState = GalleryUiState(),
    val savedCount: Int = 0,
    val bannerMessage: BannerMessage? = null,
    val settings: OptiboothSettings = OptiboothSettings(),
    val showSettings: Boolean = false,
    /** First steps after the installation, or reopened from the settings ([SetupController]). */
    val setup: SetupUiState = SetupUiState(),
    /** False: Android keeps phones from reaching the booth, a QR code would lead nowhere (Android 17 and later). */
    val isNetworkAllowed: Boolean = true,
    /** Share server address and operator links ([ShareLinksController]). */
    val shareLinks: ShareLinksUiState = ShareLinksUiState(),
    val exposureSummary: String? = null,
    /** What to change on the camera so that it focuses on faces. */
    val focusProblems: ImmutableSet<FocusProblem> = persistentSetOf(),
    /** Battery, temperature and memory card of the camera. */
    val cameraHealth: CameraHealth = CameraHealth.UNKNOWN,
    /** Looks the camera can develop itself. */
    val cameraLooks: CameraLooks = CameraLooks.NONE,
    /** Live exposure controls of the active camera (null = not available). */
    val exposureControls: de.optibooth.camera.ExposureState? = null,
    /** Camera diagnostics panel: null = closed; a placeholder while the camera is queried. */
    val ptpDiagnostics: UiText? = null,
    /** Event profiles (built-in + user) and the active one. */
    val profiles: de.optibooth.settings.EventProfilesState = de.optibooth.settings.EventProfilesState(),
    /** Guest network step in front of photo QRs. */
    val guestWifi: GuestWifiUiState = GuestWifiUiState(),
    val availableProviders: ImmutableList<CameraProviderInfo> = persistentListOf(),
    val connectedProviderIds: ImmutableSet<String> = persistentSetOf(),
    val activeProviderInfo: CameraProviderInfo? = null,
    val showSupportedDevices: Boolean = false,
    val showLicenses: Boolean = false,
    /** Newest lines of the app log, oldest first; null = viewer closed. */
    val appLog: ImmutableList<String>? = null,
    val collageEditor: CollageEditorUiState = CollageEditorUiState(),
    /** Free space and last crash; loaded when settings open. */
    val systemStatus: SystemStatus? = null,
    /** Free space, checked after every photo; null until then. */
    val freeBytes: Long? = null,
    /** App storage in use; loaded when settings open. */
    val storageUsageBytes: Long? = null,
    /** The photos are moving to another place or being restored. */
    val photosBusy: Boolean = false,
    /** Non-null while the operator PIN is requested before opening settings. */
    val pinPrompt: PinPromptState? = null,
    /** Chosen on the booth screen when the settings opened, if it was not the start: they offer to keep it. */
    val screenStyle: BoothStyle? = null
) {
    fun withCamera(state: CameraState): OptiboothUiState = copy(cameraState = state, cameraTraits = cameraTraits.after(state))

    /** [settings] limited to what the connected camera can do: what the booth screen shows and captures. */
    val boothSettings: OptiboothSettings get() = settings.servedBy(cameraTraits)

    val isMirrored: Boolean get() = settings.mirrorPhotos

    /** The launch screen may open: before that a camera that is still starting would look like a lost one. */
    fun hasSomethingToShow(hasPicture: Boolean): Boolean = when (cameraState) {
        is CameraState.Ready -> hasPicture || !cameraTraits.hasLiveView
        is CameraState.Error -> true
        else -> false
    }

    val showSetup: Boolean get() = setup.isOpen

    /** The first photo is taken on the real booth screen: the setup makes way until it is there. */
    val isSetupInFront: Boolean get() = showSetup && !capture.keepsScreenAwake

    /** The diagnostics have arrived (not the "reading" placeholder). */
    val canShareDiagnostics: Boolean get() = ptpDiagnostics is UiText.Plain

    /** True when the live view is the screen in front (no overlay, dialog or editor). The diagnostics are part of the settings. */
    val isLiveViewInFront: Boolean
        get() = !showSetup && !showSettings && !gallery.isOpen && !collageEditor.isOpen && frameEditor == null &&
            pinPrompt == null && !showSupportedDevices && !showLicenses && appLog == null

    /** The attract slideshow only replaces a running viewfinder, never the connection dialog or settings. */
    val isAttractAllowed: Boolean
        get() = isLiveViewInFront && cameraState is CameraState.Ready && !keepsScreenAwake

    val isStorageFull: Boolean get() = freeBytes != null && freeBytes < CaptureSessionController.MIN_FREE_STORAGE_BYTES

    /** What the operator has to know about the storage before guests can take no more photos. */
    val storageWarning: UiText?
        get() = when {
            isStorageFull -> UiText.Res(R.string.settings_status_storage_full_short)
            freeBytes != null && freeBytes < CaptureSessionController.LOW_STORAGE_BYTES -> UiText.Res(R.string.banner_storage_full)
            else -> null
        }

    /**
     * How long nobody has to touch the screen until the booth is made ready for the next guests:
     * whoever walks away leaves the gallery, a photo or the unlocked settings open. null: nothing to do.
     */
    val idleReturnMs: Long?
        get() = when {
            collageEditor.isSaving -> null
            collageEditor.isOpen -> IDLE_EDITOR_MS
            // A new install waits for its operator; reopened, the setup is as open as the settings.
            showSetup -> IDLE_SETTINGS_MS.takeUnless { settings.setupPending }
            showSettings || frameEditor != null || showSupportedDevices || showLicenses || appLog != null -> IDLE_SETTINGS_MS
            gallery.isOpen || pinPrompt != null -> IDLE_GUEST_MS
            capture.countdown != null && capture.isCapturePaused -> IDLE_PAUSE_MS
            settings.hasGuestStyle && !keepsScreenAwake -> settings.attractIdleSec * 1000L
            else -> null
        }

    /**
     * Phones need the booth's network now: a QR code is on the screen or a web page is switched on.
     * Only then is Android's permission for it asked for, so that the question explains itself.
     */
    val servesPhones: Boolean
        get() = !showSetup && (
            gallery.selectedQr != null || settings.frameUploadWebEnabled ||
                settings.remoteTriggerAccess != RemoteTriggerAccess.OFF ||
                (settings.httpShareEnabled && (settings.photoWallEnabled || settings.galleryIndexEnabled))
            )

    /** The power saver must not black out while a session or an editor is in progress. */
    val keepsScreenAwake: Boolean
        get() = showSetup || capture.keepsScreenAwake || collageEditor.isOpen || frameEditor != null

    // Flattened read accessors; prefer passing [capture] / [gallery] to composables so they
    // only recompose when their slice changes.
    val countdown: Int? get() = capture.countdown
    val isCapturePaused: Boolean get() = capture.isCapturePaused
    val canRetakeLastShot: Boolean get() = capture.canRetakeLastShot
    val isCaptureActive: Boolean get() = capture.isCaptureActive
    val showGallery: Boolean get() = gallery.isOpen
    val galleryFiles: ImmutableList<File> get() = gallery.files
    val galleryVersions: Map<String, Long> get() = gallery.versions
    val selectedGalleryFile: File? get() = gallery.selectedFile
    val selectedGalleryQr: Bitmap? get() = gallery.selectedQr
    val selectedGalleryUrl: String? get() = gallery.selectedUrl
    val serverIp: String? get() = shareLinks.serverIp
    val frameUploadQr: Bitmap? get() = shareLinks.frameUploadQr
    val frameUploadUrl: String? get() = shareLinks.frameUploadUrl
    val galleryQr: Bitmap? get() = shareLinks.galleryQr
    val galleryUrl: String? get() = shareLinks.galleryUrl
    val remoteTriggerQr: Bitmap? get() = shareLinks.remoteTriggerQr
    val remoteTriggerUrl: String? get() = shareLinks.remoteTriggerUrl
    val wallQr: Bitmap? get() = shareLinks.wallQr
    val wallUrl: String? get() = shareLinks.wallUrl
}

@Immutable
data class ShareLinksUiState(
    /** "ip:port" of the share server, null without WLAN/hotspot. */
    val serverIp: String? = null,
    val frameUploadQr: Bitmap? = null,
    val frameUploadUrl: String? = null,
    val galleryQr: Bitmap? = null,
    val galleryUrl: String? = null,
    /** Operator QR/link for the web remote shutter; null while it is off. */
    val remoteTriggerQr: Bitmap? = null,
    val remoteTriggerUrl: String? = null,
    /** Operator QR/link for the photo wall; null while it is off. */
    val wallQr: Bitmap? = null,
    val wallUrl: String? = null
)

@Immutable
data class SystemStatus(
    val freeBytes: Long,
    val lastCrash: de.optibooth.diagnostics.CrashReport?
) {
    val storageLow: Boolean get() = freeBytes < CaptureSessionController.LOW_STORAGE_BYTES
    val storageFull: Boolean get() = freeBytes < CaptureSessionController.MIN_FREE_STORAGE_BYTES
}

@Immutable
data class PinPromptState(
    val wrongAttempts: Int = 0,
    /** Wall-clock end of the wrong-PIN backoff; null = may try now. */
    val lockedUntilMs: Long? = null,
    /** A submitted PIN is being checked (PBKDF2 runs off the main thread). */
    val verifying: Boolean = false
)

sealed interface OptiboothEvent {
    /**
     * Camera runtime permission. [userInitiated] = the operator tapped/picked something: a
     * permanently denied permission then leads to the app settings; automatic requests (cold
     * start) stay silent in that case instead of popping a dialog on every launch.
     */
    data class RequestCameraPermission(val userInitiated: Boolean) : OptiboothEvent
    data object PickCustomOverlay : OptiboothEvent
    /** A phone ended blackout and slideshow. */
    data object WakeScreen : OptiboothEvent
    data object PickGalleryPhoto : OptiboothEvent
    /** Plain system share sheet for one photo or several. */
    data class SharePhotos(val files: List<File>) : OptiboothEvent
    /** Android's permission to be reached by phones in the network (Android 17 and later). */
    data object RequestLocalNetworkPermission : OptiboothEvent
    /** Android's page of the app, to allow what was denied for good. */
    data object OpenAppSettings : OptiboothEvent
    /** The operator's guide in the browser. */
    data object OpenGuide : OptiboothEvent
    /** A mail to the developer in the mail app; [camera]: the connected model, [crash]: report to add. */
    data class SendFeedback(val camera: String?, val crash: String? = null) : OptiboothEvent
    /** Runtime permission for the app-owned guest hotspot (NEARBY_WIFI_DEVICES / location). */
    data object RequestWifiPermission : OptiboothEvent
    /** SAF "create document" for a profile export with this suggested file name. */
    data class CreateProfileDocument(val suggestedName: String) : OptiboothEvent
    /** SAF "open document" for a profile import. */
    data object OpenProfileDocument : OptiboothEvent
    /** Folder picker for the photos of an earlier installation. */
    data object PickPhotoFolder : OptiboothEvent
    /** Plain-text share (crash report to the operator's messenger/mail). */
    data class ShareText(val subject: UiText, val text: String) : OptiboothEvent
}

/**
 * Synchronous read/write view on one slice of the screen state. Controllers own their slice
 * without a second StateFlow (no extra dispatch, no merge latency).
 */
internal class SubState<T>(
    private val read: () -> T,
    private val write: ((T) -> T) -> Unit
) {
    val value: T get() = read()
    fun update(transform: (T) -> T) = write(transform)

    companion object {
        /** A slice that is not part of a screen state (controller tests). */
        fun <T> detached(initial: T): SubState<T> {
            val holder = MutableStateFlow(initial)
            return SubState({ holder.value }, { transform -> holder.update(transform) })
        }
    }
}

/** Long enough to join the Wi-Fi and load a photo. */
private const val IDLE_GUEST_MS = 90_000L
private const val IDLE_PAUSE_MS = 180_000L
/** The operator may walk to the camera and back. */
private const val IDLE_SETTINGS_MS = 300_000L
/** Closing loses the edits, the photos stay. */
private const val IDLE_EDITOR_MS = 600_000L
