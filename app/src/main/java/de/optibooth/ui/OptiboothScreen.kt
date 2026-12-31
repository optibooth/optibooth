package de.optibooth.ui

import de.optibooth.ui.components.LiveFrames
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.render.CollagePreviewResult
import de.optibooth.ui.components.CollagePicker
import de.optibooth.ui.components.CollageReviewOverlay
import de.optibooth.ui.components.FrameChoice
import de.optibooth.ui.components.FramedTemplateLoader
import de.optibooth.ui.components.TemplateLoader
import de.optibooth.ui.components.TemplateStageLoader
import de.optibooth.ui.components.nextFrameId
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.optibooth.R
import de.optibooth.camera.CameraState
import de.optibooth.camera.FocusArea
import de.optibooth.render.CollageTemplates
import de.optibooth.render.frame.FrameAnchor
import de.optibooth.render.frame.FrameFit
import de.optibooth.settings.CaptureMode
import de.optibooth.ui.components.AppLogDialog
import de.optibooth.ui.components.AdminPinDialog
import de.optibooth.ui.components.CaptureAndCountdownOverlays
import de.optibooth.ui.components.ImmersiveCollageLayer
import de.optibooth.ui.components.LicensesDialog
import de.optibooth.ui.components.LiveViewStage
import de.optibooth.ui.components.LookAndFxQuickControl
import de.optibooth.ui.components.MiniPreviewAndFlyOverlay
import de.optibooth.ui.components.StatusBannerOverlay
import de.optibooth.ui.components.SupportedDevicesDialog
import de.optibooth.ui.components.TopStatusAndQuickMenu
import de.optibooth.ui.components.inertUnderModal
import de.optibooth.ui.components.textOnFrame
import de.optibooth.render.frame.TemplateFrames
import de.optibooth.ui.setup.SetupOverlay
import java.io.File
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

sealed interface OptiboothAction {
    data object ShutterClick : OptiboothAction
    data object CancelCountdown : OptiboothAction
    data object ToggleCapturePause : OptiboothAction
    data object RetakeLastShot : OptiboothAction
    data class SelectCaptureMode(val mode: CaptureMode) : OptiboothAction
    data class SelectCollageStyle(val style: CollageStyle) : OptiboothAction

    data class SelectCollageColor(val color: CollageColor?) : OptiboothAction

    /** Of the template at hand, see [FrameChoice.select]. */
    data class SelectFrame(val frameId: String) : OptiboothAction
    data class SelectFrameColor(val color: CollageColor?) : OptiboothAction
    data class SelectBoomerangLength(val seconds: Int) : OptiboothAction
    data class SelectMosaicColumns(val columns: Int) : OptiboothAction

    /** The collage on the review screen in another look. */
    data class RestyleCollage(val look: CollageLook) : OptiboothAction

    /** Somebody touched the review of a collage. */
    data object HoldReview : OptiboothAction
    data object DismissReview : OptiboothAction
    /** Tap on the live image, normalized to the displayed (possibly mirrored) image, 0..1. */
    data class LiveViewTap(val xNorm: Float, val yNorm: Float) : OptiboothAction
    data object ToggleMirror : OptiboothAction
    data object MiniPreviewClick : OptiboothAction
    data object OpenSettings : OptiboothAction
    data object CloseSettings : OptiboothAction
    data object OpenSetup : OptiboothAction
    /** [completed]: went through to the end instead of skipping. */
    data class FinishSetup(val completed: Boolean) : OptiboothAction
    data class GoToSetupStep(val step: SetupStep) : OptiboothAction
    /** The first photo, taken during the setup. */
    data object TakeSetupPhoto : OptiboothAction
    data object OpenGuide : OptiboothAction
    data object SendFeedback : OptiboothAction
    data object SendCrashReport : OptiboothAction
    /** Phones may not reach the booth yet: ask Android. */
    data object AllowNetwork : OptiboothAction
    /** Android's page of the app: everything there is for the operator. */
    data object OpenAppSettings : OptiboothAction
    data object OpenSupportedDevices : OptiboothAction
    data object CloseSupportedDevices : OptiboothAction
    data object OpenLicenses : OptiboothAction
    data object CloseLicenses : OptiboothAction
    data object OpenPtpDiagnostics : OptiboothAction
    data object ClosePtpDiagnostics : OptiboothAction
    data object SharePtpDiagnostics : OptiboothAction
    /** Settings change as a transform of the latest settings (never a full, possibly stale copy). */
    data class UpdateSettings(val transform: SettingsTransform) : OptiboothAction
    /** New operator link for the web remote shutter; the old QR stops working. */
    data object RenewRemoteTriggerLink : OptiboothAction
    /** New photo-wall link; screens with the old QR stop updating. */
    data object RenewFrameUploadLink : OptiboothAction
    data object RevokeAllLinks : OptiboothAction
    data object RenewWallLink : OptiboothAction
    /** Restart the app-owned guest hotspot after a failure. */
    data object RetryGuestHotspot : OptiboothAction
    data class ApplyProfile(val id: String) : OptiboothAction
    data class SaveProfileAs(val name: String) : OptiboothAction
    data object UpdateActiveProfile : OptiboothAction
    /** Drops the unsaved changes of a profile. */
    data class DiscardProfileChanges(val id: String) : OptiboothAction
    data class RenameProfile(val id: String, val name: String) : OptiboothAction
    data class DeleteProfile(val id: String) : OptiboothAction
    data class ExportProfile(val id: String) : OptiboothAction
    data object ImportProfile : OptiboothAction
    data object RestorePhotos : OptiboothAction
    data object ShareCrashReport : OptiboothAction
    data object DismissCrashReport : OptiboothAction

    /** Also refreshes an open viewer. */
    data object OpenAppLog : OptiboothAction
    data object CloseAppLog : OptiboothAction
    data object ShareAppLog : OptiboothAction
    data object ClearAppLog : OptiboothAction
    data class SetExposure(val param: de.optibooth.camera.ExposureParam, val value: Long) : OptiboothAction
    /** The operator asked for the camera permission (button on the camera-error screen). */
    data object RequestCameraPermission : OptiboothAction
    /** Explicit camera choice: switches now and is reopened on later starts while plugged in. */
    data class SelectCamera(val providerId: String) : OptiboothAction
    data object PickCustomOverlay : OptiboothAction
    data class DeleteCustomOverlay(val frameId: String) : OptiboothAction
    data object ForceReconnect : OptiboothAction
    data object OpenGallery : OptiboothAction
    data object CloseGallery : OptiboothAction
    data object DismissBanner : OptiboothAction
    data object ImportGalleryPhoto : OptiboothAction
    data class ShowOriginals(val originals: Boolean) : OptiboothAction
    data class SelectGalleryPhoto(val file: File?) : OptiboothAction
    data class MarkPhotos(val on: Boolean) : OptiboothAction
    data class ToggleMarked(val files: List<File>) : OptiboothAction
    /** Leads to a question first; [DeletePhotos] is the answer. */
    data class AskToDelete(val files: List<File>) : OptiboothAction
    data object CancelDelete : OptiboothAction
    data class DeletePhotos(val files: List<File>, val withShots: Boolean = false) : OptiboothAction
    data class SharePhotos(val files: List<File>) : OptiboothAction
    /** One QR code for all of them. */
    data class ShowQrOf(val files: List<File>) : OptiboothAction
    data object CloseQr : OptiboothAction
    data class CollageOf(val files: List<File>) : OptiboothAction
    data class SubmitAdminPin(val pin: String) : OptiboothAction
    data object DismissAdminPin : OptiboothAction
    /** null removes the PIN. */
    data class SetAdminPin(val pin: String?) : OptiboothAction
    data object DeleteAllPhotos : OptiboothAction
    data class OpenCollageEditor(val initialPhoto: File? = null) : OptiboothAction
    data class CollageEditor(val action: CollageEditorAction) : OptiboothAction
    data class OpenFrameEditor(val frameId: String) : OptiboothAction
    data object CloseFrameEditor : OptiboothAction
    data class SelectFramePart(val partId: String) : OptiboothAction
    data class UpdateFramePart(val partId: String, val anchor: FrameAnchor?, val fit: FrameFit?) : OptiboothAction
    data object RedetectFrame : OptiboothAction
}

@Composable
fun OptiboothScreen(
    state: OptiboothUiState,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    facesFlow: StateFlow<List<FocusArea>>,
    onAction: (OptiboothAction) -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onLoadTemplatePreview: TemplateLoader,
    liveFrames: LiveFrames = LiveFrames.None,
    onLoadLiveTemplatePreview: FramedTemplateLoader = { mode, look, title, _ -> onLoadTemplatePreview(mode, look, title) },
    onLoadTemplatePrint: FramedTemplateLoader = { mode, look, title, _ -> onLoadTemplatePreview(mode, look, title) },
    onLoadTemplateStage: TemplateStageLoader = { _, _, _, _ -> null },
    onTemplatePicker: suspend (open: Boolean) -> Unit = {},
    /** Slideshow or blackout in front: nobody is there any more. */
    isResting: Boolean = false
) {
    var rootW by remember { mutableFloatStateOf(1920f) }
    var rootH by remember { mutableFloatStateOf(1080f) }
    var galleryTargetX by remember { mutableFloatStateOf(1600f) }
    var galleryTargetY by remember { mutableFloatStateOf(60f) }
    var miniPreviewX by remember { mutableFloatStateOf(1650f) }
    var miniPreviewY by remember { mutableFloatStateOf(900f) }
    var modeExpanded by remember { mutableStateOf(false) }
    var statusMenuExpanded by remember { mutableStateOf(false) }
    var fxExpanded by remember { mutableStateOf(false) }

    // The look sheet is a window of its own: it would stay above the slideshow and come back after a photo.
    val isSessionRunning = state.capture.keepsScreenAwake
    LaunchedEffect(isResting, isSessionRunning) {
        if (isResting || isSessionRunning) {
            fxExpanded = false
            statusMenuExpanded = false
        }
        if (isResting) modeExpanded = false
    }

    // The picker shows its thumbnails once the picture for them is there.
    var pickerReady by remember { mutableStateOf(false) }
    LaunchedEffect(modeExpanded) {
        if (modeExpanded || pickerReady) onTemplatePicker(modeExpanded)
        pickerReady = modeExpanded
    }

    val density = LocalDensity.current
    val isCompactWidth = with(density) { rootW < 600.dp.toPx() }

    // Kiosk: Back on the live view must not leave the booth. Registered first = lowest priority,
    // so every overlay's own handler still wins.
    BackHandler(enabled = state.settings.kioskModeEnabled) {}

    BackHandler(enabled = !state.collageEditor.isOpen && (fxExpanded || statusMenuExpanded || modeExpanded || state.countdown != null || state.capture.isCaptureActive || state.capture.collageReview != null || state.showGallery || state.showSettings || state.showSupportedDevices || state.showLicenses || state.appLog != null)) {
        when {
            state.countdown != null -> onAction(OptiboothAction.CancelCountdown)
            fxExpanded -> fxExpanded = false
            statusMenuExpanded -> statusMenuExpanded = false
            modeExpanded -> modeExpanded = false
            state.appLog != null -> onAction(OptiboothAction.CloseAppLog)
            state.showLicenses -> onAction(OptiboothAction.CloseLicenses)
            state.showSupportedDevices -> onAction(OptiboothAction.CloseSupportedDevices)
            state.showSettings -> onAction(OptiboothAction.CloseSettings)
            state.showGallery -> onAction(OptiboothAction.CloseGallery)
            state.capture.isCaptureActive -> Unit // the photo is being taken: leaving now would lose it
            state.capture.collageReview != null -> onAction(OptiboothAction.DismissReview)
        }
    }

    // In-window overlays stack in this order; everything below the topmost one is removed from
    // the accessibility tree so screen readers can't wander behind it.
    val frameEditorOpen = state.frameEditor != null
    val aboveSettings = frameEditorOpen || state.showSupportedDevices || state.showLicenses || state.appLog != null
    val aboveEditors = state.showSettings || aboveSettings
    val aboveGallery = state.collageEditor.isOpen || aboveEditors
    val aboveLiveView = state.isSetupInFront || state.showGallery || aboveGallery

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onGloballyPositioned { coords ->
                rootW = coords.size.width.toFloat()
                rootH = coords.size.height.toFloat()
            }
    ) {
        Box(modifier = Modifier.fillMaxSize().inertUnderModal(aboveLiveView)) {
            val settings = state.boothSettings
            val hasLiveView = state.cameraTraits.hasLiveView
            val nextPhoto = state.capture.nextPhoto
            val liveFrameId = remember(settings, state.availableFrames, nextPhoto, state.capture.frameSeed) {
                nextFrameId(settings, state.availableFrames, settings.captureMode, state.capture.frameSeed, nextPhoto)
            }
            LiveViewStage(
                liveViewBitmapFlow = liveViewBitmapFlow,
                facesFlow = facesFlow,
                cameraState = state.cameraState,
                hasLiveView = hasLiveView,
                countdownRunning = state.capture.countdown != null,
                isMirrored = state.isMirrored,
                photoLook = settings.photoLook,
                liveFrameId = liveFrameId,
                frameText = settings.textOnFrame(liveFrameId),
                frameRevision = state.frameRevision,
                frames = liveFrames,
                afStatus = state.capture.afStatus,
                afIndicator = state.capture.afIndicator,
                focusAreas = state.capture.focusAreas,
                captureMode = settings.captureMode,
                photoIndex = nextPhoto,
                collageStyle = settings.collageStyle,
                photoTotal = settings.captureMode.photoCount,
                modeExpanded = modeExpanded,
                statusMenuExpanded = statusMenuExpanded,
                fxExpanded = fxExpanded,
                reviewing = state.capture.miniPreviewBitmap != null,
                onDismissPopups = {
                    statusMenuExpanded = false
                    modeExpanded = false
                    fxExpanded = false
                },
                onLiveViewTap = { x, y -> onAction(OptiboothAction.LiveViewTap(x, y)) }
            )

            ImmersiveCollageLayer(
                immersive = state.capture.immersive,
                liveViewBitmapFlow = liveViewBitmapFlow,
                facesFlow = facesFlow,
                afStatus = state.capture.afStatus,
                focusAreas = state.capture.focusAreas,
                isMirrored = state.isMirrored,
                photoLook = settings.photoLook
            )

            val cameraPicker = remember(state.availableProviders, state.connectedProviderIds, state.activeProviderInfo) {
                cameraPicker(state.availableProviders, state.connectedProviderIds, state.activeProviderInfo?.id)
            }
            TopStatusAndQuickMenu(
                cameraState = state.cameraState,
                untestedCamera = state.cameraTraits.isUntested,
                focusProblems = state.focusProblems,
                health = state.cameraHealth,
                storageWarning = state.storageWarning,
                savedCount = state.savedCount,
                isPhotoFlying = state.capture.flyingPhotoBitmap != null,
                isMirrored = state.isMirrored,
                settings = settings,
                cameraPicker = cameraPicker,
                exposureSummary = state.exposureSummary,
                serverIp = state.serverIp,
                quickMenuAllowed = !state.showSettings && !state.gallery.isOpen && state.capture.countdown == null,
                isCompactWidth = isCompactWidth,
                statusMenuExpanded = statusMenuExpanded,
                onToggleStatusMenu = {
                    modeExpanded = false
                    fxExpanded = false
                    statusMenuExpanded = !statusMenuExpanded
                },
                onDismissMenus = {
                    modeExpanded = false
                    statusMenuExpanded = false
                    fxExpanded = false
                },
                onGalleryTargetPositioned = { x, y ->
                    galleryTargetX = x
                    galleryTargetY = y
                },
                onOpenGallery = { onAction(OptiboothAction.OpenGallery) },
                onToggleMirror = { onAction(OptiboothAction.ToggleMirror) },
                onOpenSettings = { onAction(OptiboothAction.OpenSettings) },
                onOpenSupportedDevices = { onAction(OptiboothAction.OpenSupportedDevices) },
                onSelectCamera = { onAction(OptiboothAction.SelectCamera(it)) },
                onForceReconnect = { onAction(OptiboothAction.ForceReconnect) }
            )

            CaptureAndCountdownOverlays(
                cameraState = state.cameraState,
                capture = state.capture,
                settings = settings,
                cameraPicker = cameraPicker,
                savedCount = state.savedCount,
                showGallery = state.gallery.isOpen,
                showSettings = state.showSettings,
                isCompactWidth = isCompactWidth,
                onOpenPicker = {
                    fxExpanded = false
                    statusMenuExpanded = false
                    modeExpanded = true
                },
                onShutterClick = {
                    modeExpanded = false
                    fxExpanded = false
                    statusMenuExpanded = false
                    onAction(OptiboothAction.ShutterClick)
                },
                onCancelCountdown = { onAction(OptiboothAction.CancelCountdown) },
                onToggleCapturePause = { onAction(OptiboothAction.ToggleCapturePause) },
                onRetakeLastShot = { onAction(OptiboothAction.RetakeLastShot) },
                onRequestCameraPermission = { onAction(OptiboothAction.RequestCameraPermission) },
                onOpenGallery = { onAction(OptiboothAction.OpenGallery) },
                onOpenSettings = { onAction(OptiboothAction.OpenSettings) },
                onForceReconnect = { onAction(OptiboothAction.ForceReconnect) },
                onSelectCameraProvider = { onAction(OptiboothAction.SelectCamera(it)) }
            )

            LookAndFxQuickControl(
                canShow = state.cameraState is CameraState.Ready &&
                    !state.capture.isCaptureActive &&
                    state.capture.immersive == null &&
                    state.capture.collageReview == null &&
                    state.capture.countdown == null &&
                    !state.gallery.isOpen &&
                    !state.showSettings,
                settings = settings,
                availableFrames = state.availableFrames,
                cameraLooks = state.cameraLooks,
                liveViewBitmapFlow = liveViewBitmapFlow,
                hasLiveView = hasLiveView,
                isMirrored = state.isMirrored,
                onLoadFramePreview = onLoadFramePreview,
                isCompactWidth = isCompactWidth,
                fxExpanded = fxExpanded,
                onToggleFxMenu = {
                    modeExpanded = false
                    statusMenuExpanded = false
                    fxExpanded = !fxExpanded
                },
                onDismissFxMenu = { fxExpanded = false },
                onUpdateSettings = { onAction(OptiboothAction.UpdateSettings(it)) }
            )

            MiniPreviewAndFlyOverlay(
                // collages have a review of their own that fills the screen
                miniPreviewBitmap = state.capture.miniPreviewBitmap.takeIf { state.capture.immersive == null && state.capture.collageReview == null },
                miniPreviewInteractive = state.capture.miniPreviewInteractive,
                canDownload = settings.httpShareEnabled,
                miniPreviewRemainingSec = state.capture.miniPreviewRemainingSec,
                reviewSec = settings.reviewSec,
                flyingPhotoBitmap = state.capture.flyingPhotoBitmap,
                flyingFromFullscreen = state.capture.flyingFromFullscreen,
                isCompactWidth = isCompactWidth,
                rootW = rootW,
                rootH = rootH,
                miniPreviewX = miniPreviewX,
                miniPreviewY = miniPreviewY,
                galleryTargetX = galleryTargetX,
                galleryTargetY = galleryTargetY,
                onMiniPreviewPositioned = { x, y ->
                    miniPreviewX = x
                    miniPreviewY = y
                },
                onMiniPreviewClick = { onAction(OptiboothAction.MiniPreviewClick) }
            )
        }

        // Lost camera or a running session: the choice makes way.
        val canPick = state.cameraState is CameraState.Ready && !state.capture.keepsScreenAwake
        LaunchedEffect(canPick) { if (!canPick) modeExpanded = false }
        AnimatedVisibility(
            visible = modeExpanded && canPick,
            enter = fadeIn(BoothMotion.standard()) + scaleIn(BoothMotion.standard(), initialScale = 0.96f),
            exit = fadeOut(BoothMotion.quick()),
            modifier = Modifier.inertUnderModal(aboveLiveView)
        ) {
            CollagePicker(
                settings = state.boothSettings,
                availableFrames = state.availableFrames,
                frameSeed = state.capture.frameSeed,
                frameRevision = state.frameRevision,
                liveFrames = liveFrames,
                onLoadFramePreview = onLoadFramePreview,
                hasLiveView = state.cameraTraits.hasLiveView,
                liveViewBitmapFlow = liveViewBitmapFlow,
                isMirrored = state.isMirrored,
                onLoadStage = onLoadTemplateStage,
                onLoadPrint = onLoadTemplatePrint,
                onLoadThumbnail = { mode, look, title, frames ->
                    snapshotFlow { pickerReady }.first { it }
                    onLoadLiveTemplatePreview(mode, look, title, frames)
                },
                onSelectMode = { onAction(OptiboothAction.SelectCaptureMode(it)) },
                onSelectStyle = { onAction(OptiboothAction.SelectCollageStyle(it)) },
                onSelectColor = { onAction(OptiboothAction.SelectCollageColor(it)) },
                onSelectFrame = { onAction(OptiboothAction.SelectFrame(it)) },
                onSelectFrameColor = { onAction(OptiboothAction.SelectFrameColor(it)) },
                onSelectLength = { onAction(OptiboothAction.SelectBoomerangLength(it)) },
                onSelectColumns = { onAction(OptiboothAction.SelectMosaicColumns(it)) },
                onShoot = {
                    modeExpanded = false
                    onAction(OptiboothAction.ShutterClick)
                },
                onDismiss = { modeExpanded = false }
            )
        }

        val review = state.capture.collageReview
        // While it goes away it still shows the collage.
        var lastReview by remember { mutableStateOf<Pair<Bitmap, CollageReview>?>(null) }
        if (review != null) state.capture.miniPreviewBitmap?.let { lastReview = it to review }
        AnimatedVisibility(
            visible = review != null,
            enter = fadeIn(BoothMotion.standard()),
            exit = fadeOut(BoothMotion.quick()),
            modifier = Modifier.inertUnderModal(aboveLiveView)
        ) {
            lastReview?.let { (picture, shown) ->
                CollageReviewOverlay(
                    picture = picture,
                    review = shown,
                    remainingSec = state.capture.miniPreviewRemainingSec,
                    code = { current, size, isWide ->
                        if (current.qr != null || current.isOffline) {
                            QrShareCard(
                                qrBitmap = current.qr,
                                qrSizeDp = size,
                                isOffline = current.isOffline,
                                onAllowNetwork = if (state.isNetworkAllowed) null else { { onAction(OptiboothAction.AllowNetwork) } },
                                wifiQr = state.guestWifi.qr,
                                wifiSsid = state.guestWifi.credentials?.ssid,
                                photoKey = state.capture.miniPreviewFile?.name.orEmpty(),
                                isWide = isWide
                            )
                        }
                    },
                    onLook = { onAction(OptiboothAction.RestyleCollage(it)) },
                    onTouch = { onAction(OptiboothAction.HoldReview) },
                    onOpen = { onAction(OptiboothAction.MiniPreviewClick) },
                    onAgain = { onAction(OptiboothAction.ShutterClick) },
                    onDone = { onAction(OptiboothAction.DismissReview) }
                )
            }
        }

        AnimatedVisibility(
            visible = state.isSetupInFront,
            enter = fadeIn(BoothMotion.standard()),
            exit = fadeOut(BoothMotion.scene()),
            modifier = Modifier.inertUnderModal(aboveGallery)
        ) {
            // Going away it shows the step it was on, not a setup that has already been reset.
            var shown by remember { mutableStateOf(state) }
            if (state.isSetupInFront) shown = state
            SetupOverlay(
                state = shown,
                liveViewBitmapFlow = liveViewBitmapFlow,
                onAction = onAction,
                liveFrames = liveFrames,
                onLoadTemplatePrint = { mode, look, title -> onLoadTemplatePrint(mode, look, title, TemplateFrames.NONE) }
            )
        }

        AnimatedVisibility(
            visible = state.showGallery,
            enter = fadeIn(BoothMotion.standard()),
            exit = fadeOut(BoothMotion.quick()),
            modifier = Modifier.inertUnderModal(aboveGallery)
        ) {
            GalleryOverlay(
                files = state.galleryFiles,
                showsOriginals = state.gallery.showsOriginals,
                onShowOriginals = { onAction(OptiboothAction.ShowOriginals(it)) },
                selectedFile = state.selectedGalleryFile,
                selectedQr = state.selectedGalleryQr,
                isOffline = state.gallery.isOffline,
                onAllowNetwork = if (state.isNetworkAllowed) null else { { onAction(OptiboothAction.AllowNetwork) } },
                fromReview = state.gallery.fromReview,
                wifiQr = state.guestWifi.qr,
                wifiSsid = state.guestWifi.credentials?.ssid,
                onImportPhoto = { onAction(OptiboothAction.ImportGalleryPhoto) },
                onSelectPhoto = { onAction(OptiboothAction.SelectGalleryPhoto(it)) },
                marked = state.gallery.marked,
                markedShare = state.gallery.markedShare,
                canShowQr = state.settings.httpShareEnabled,
                deleteRequest = state.gallery.deleteRequest,
                onAction = onAction,
                versions = state.galleryVersions,
                onOpenCollageEditor = { file -> onAction(OptiboothAction.OpenCollageEditor(file)) },
                onClose = { onAction(OptiboothAction.CloseGallery) }
            )
        }

        AnimatedVisibility(
            visible = state.collageEditor.isOpen,
            enter = fadeIn(BoothMotion.standard()),
            exit = fadeOut(BoothMotion.quick()),
            modifier = Modifier.inertUnderModal(aboveEditors)
        ) {
            CollageEditorOverlay(
                state = state.collageEditor,
                availableFrames = state.availableFrames,
                onAction = { onAction(OptiboothAction.CollageEditor(it)) },
                onImportPhoto = { onAction(OptiboothAction.ImportGalleryPhoto) },
                onPickCustomOverlay = { onAction(OptiboothAction.PickCustomOverlay) },
                onLoadFramePreview = onLoadFramePreview,
                onLoadTemplatePreview = onLoadTemplatePreview
            )
        }

        AnimatedVisibility(
            visible = state.showSettings,
            enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 0.94f, animationSpec = BoothMotion.standard()),
            exit = fadeOut(BoothMotion.quick()) + scaleOut(targetScale = 0.95f),
            modifier = Modifier.inertUnderModal(aboveSettings)
        ) {
            SettingsOverlay(
                screenStyle = state.screenStyle,
                settings = state.settings,
                cameraPicker = cameraPicker(state.availableProviders, state.connectedProviderIds, state.activeProviderInfo?.id),
                availableFrames = state.availableFrames,
                serverIp = state.serverIp,
                frameUploadQr = state.frameUploadQr,
                frameUploadUrl = state.frameUploadUrl,
                galleryQr = state.galleryQr,
                galleryUrl = state.galleryUrl,
                remoteTriggerQr = state.remoteTriggerQr,
                remoteTriggerUrl = state.remoteTriggerUrl,
                exposureSummary = state.exposureSummary,
                savedCount = state.savedCount,
                storageUsageBytes = state.storageUsageBytes,
                photosBusy = state.photosBusy,
                ptpDiagnosticsText = state.ptpDiagnostics?.asString(),
                canShareDiagnostics = state.canShareDiagnostics,
                onUpdate = { onAction(OptiboothAction.UpdateSettings(it)) },
                onRenewRemoteTriggerLink = { onAction(OptiboothAction.RenewRemoteTriggerLink) },
                guestWifi = state.guestWifi,
                wallQr = state.wallQr,
                wallUrl = state.wallUrl,
                onRenewFrameUploadLink = { onAction(OptiboothAction.RenewFrameUploadLink) },
                onRevokeAllLinks = { onAction(OptiboothAction.RevokeAllLinks) },
                onRenewWallLink = { onAction(OptiboothAction.RenewWallLink) },
                onRetryHotspot = { onAction(OptiboothAction.RetryGuestHotspot) },
                profiles = state.profiles,
                exposureControls = state.exposureControls,
                focusProblems = state.focusProblems,
                cameraHealth = state.cameraHealth,
                canBurst = state.cameraTraits.canBurst,
                photoQualities = state.cameraTraits.photoQualities,
                systemStatus = state.systemStatus,
                onAction = onAction,
                onPickCustomOverlay = { onAction(OptiboothAction.PickCustomOverlay) },
                onDeleteCustomOverlay = { onAction(OptiboothAction.DeleteCustomOverlay(it)) },
                onForceReconnect = { onAction(OptiboothAction.ForceReconnect) },
                onOpenPtpDiagnostics = { onAction(OptiboothAction.OpenPtpDiagnostics) },
                onClosePtpDiagnostics = { onAction(OptiboothAction.ClosePtpDiagnostics) },
                onOpenSupportedDevices = { onAction(OptiboothAction.OpenSupportedDevices) },
                onDeleteAllPhotos = { onAction(OptiboothAction.DeleteAllPhotos) },
                onLoadFramePreview = onLoadFramePreview,
                onAdjustFrame = { onAction(OptiboothAction.OpenFrameEditor(it)) },
                onSetAdminPin = { onAction(OptiboothAction.SetAdminPin(it)) },
                onClose = { onAction(OptiboothAction.CloseSettings) }
            )
        }

        AnimatedVisibility(
            visible = frameEditorOpen,
            enter = fadeIn(BoothMotion.quick()),
            exit = fadeOut(BoothMotion.quick()),
            modifier = Modifier.inertUnderModal(state.showSupportedDevices || state.showLicenses || state.appLog != null)
        ) {
            state.frameEditor?.let { editor ->
                FrameAdjustOverlay(
                    state = editor,
                    onSelectPart = { onAction(OptiboothAction.SelectFramePart(it)) },
                    onUpdatePart = { id, anchor, fit -> onAction(OptiboothAction.UpdateFramePart(id, anchor, fit)) },
                    onRedetect = { onAction(OptiboothAction.RedetectFrame) },
                    onClose = { onAction(OptiboothAction.CloseFrameEditor) }
                )
            }
        }

        state.pinPrompt?.let { prompt ->
            AdminPinDialog(
                title = stringResource(R.string.booth_pin_prompt_title),
                confirmLabel = stringResource(R.string.booth_pin_unlock),
                wrongAttempts = prompt.wrongAttempts,
                lockedUntilMs = prompt.lockedUntilMs,
                onSubmit = { onAction(OptiboothAction.SubmitAdminPin(it)) },
                onDismiss = { onAction(OptiboothAction.DismissAdminPin) }
            )
        }

        AnimatedVisibility(
            visible = state.showSupportedDevices,
            enter = fadeIn(BoothMotion.quick()),
            exit = fadeOut(BoothMotion.quick())
        ) {
            SupportedDevicesDialog(
                providers = state.availableProviders,
                connectedIds = state.connectedProviderIds,
                onClose = { onAction(OptiboothAction.CloseSupportedDevices) }
            )
        }

        AnimatedVisibility(
            visible = state.showLicenses,
            enter = fadeIn(BoothMotion.quick()),
            exit = fadeOut(BoothMotion.quick())
        ) {
            LicensesDialog(onClose = { onAction(OptiboothAction.CloseLicenses) })
        }

        AnimatedVisibility(
            visible = state.appLog != null,
            enter = fadeIn(BoothMotion.quick()),
            exit = fadeOut(BoothMotion.quick())
        ) {
            AppLogDialog(lines = state.appLog ?: persistentListOf(), onAction = onAction)
        }

        StatusBannerOverlay(
            // The setup shows itself what a tap did; only problems need a word.
            bannerMessage = state.bannerMessage?.takeIf { it.isError || !state.showSetup },
            isCapturing = state.cameraState is CameraState.Capturing || state.capture.isRendering,
            onSendCrashReport = { onAction(OptiboothAction.SendCrashReport) },
            onDismiss = { onAction(OptiboothAction.DismissBanner) }
        )
    }
}
