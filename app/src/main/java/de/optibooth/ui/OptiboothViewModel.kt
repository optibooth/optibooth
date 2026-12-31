package de.optibooth.ui

import de.optibooth.ui.components.LiveFrames
import de.optibooth.render.frame.FrameStore
import de.optibooth.core.Log
import de.optibooth.settings.BoothStyle
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.optibooth.R
import de.optibooth.audio.SoundFeedback
import de.optibooth.camera.CameraState
import de.optibooth.camera.FocusArea
import de.optibooth.camera.CameraController
import de.optibooth.collage.CollageService
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.Clock
import de.optibooth.core.DispatcherProvider
import de.optibooth.share.PhotoServerFactory
import de.optibooth.storage.PhotoLibrary
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.render.frame.TemplateFrames
import de.optibooth.ui.components.FrameChoice
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.render.CollagePreviewResult
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.SettingsRepository
import de.optibooth.share.GuestHotspot
import de.optibooth.share.LanNetworkMonitor
import de.optibooth.share.NoGuestHotspot
import de.optibooth.share.NoLanNetworkMonitor
import de.optibooth.share.PhotoShareCoordinator
import de.optibooth.share.RemoteIdleScreen
import de.optibooth.share.RemoteShutterState
import de.optibooth.share.RemoteShutterStatus
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Screen orchestrator: settings, sharing, presets and the routing of [OptiboothAction]s.
 * Capture sessions, gallery, the frame and collage editors live in dedicated controllers that own their
 * slice of [OptiboothUiState].
 */
@HiltViewModel
class OptiboothViewModel @Inject constructor(
    private val camera: CameraController,
    private val library: PhotoLibrary,
    private val collages: CollageService,
    frames: FramePreviewStore,
    settingsStore: SettingsRepository,
    photoServerFactory: PhotoServerFactory,
    private val soundFeedback: SoundFeedback,
    guestHotspot: GuestHotspot = NoGuestHotspot,
    lanNetwork: LanNetworkMonitor = NoLanNetworkMonitor,
    profileStore: de.optibooth.settings.EventProfileRepository = de.optibooth.settings.InMemoryEventProfiles(),
    documentIo: de.optibooth.settings.DocumentIo = de.optibooth.settings.NoDocumentIo,
    private val diagnostics: de.optibooth.diagnostics.Diagnostics = de.optibooth.diagnostics.NoDiagnostics,
    private val frameCoordinator: FramePreviewCoordinator = FramePreviewCoordinator(frames),
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    /** Wall clock for the PIN backoff (tests pass a fake). */
    clock: Clock = Clock.System
) : ViewModel() {

    private val _uiState = MutableStateFlow(OptiboothUiState())
    val uiState: StateFlow<OptiboothUiState> = _uiState.asStateFlow()

    val liveViewBitmap: StateFlow<Bitmap?> = camera.liveViewBitmap
    val faces: StateFlow<List<FocusArea>> = camera.faces

    private val _events = Channel<OptiboothEvent>(
        capacity = Channel.BUFFERED,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: Flow<OptiboothEvent> = _events.receiveAsFlow()

    private var overlayJob: Job? = null
    private var bannerJob: Job? = null
    @Volatile
    private var storageJob: Job? = null
    private var framesWarmedUp = false

    /** The settings are read and the first screen is known; until then the launch screen stays. */
    @Volatile
    var hasStarted: Boolean = false
        private set

    private val settings = SettingsController(
        store = settingsStore,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.settings }, { tr -> _uiState.update { it.copy(settings = tr(it.settings)) } }),
        onChanged = { prev, next -> onSettingsChanged(prev, next) }
    )

    private val adminPin = AdminPinController(
        settings = settings,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.pinPrompt }, { tr -> _uiState.update { it.copy(pinPrompt = tr(it.pinPrompt)) } }),
        onBanner = { text, isError -> showBanner(text, isError) },
        clock = clock::nowMs
    )

    private val shareCoordinator = PhotoShareCoordinator(
        photoServerFactory = photoServerFactory,
        onFramesUpdated = { activateId ->
            viewModelScope.launch {
                // The page is for the operator: the idle booth must not take its frame back.
                // "none" follows the deletion of the frame in use, which may be the choice of a guest; if it was
                // the start, refreshFramesAndLiveOverlay notices.
                if (activateId != null) settings.mutate {
                    val start = if (activateId == "none") it.operatorStyle else it.operatorStyle?.copy(selectedFrameId = activateId)
                    it.copy(selectedFrameId = activateId, operatorStyle = start)
                }
                viewModelScope.launch { refreshFramesAndLiveOverlay(settings.value) }
            }.join() // the page asks for the active frame as soon as it has its answer
        },
        getActiveFrameId = { _uiState.value.settings.selectedFrameId },
        dispatchers = dispatchers
    )

    private val shareLinks = ShareLinksController(
        share = shareCoordinator,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.shareLinks }, { tr -> _uiState.update { it.copy(shareLinks = tr(it.shareLinks)) } }),
        onBanner = { text, isError -> showBanner(text, isError) }
    )

    private val gallery = GalleryController(
        library = library,
        camera = camera,
        shareCoordinator = shareCoordinator,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.gallery }, { tr -> _uiState.update { it.copy(gallery = tr(it.gallery)) } }),
        httpShareEnabled = { _uiState.value.settings.httpShareEnabled },
        onBanner = ::showBanner
    )

    private val capture = CaptureSessionController(
        camera = camera,
        library = library,
        sound = soundFeedback,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.capture }, { tr -> _uiState.update { it.copy(capture = tr(it.capture)) } }),
        screen = { _uiState.value },
        onBanner = ::showBanner,
        onClearBanner = { _uiState.update { it.copy(bannerMessage = null) } },
        onOpenInGallery = { file -> gallery.openWith(file, fromReview = true) },
        baseRenderer = { shots, mode, mirror, frameId, frameText, config ->
            frameCoordinator.loadCollageBase(shots, mode, mirror, frameId, frameText, config, CaptureSessionController.IMMERSIVE_BASE_MAX_PX)
        },
        collages = collages,
        shareInfo = { file -> if (_uiState.value.settings.httpShareEnabled) shareCoordinator.buildPhotoShareInfo(file.name, true) else null },
        onPhotoChanged = { gallery.refreshFiles() }
    )

    private val setup = SetupController(
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.setup }, { tr -> _uiState.update { it.copy(setup = tr(it.setup)) } }),
        takePhoto = { onFinished -> capture.start(onFinished) },
        endReview = capture::endReview,
        isSharing = { _uiState.value.settings.httpShareEnabled },
        shareInfo = { photo -> shareCoordinator.buildPhotoShareInfo(photo.name, _uiState.value.settings.httpShareEnabled) },
        deletePhoto = { photo -> withContext(dispatchers.io) { library.deletePhoto(photo) } }
    )

    private val frameEditor = FrameEditorController(
        frameCoordinator = frameCoordinator,
        scope = viewModelScope,
        state = SubState({ _uiState.value.frameEditor }, { tr -> _uiState.update { it.copy(frameEditor = tr(it.frameEditor)) } }),
        frameText = { _uiState.value.settings.frameText },
        frameLabel = { id -> _uiState.value.availableFrames.firstOrNull { it.id == id }?.label },
        onFrameChanged = { _uiState.update { it.copy(frameRevision = it.frameRevision + 1) } },
        onBanner = ::showBanner
    )

    private val collageEditorController = CollageEditorController(
        collages = collages,
        dispatchers = dispatchers,
        scope = viewModelScope,
        onSaved = { savedFile ->
            gallery.openWith(savedFile)
            showBanner(UiText.Res(R.string.banner_collage_saved), isError = false)
        },
        onMessage = ::showBanner,
        state = SubState({ _uiState.value.collageEditor }, { tr -> _uiState.update { it.copy(collageEditor = tr(it.collageEditor)) } })
    )

    private val guestWifi = GuestWifiController(
        hotspot = guestHotspot,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.guestWifi }, { tr -> _uiState.update { it.copy(guestWifi = tr(it.guestWifi)) } }),
        onPermissionNeeded = { _events.trySend(OptiboothEvent.RequestWifiPermission) }
    )

    private val profiles = EventProfileController(
        store = profileStore,
        frames = frames,
        documents = documentIo,
        scope = viewModelScope,
        dispatchers = dispatchers,
        state = SubState({ _uiState.value.profiles }, { tr -> _uiState.update { it.copy(profiles = tr(it.profiles)) } }),
        settings = { settings.value },
        updateSettings = settings::mutate,
        onFramesChanged = { refreshFramesAndLiveOverlay(_uiState.value.settings) },
        onEvent = { _events.trySend(it) },
        onBanner = ::showBanner
    )

    private val photoPlace = PhotoPlaceController(
        library = library,
        scope = viewModelScope,
        dispatchers = dispatchers,
        busy = SubState({ _uiState.value.photosBusy }, { tr -> _uiState.update { it.copy(photosBusy = tr(it.photosBusy)) } }),
        onPhotosChanged = {
            gallery.refreshFiles()
            viewModelScope.launch { refreshStorage() }
        },
        onBanner = ::showBanner
    )

    /** Web remote (`/remote`). */
    internal val remoteShutter = RemoteControl(
        screen = { _uiState.value },
        dispatchers = dispatchers,
        capture = { onFinished -> capture.start(onFinished = onFinished) },
        recheckStorage = ::recheckStorage,
        updateSettings = settings::mutate,
        wakeScreen = { _events.trySend(OptiboothEvent.WakeScreen) },
        templatePreview = { mode -> _uiState.value.settings.let { loadTemplatePreview(mode, it.collageLook, it.collageTitle) } },
        framePreview = { frameId -> loadFramePreview(FrameDesigns.wear(frameId, _uiState.value.settings.frameColor)) }
    )

    init {
        _uiState.update {
            it.copy(availableProviders = camera.availableProviders.toImmutableList())
        }
        viewModelScope.launch {
            // Links built before the hotspot came up (or after it went away) point to the wrong network.
            guestHotspot.state.collect { hs ->
                if (hs is de.optibooth.share.AppHotspotState.Active || hs == de.optibooth.share.AppHotspotState.Off) {
                    if (settings.isLoaded) shareLinks.refreshAll(settings.value)
                    gallery.refreshShareLink()
                    setup.loadShareLink()
                }
            }
        }
        viewModelScope.launch {
            shareLinks.followNetwork(
                addresses = lanNetwork.addresses,
                settings = { settings.value.takeIf { settings.isLoaded } },
                onRefreshed = {
                    gallery.refreshShareLink()
                    setup.loadShareLink()
                }
            )
        }
        shareCoordinator.registerRemoteShutter(remoteShutter)
        shareCoordinator.onPhotoOpened(setup::onPhotoOpened)
        viewModelScope.launch {
            val loaded = settings.load()
            if (settings.isReadOnly) showBanner(UiText.Res(R.string.banner_settings_load_failed), isError = true)
            // The camera first: it is what the guest sees; everything else follows in parallel.
            val initialProviderId = startupCamera(
                explicitId = loaded.cameraProviderId,
                lastConnectedId = settings.loadLastConnectedCamera(),
                available = camera.availableProviders,
                connectedIds = camera.connectedProviderIds.value
            ).orEmpty()
            camera.setDownloadQuality(loaded.photoQuality.cameraOriginal)
            camera.setLiveViewQuality(loaded.liveViewQuality)
            camera.setCameraLook(loaded.cameraLook, loaded.skinSmoothing)
            library.setPublicFolder(loaded.exportToSystemGallery)
            camera.start(initialProviderId)
            // The setup explains what the camera is for before Android asks.
            if (loaded.setupPending) setup.open()
            else requestCameraPermissionIfNeeded(initialProviderId, userInitiated = false)
            hasStarted = true

            launch {
                if (withContext(dispatchers.io) { runCatching { diagnostics.consumeUnseenCrash() }.getOrDefault(false) }) {
                    showBanner(UiText.Res(R.string.banner_restarted_after_crash), isError = true, offersCrashReport = true)
                }
            }
            profiles.load(takeStyleOfEvent = settingsStore.predatesStyles)
            refreshFramesAndLiveOverlay(settings.value)
            guestWifi.apply(loaded)
            shareLinks.configure(loaded)
        }

        viewModelScope.launch {
            camera.activeProviderInfo.collect { info -> _uiState.update { it.copy(activeProviderInfo = info) } }
        }
        viewModelScope.launch {
            var before = camera.connectedProviderIds.value
            camera.connectedProviderIds.collect { ids ->
                _uiState.update { it.copy(connectedProviderIds = ids.toImmutableSet()) }
                onCamerasPlugged(added = ids - before, removed = before - ids)
                before = ids
            }
        }
        viewModelScope.launch {
            camera.cameraState.collect { state ->
                _uiState.update { it.withCamera(state) }
                // Remembered only once it really works, so a camera that never came up is not "last connected".
                if (state is CameraState.Ready) {
                    settings.rememberConnectedCamera(camera.activeProviderInfo.value.id)
                    pickedUpFrom = null
                }
            }
        }
        viewModelScope.launch {
            library.savedPhotoCount.collect { count ->
                _uiState.update { it.copy(savedCount = count) }
                refreshStorage()
            }
        }
        viewModelScope.launch {
            camera.focusProblems.collect { problems -> _uiState.update { it.copy(focusProblems = problems.toImmutableSet()) } }
        }
        viewModelScope.launch {
            camera.cameraHealth.collect { health -> _uiState.update { it.copy(cameraHealth = health) } }
        }
        viewModelScope.launch {
            camera.cameraLooks.collect { looks -> _uiState.update { it.copy(cameraLooks = looks) } }
        }
        viewModelScope.launch {
            camera.exposureSummary.collect { exp -> _uiState.update { it.copy(exposureSummary = exp) } }
        }
        viewModelScope.launch {
            camera.exposureControls.collect { exp -> _uiState.update { it.copy(exposureControls = exp) } }
        }
    }

    fun onAction(action: OptiboothAction) {
        when (action) {
            OptiboothAction.ShutterClick -> startCountdownAndCapture()
            OptiboothAction.CancelCountdown -> cancelCountdown()
            OptiboothAction.ToggleCapturePause -> capture.togglePause()
            OptiboothAction.RetakeLastShot -> capture.retakeLastShot()
            is OptiboothAction.SelectCaptureMode -> setCaptureMode(action.mode)
            is OptiboothAction.SelectCollageStyle -> settings.mutate { it.copy(collageStyle = action.style) }
            is OptiboothAction.RestyleCollage -> {
                capture.restyle(action.look)
                settings.mutate { it.copy(collageStyle = action.look.style, collageColor = action.look.color, mosaicGrid = action.look.mosaicColumns) } // "again" keeps it
            }
            is OptiboothAction.SelectCollageColor -> settings.mutate { it.copy(collageColor = action.color) }
            is OptiboothAction.SelectFrame -> settings.mutate { FrameChoice.select(it, action.frameId) }
            is OptiboothAction.SelectFrameColor -> settings.mutate { it.copy(frameColor = action.color) }
            is OptiboothAction.SelectBoomerangLength -> settings.mutate { it.copy(boomerangSec = action.seconds) }
            is OptiboothAction.SelectMosaicColumns -> settings.mutate { it.copy(mosaicGrid = action.columns) }
            OptiboothAction.HoldReview -> capture.holdReview()
            OptiboothAction.DismissReview -> capture.dismissReview()
            is OptiboothAction.LiveViewTap -> onLiveViewTap(action.xNorm, action.yNorm)
            OptiboothAction.ToggleMirror -> toggleMirror()
            // During the setup the photo leads on to its QR code by itself.
            OptiboothAction.MiniPreviewClick -> if (!_uiState.value.showSetup) capture.openReviewInGallery()
            OptiboothAction.OpenSettings -> adminPin.request(::openSettings)
            is OptiboothAction.SubmitAdminPin -> adminPin.submit(action.pin)
            OptiboothAction.DismissAdminPin -> adminPin.dismiss()
            is OptiboothAction.SetAdminPin -> adminPin.setPin(action.pin)
            OptiboothAction.CloseSettings -> closeSettings()
            OptiboothAction.OpenSetup -> {
                closeSettings()
                setup.open()
            }
            is OptiboothAction.FinishSetup -> finishSetup(action.completed)
            is OptiboothAction.GoToSetupStep -> setup.go(action.step)
            OptiboothAction.TakeSetupPhoto -> setup.shoot()
            OptiboothAction.SendCrashReport -> operatorOnly(::sendCrashReport)
            OptiboothAction.AllowNetwork -> _events.trySend(OptiboothEvent.RequestLocalNetworkPermission)
            // Force stop, clear storage: with a PIN set not for guests.
            OptiboothAction.OpenAppSettings -> operatorOnly { _events.trySend(OptiboothEvent.OpenAppSettings) }
            OptiboothAction.OpenGuide -> _events.trySend(OptiboothEvent.OpenGuide)
            OptiboothAction.SendFeedback ->
                _events.trySend(OptiboothEvent.SendFeedback((_uiState.value.cameraState as? CameraState.Ready)?.model))
            OptiboothAction.OpenSupportedDevices -> _uiState.update { it.copy(showSupportedDevices = true) }
            OptiboothAction.CloseSupportedDevices -> _uiState.update { it.copy(showSupportedDevices = false) }
            OptiboothAction.OpenLicenses -> _uiState.update { it.copy(showLicenses = true) }
            OptiboothAction.CloseLicenses -> _uiState.update { it.copy(showLicenses = false) }
            OptiboothAction.OpenPtpDiagnostics -> loadPtpDiagnostics()
            OptiboothAction.ClosePtpDiagnostics -> _uiState.update { it.copy(ptpDiagnostics = null) }
            OptiboothAction.SharePtpDiagnostics -> sharePtpDiagnostics()
            is OptiboothAction.UpdateSettings -> settings.mutate(action.transform)
            OptiboothAction.RenewRemoteTriggerLink -> shareLinks.renewRemoteTrigger(settings.value)
            OptiboothAction.RenewFrameUploadLink -> shareLinks.renewFrameUpload(settings.value)
            OptiboothAction.RevokeAllLinks -> shareLinks.revokeAll(settings.value)
            OptiboothAction.RenewWallLink -> shareLinks.renewWall(settings.value)
            OptiboothAction.RetryGuestHotspot -> guestWifi.retryHotspot()
            is OptiboothAction.ApplyProfile -> profiles.apply(action.id)
            is OptiboothAction.SaveProfileAs -> profiles.saveCurrentAs(action.name)
            OptiboothAction.UpdateActiveProfile -> profiles.updateActive()
            is OptiboothAction.DiscardProfileChanges -> profiles.discardChanges(action.id)
            is OptiboothAction.RenameProfile -> profiles.rename(action.id, action.name)
            is OptiboothAction.DeleteProfile -> profiles.delete(action.id)
            is OptiboothAction.ExportProfile -> profiles.requestExport(action.id)
            OptiboothAction.RestorePhotos -> _events.trySend(OptiboothEvent.PickPhotoFolder)
            OptiboothAction.ImportProfile -> profiles.requestImport()
            OptiboothAction.ShareCrashReport -> _uiState.value.systemStatus?.lastCrash?.let {
                _events.trySend(OptiboothEvent.ShareText(UiText.Res(R.string.crash_report_subject), it.text))
            }
            OptiboothAction.DismissCrashReport -> {
                viewModelScope.launch(dispatchers.io) { diagnostics.clearCrashes() }
                _uiState.update { it.copy(systemStatus = it.systemStatus?.copy(lastCrash = null)) }
            }
            OptiboothAction.OpenAppLog -> loadAppLog()
            OptiboothAction.CloseAppLog -> _uiState.update { it.copy(appLog = null) }
            OptiboothAction.ShareAppLog -> shareAppLog()
            OptiboothAction.ClearAppLog -> {
                _uiState.update { it.copy(appLog = persistentListOf()) }
                viewModelScope.launch(dispatchers.io) { diagnostics.clearLog() }
            }
            is OptiboothAction.SetExposure -> camera.setExposure(action.param, action.value)
            OptiboothAction.RequestCameraPermission -> _events.trySend(OptiboothEvent.RequestCameraPermission(userInitiated = true))
            is OptiboothAction.SelectCamera -> operatorOnly { selectCamera(action.providerId) }
            OptiboothAction.PickCustomOverlay -> operatorOnly { _events.trySend(OptiboothEvent.PickCustomOverlay) }
            is OptiboothAction.DeleteCustomOverlay -> deleteCustomOverlay(action.frameId)
            is OptiboothAction.OpenFrameEditor -> frameEditor.open(action.frameId)
            OptiboothAction.CloseFrameEditor -> frameEditor.close()
            is OptiboothAction.SelectFramePart -> frameEditor.selectPart(action.partId)
            is OptiboothAction.UpdateFramePart -> frameEditor.updatePart(action.partId, action.anchor, action.fit)
            OptiboothAction.RedetectFrame -> frameEditor.redetect()
            // Guests may bring a lost camera back, but not interrupt a working one.
            OptiboothAction.ForceReconnect -> when (_uiState.value.cameraState) {
                is CameraState.Ready, CameraState.Capturing -> operatorOnly { forceReconnect() }
                else -> forceReconnect()
            }
            OptiboothAction.OpenGallery -> {
                endWaitingSession()
                gallery.open()
            }
            OptiboothAction.CloseGallery -> gallery.close()
            OptiboothAction.DismissBanner -> dismissBanner()
            OptiboothAction.ImportGalleryPhoto -> operatorOnly { _events.trySend(OptiboothEvent.PickGalleryPhoto) }
            is OptiboothAction.ShowOriginals -> gallery.showOriginals(action.originals)
            is OptiboothAction.SelectGalleryPhoto -> gallery.select(action.file)
            is OptiboothAction.MarkPhotos -> gallery.mark(action.on)
            is OptiboothAction.ToggleMarked -> gallery.toggleMarked(action.files)
            is OptiboothAction.AskToDelete -> gallery.askToDelete(action.files)
            OptiboothAction.CancelDelete -> gallery.cancelDelete()
            is OptiboothAction.DeletePhotos -> {
                gallery.cancelDelete()
                operatorOnly { gallery.delete(action.files, action.withShots) }
            }
            is OptiboothAction.SharePhotos -> operatorOnly { _events.trySend(OptiboothEvent.SharePhotos(action.files)) }
            is OptiboothAction.ShowQrOf -> gallery.shareMarked(action.files)
            OptiboothAction.CloseQr -> gallery.closeMarkedShare()
            is OptiboothAction.CollageOf -> openCollageEditor(action.files)
            OptiboothAction.DeleteAllPhotos -> gallery.deleteAll()
            is OptiboothAction.OpenCollageEditor -> openCollageEditor(listOfNotNull(action.initialPhoto))
            is OptiboothAction.CollageEditor -> {
                val edit = action.action
                val replacesPhoto = edit is CollageEditorAction.SaveCollage && edit.overwrite
                if (replacesPhoto) operatorOnly { collageEditorController.onAction(edit) } else collageEditorController.onAction(edit)
            }
        }
    }

    /**
     * Guest screens offer [action] too, but it loses photos, leaves the app or changes the camera:
     * with an admin PIN set it asks for the PIN each time. The settings are already behind it.
     */
    private fun operatorOnly(action: () -> Unit) {
        if (_uiState.value.showSettings) action() else adminPin.request(action)
    }

    // ------------------------------------------------------------------ capture

    fun startCountdownAndCapture() {
        capture.start()
    }

    fun cancelCountdown() = capture.cancel()

    fun dismissMiniPreview() = capture.dismissReview()

    /** Tap on the displayed live image (normalized); the preview may be mirrored, the camera isn't. */
    fun onLiveViewTap(displayXNorm: Float, yNorm: Float) {
        val x = if (_uiState.value.isMirrored) 1f - displayXNorm else displayXNorm
        capture.triggerFocus(x.coerceIn(0f, 1f), yNorm.coerceIn(0f, 1f))
    }

    fun toggleMirror() {
        settings.mutate { it.copy(mirrorPhotos = !it.mirrorPhotos) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        settings.mutate { it.copy(captureMode = mode) }
    }

    // ------------------------------------------------------------------ gallery

    fun selectGalleryPhoto(file: File?) = gallery.select(file)

    fun importPhotoToGallery(uri: Uri) {
        viewModelScope.launch {
            val imported = withContext(dispatchers.io) { library.importPhotoFromUri(uri) }
            if (imported == null) {
                showBanner(UiText.Res(R.string.banner_image_import_failed), isError = true)
                return@launch
            }
            val editorState = collageEditorController.state.value
            if (editorState.isOpen) {
                collageEditorController.refreshGalleryFiles(stills())
                val targetSlot = editorState.showPhotoPickerForSlot ?: editorState.selectedSlotIndex
                if (targetSlot != null) {
                    collageEditorController.onAction(CollageEditorAction.AssignPhotoToSlot(targetSlot, imported))
                }
            } else {
                closeSettings()
                gallery.openWith(imported)
            }
            showBanner(UiText.Res(R.string.banner_image_imported), isError = false)
        }
    }

    /** Collages are made of stills; boomerang clips stay out of the photo picker. */
    private suspend fun stills(): List<File> =
        withContext(dispatchers.io) { library.listPhotos() }.filterNot { de.optibooth.io.MediaFiles.isVideo(it) }

    private fun openCollageEditor(photos: List<File>) {
        if (photos.any { de.optibooth.io.MediaFiles.isVideo(it) }) return
        viewModelScope.launch {
            val files = stills()
            val frames = frameCoordinator.listFrames()
            _uiState.update { it.copy(availableFrames = frames.toImmutableList()) }
            val currentSettings = _uiState.value.settings
            when (photos.size) {
                0 -> collageEditorController.openFromGallery(currentSettings, files)
                1 -> collageEditorController.openFromPhoto(photos.single(), currentSettings, files)
                else -> collageEditorController.openWithPhotos(photos, currentSettings, files)
            }
        }
    }

    // ------------------------------------------------------------------ settings

    /** Hardware shutter keys only act while the live view is in front and the option is on. */
    fun onRemoteShutterKey(): Boolean {
        val s = _uiState.value
        if (!s.settings.remoteShutterKeysEnabled || !s.isLiveViewInFront) return false
        if (s.countdown == null && !s.isCaptureActive) startCountdownAndCapture()
        return true
    }

    fun openSettings() {
        endWaitingSession()
        // The settings show and change what the booth starts with, not what the last guest chose.
        val chosen = settings.value.takeIf { it.hasGuestStyle }?.let(BoothStyle::of)
        if (chosen != null) settings.mutate { it.operatorStyle?.applyTo(it) ?: it }
        _uiState.update { it.copy(showSettings = true, screenStyle = chosen) }
        shareLinks.refreshAll(settings.value)
        viewModelScope.launch {
            val frames = frameCoordinator.listFrames()
            val storage = withContext(dispatchers.io) { runCatching { library.storageUsageBytes() }.getOrNull() }
            val status = withContext(dispatchers.io) {
                SystemStatus(library.freeStorageBytes(), runCatching { diagnostics.latestCrash() }.getOrNull())
            }
            _uiState.update {
                it.copy(availableFrames = frames.toImmutableList(), storageUsageBytes = storage, systemStatus = status, freeBytes = status.freeBytes)
            }
        }
    }

    /**
     * A session would go on behind the gallery or the settings and take pictures of whoever stands
     * there. One that is only being rendered needs no camera any more.
     */
    private fun endWaitingSession() {
        val s = _uiState.value
        if (s.isCaptureActive && !s.capture.isRendering && !s.capture.boomerangRecorded) capture.cancel(keepShots = true)
    }

    /** After every photo and deletion, and when space may have been freed elsewhere: the operator learns of a full tablet before the guests do. */
    private suspend fun refreshStorage() {
        val free = withContext(dispatchers.io) { library.freeStorageBytes() }
        val used = if (_uiState.value.showSettings) withContext(dispatchers.io) { runCatching { library.storageUsageBytes() }.getOrNull() } else null
        _uiState.update {
            it.copy(freeBytes = free, systemStatus = it.systemStatus?.copy(freeBytes = free), storageUsageBytes = used ?: it.storageUsageBytes)
        }
    }

    /** Phones ask for the status every moment; space freed outside the app has to unlock them. */
    private fun recheckStorage() {
        if (storageJob?.isActive == true) return
        storageJob = viewModelScope.launch {
            refreshStorage()
            delay(STORAGE_RECHECK_MS)
        }
    }

    /** Nobody touched the screen for [OptiboothUiState.idleReturnMs]: back to the camera, as the operator set it up. */
    fun onIdle() {
        val s = _uiState.value
        if (s.idleReturnMs == null) return
        Log.i(TAG, "IDLE_RETURN settings=${s.showSettings} gallery=${s.gallery.isOpen} editor=${s.collageEditor.isOpen} paused=${s.capture.isCapturePaused}")
        if (s.isLiveViewInFront) {
            if (s.capture.countdown != null) capture.cancel(keepShots = true)
            else settings.mutate { it.operatorStyle?.applyTo(it) ?: it }
            return
        }
        if (s.pinPrompt != null) adminPin.dismiss()
        if (s.frameEditor != null) frameEditor.close()
        if (s.collageEditor.isOpen) collageEditorController.onAction(CollageEditorAction.Close)
        if (s.showSettings) closeSettings()
        if (s.gallery.isOpen) gallery.close()
        if (s.showSetup) finishSetup(completed = false)
        _uiState.update { it.copy(showSupportedDevices = false, showLicenses = false, appLog = null) }
    }

    fun closeSettings() {
        // Also called with the settings closed, e.g. when a guest reconnects the camera.
        if (_uiState.value.showSettings) settings.mutate { it.copy(operatorStyle = BoothStyle.of(it)) }
        _uiState.update { it.copy(showSettings = false, screenStyle = null, ptpDiagnostics = null, appLog = null) }
    }

    private fun sendCrashReport() {
        dismissBanner()
        viewModelScope.launch {
            val report = withContext(dispatchers.io) { runCatching { diagnostics.latestCrash() }.getOrNull() }
            _events.trySend(OptiboothEvent.SendFeedback((_uiState.value.cameraState as? CameraState.Ready)?.model, report?.text))
        }
    }

    /** Android's permission to be reached by phones, as it is now. */
    fun setNetworkAllowed(allowed: Boolean) = _uiState.update { it.copy(isNetworkAllowed = allowed) }

    /** Finished or skipped: what was chosen so far is what the booth starts with. */
    private fun finishSetup(completed: Boolean) {
        val first = settings.value.setupPending
        settings.mutate { it.copy(setupPending = false, operatorStyle = BoothStyle.of(it)) }
        setup.close()
        if (first) requestCameraPermissionIfNeeded(camera.activeProviderInfo.value.id, userInitiated = false)
        // The last step told what it is for; skipped, the first QR code asks.
        if (completed && settings.value.httpShareEnabled) _events.trySend(OptiboothEvent.RequestLocalNetworkPermission)
    }

    private fun requestCameraPermissionIfNeeded(providerId: String, userInitiated: Boolean) {
        val needsCameraPermission = _uiState.value.availableProviders
            .firstOrNull { it.id == providerId }
            ?.requiresCameraPermission == true
        if (needsCameraPermission) _events.trySend(OptiboothEvent.RequestCameraPermission(userInitiated))
    }

    /** The camera in use before one on the cable was picked up, until that one has worked. */
    private var pickedUpFrom: String? = null
    private var pickUpJob: Job? = null

    /** A camera on the cable is there to be used; what turns out to be none (a phone) must not leave the booth dark. */
    private fun onCamerasPlugged(added: Set<String>, removed: Set<String>) {
        if (!hasStarted) return // the start chooses itself
        val active = camera.activeProviderInfo.value.id
        val back = pickedUpFrom
        if (back != null && active in removed) {
            pickedUpFrom = null
            camera.setProvider(back)
            return
        }
        if (added.isEmpty()) return
        pickUpJob?.cancel()
        pickUpJob = viewModelScope.launch {
            // Never in the middle of a session.
            _uiState.first { !it.capture.keepsScreenAwake }
            val target = cameraToPickUp(settings.value.cameraProviderId, camera.activeProviderInfo.value.id, camera.availableProviders, added)
            if (target == null || target !in camera.connectedProviderIds.value) return@launch
            Log.i(TAG, "CAMERA_PICKED_UP id=$target")
            pickedUpFrom = camera.activeProviderInfo.value.id
            camera.setProvider(target)
        }
    }

    /** Explicit operator choice: switch now and prefer this camera on later starts. */
    private fun selectCamera(providerId: String) {
        if (camera.availableProviders.none { it.id == providerId }) return
        settings.mutate { it.copy(cameraProviderId = providerId) }
        pickUpJob?.cancel()
        pickedUpFrom = null
        camera.setProvider(providerId)
        requestCameraPermissionIfNeeded(providerId, userInitiated = true)
    }

    /** Applies [transform] to the settings (single writer: [SettingsController]). */
    fun updateSettings(transform: SettingsTransform) = settings.mutate(transform)

    private fun onSettingsChanged(prev: OptiboothSettings, newSettings: OptiboothSettings) {
        // At once, not only when they close: the app may end with the settings open.
        if (_uiState.value.showSettings && BoothStyle.of(prev) != BoothStyle.of(newSettings)) {
            settings.mutate { it.copy(operatorStyle = BoothStyle.of(it)) }
        }
        if (newSettings.photoQuality != prev.photoQuality) {
            camera.setDownloadQuality(newSettings.photoQuality.cameraOriginal)
        }
        if (newSettings.liveViewQuality != prev.liveViewQuality) {
            camera.setLiveViewQuality(newSettings.liveViewQuality)
        }
        if (newSettings.cameraLook != prev.cameraLook || newSettings.skinSmoothing != prev.skinSmoothing) {
            camera.setCameraLook(newSettings.cameraLook, newSettings.skinSmoothing)
        }
        if (newSettings.exportToSystemGallery != prev.exportToSystemGallery) {
            library.setPublicFolder(newSettings.exportToSystemGallery)
        }
        guestWifi.apply(newSettings)
        if (shareLinks.affectsServer(prev, newSettings)) {
            viewModelScope.launch { shareLinks.configure(newSettings) }
        }
        when {
            newSettings.selectedFrameId != prev.selectedFrameId -> refreshFramesAndLiveOverlay(newSettings)
            // Typing the frame text: re-render the live overlay once the user pauses.
            newSettings.frameText != prev.frameText ->
                refreshFramesAndLiveOverlay(newSettings, debounceMs = FRAME_TEXT_DEBOUNCE_MS)
        }
    }

    fun onProfileExportTarget(uri: Uri) = profiles.exportTo(uri)

    fun onProfileImportSource(uri: Uri) = profiles.importFrom(uri)

    fun onPhotoFolderPicked(folder: Uri) = photoPlace.restoreFrom(folder)

    /** Newest photos for the attract slideshow. */
    suspend fun recentPhotos(limit: Int = ATTRACT_PHOTO_LIMIT): List<File> =
        withContext(dispatchers.io) { library.listPhotos().take(limit) }

    /** Where the photos are in a collage, for the attract mode. */
    suspend fun spotsOf(photo: File): List<de.optibooth.render.CollageSpot> = withContext(dispatchers.io) { collages.spotsOf(photo) }

    /** Runtime permission for the app hotspot was granted. */
    fun onWifiPermissionGranted() = guestWifi.onPermissionGranted()

    // ------------------------------------------------------------------ frames

    private fun refreshFramesAndLiveOverlay(settings: OptiboothSettings, debounceMs: Long = 0L) {
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            val resolved = frameCoordinator.resolveLiveOverlay(settings)
            _uiState.update { it.copy(availableFrames = resolved.frames.toImmutableList()) }
            // The selected frame was deleted (here or via the web upload page): fall back to none.
            this@OptiboothViewModel.settings.mutate {
                val start = it.operatorStyle
                val startFrameGone = start != null && start.selectedFrameId != FrameStore.RANDOM_FRAME_ID &&
                    resolved.frames.none { f -> f.id == start.selectedFrameId }
                it.copy(
                    selectedFrameId = if (it.selectedFrameId == settings.selectedFrameId) resolved.validFrameId else it.selectedFrameId,
                    operatorStyle = if (startFrameGone) start.copy(selectedFrameId = "none") else start
                )
            }
            if (!framesWarmedUp) {
                framesWarmedUp = true
                frameCoordinator.warmUpAdaptiveFrames(resolved.frames, settings.frameText)
            }
        }
    }

    fun importCustomOverlay(uri: Uri) {
        viewModelScope.launch {
            val imported = frameCoordinator.importCustomOverlay(uri)
            if (imported != null) {
                // The choice of the operator, even if the booth went back to its start while they looked for the file.
                settings.mutate { it.copy(selectedFrameId = imported.id, operatorStyle = it.operatorStyle?.copy(selectedFrameId = imported.id)) }
                refreshFramesAndLiveOverlay(settings.value)
                // import preview: automatic decomposition shown in all formats, tap to correct
                // (not over the live view if the operator left in the meantime)
                if (_uiState.value.showSettings || _uiState.value.collageEditor.isOpen) frameEditor.open(imported.id)
            } else {
                showBanner(UiText.Res(R.string.banner_frame_import_failed), isError = true)
            }
        }
    }

    fun deleteCustomOverlay(frameId: String) {
        viewModelScope.launch {
            frameCoordinator.deleteCustomOverlay(frameId)
            settings.mutate { if (it.selectedFrameId == frameId) it.copy(selectedFrameId = "none") else it }
            refreshFramesAndLiveOverlay(settings.value)
        }
    }

    val liveFrames = object : LiveFrames {
        override suspend fun plan(frameId: String, photoAspect: Float, text: String) = frameCoordinator.framePlan(frameId, photoAspect, text)

        override suspend fun overlay(frameId: String, width: Int, height: Int, text: String): Bitmap? =
            frameCoordinator.renderFrameOverlay(frameId, width, height, text)
    }

    /** @param frameText text for the preview; defaults to the live frame text (editors pass their own). */
    suspend fun loadFramePreview(frameId: String, frameText: String? = null): Bitmap? =
        frameCoordinator.loadFramePreview(frameId, frameText ?: _uiState.value.settings.frameText)

    suspend fun loadTemplatePreview(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames = TemplateFrames.NONE): Bitmap? =
        frameCoordinator.loadTemplatePreview(mode, look, title, frames)

    suspend fun loadTemplatePrint(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames): Bitmap? =
        frameCoordinator.renderTemplatePrint(mode, look, title, frames)

    suspend fun loadTemplateStage(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames): CollagePreviewResult? =
        frameCoordinator.loadTemplateStage(mode, look, title, frames)

    /** Template thumbnails for the guests, showing themselves; the settings and phones get the sample photos. */
    suspend fun loadLiveTemplatePreview(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames): Bitmap? =
        frameCoordinator.loadLiveTemplatePreview(mode, look, title, frames)

    /** The template picker opened or closed; afterwards nobody's picture is kept. */
    suspend fun setTemplatePickerOpen(open: Boolean) =
        frameCoordinator.setTemplatePhoto(camera.liveViewBitmap.value.takeIf { open }, _uiState.value.settings.photoLook)

    // ------------------------------------------------------------------ camera / platform

    /** A USB device was attached while the app is running (launch/new intent from the system). */
    fun onUsbDeviceAttached() = camera.onUsbAttachedIntent()

    fun onCameraPermissionGranted() {
        if (_uiState.value.activeProviderInfo?.requiresCameraPermission == true) {
            camera.forceReconnect()
        }
    }

    fun loadPtpDiagnostics() {
        _uiState.update { it.copy(ptpDiagnostics = UiText.Res(R.string.diagnostics_reading)) }
        viewModelScope.launch {
            val text = camera.requestDiagnostics()
            // Closed while the camera was still answering: the next visit starts without old diagnostics.
            _uiState.update { if (it.ptpDiagnostics == null) it else it.copy(ptpDiagnostics = UiText.Plain(text)) }
        }
    }

    private fun loadAppLog() {
        viewModelScope.launch {
            val lines = withContext(dispatchers.io) { diagnostics.recentLog(APP_LOG_LINES) }
            _uiState.update { it.copy(appLog = lines.toImmutableList()) }
        }
    }

    private fun shareAppLog() {
        // The share sheet carries the text itself; Android refuses more than about 1 MB.
        val text = _uiState.value.appLog.orEmpty().joinToString("\n").takeLast(APP_LOG_SHARE_CHARS)
        if (text.isNotEmpty()) _events.trySend(OptiboothEvent.ShareText(UiText.Res(R.string.app_log_subject), text))
    }

    private fun sharePtpDiagnostics() {
        val s = _uiState.value
        val text = (s.ptpDiagnostics as? UiText.Plain)?.value ?: return
        val model = (s.cameraState as? CameraState.Ready)?.model ?: s.activeProviderInfo?.displayName.orEmpty()
        _events.trySend(OptiboothEvent.ShareText(UiText.Res(R.string.diagnostics_share_subject, model), text))
    }

    fun forceReconnect() {
        closeSettings()
        camera.forceReconnect()
    }

    /** [MainActivity.onStart]: restart or nudge the camera after an app switch / screen-off. */
    fun onAppForeground() {
        camera.setInForeground(true)
        viewModelScope.launch { refreshStorage() }
    }

    /** [MainActivity.onStop]: releases the camera while the booth isn't visible. */
    fun onAppBackground() {
        // No more pictures of whoever stands there. One that is only being rendered needs no camera any more.
        val c = _uiState.value.capture
        if ((c.isCaptureActive || c.countdown != null) && !c.isRendering && !c.boomerangRecorded) capture.cancel(keepShots = true)
        camera.setInForeground(false)
    }

    /** Power-saver blackout: no one looks at the live view, so stop decoding frames. */
    fun setLiveViewPaused(paused: Boolean) {
        camera.setLiveViewPaused(paused)
    }

    /** Blackout or slideshow in front of the live view (null: neither), for the web remote. */
    fun setIdleScreen(idle: RemoteIdleScreen?) {
        remoteShutter.idleScreen = idle
    }

    // ------------------------------------------------------------------ banner

    private fun showBanner(msg: UiText, isError: Boolean = true) = showBanner(msg, isError, offersCrashReport = false)

    private fun showBanner(msg: UiText, isError: Boolean, offersCrashReport: Boolean) {
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            _uiState.update { it.copy(bannerMessage = BannerMessage(msg, isError, offersCrashReport)) }
            delay(
                when {
                    offersCrashReport -> CRASH_BANNER_DURATION_MS
                    isError -> ERROR_BANNER_DURATION_MS
                    else -> BANNER_DURATION_MS
                }
            )
            _uiState.update { if (it.bannerMessage?.text == msg) it.copy(bannerMessage = null) else it }
        }
    }

    private fun dismissBanner() {
        bannerJob?.cancel()
        _uiState.update { it.copy(bannerMessage = null) }
    }

    override fun onCleared() {
        settings.flushDetached()
        soundFeedback.release()
        guestWifi.stop()
        shareCoordinator.stop()
        camera.stop()
    }

    internal companion object {
        const val SETTINGS_SAVE_DEBOUNCE_MS = SettingsController.SAVE_DEBOUNCE_MS
        const val FRAME_TEXT_DEBOUNCE_MS = 350L
        const val BANNER_DURATION_MS = 3_200L
        /** Errors tell what to do: long enough to walk up and read them, a tap closes them. */
        const val ERROR_BANNER_DURATION_MS = 9_000L
        /** Time to read it and decide. */
        const val CRASH_BANNER_DURATION_MS = 30_000L
        const val ATTRACT_PHOTO_LIMIT = 30
        private const val STORAGE_RECHECK_MS = 5_000L
        private const val TAG = "OptiboothViewModel"
        private const val APP_LOG_LINES = 3_000
        private const val APP_LOG_SHARE_CHARS = 200_000

        internal fun captureErrorMessage(err: Throwable): UiText = CaptureSessionController.captureErrorMessage(err)

        /** What the web remote shows; only [RemoteShutterState.READY] accepts a trigger. */
        internal fun remoteShutterStatus(s: OptiboothUiState): RemoteShutterStatus = remoteShutterState(s).copy(camera = s.cameraHealth)

        private fun remoteShutterState(s: OptiboothUiState): RemoteShutterStatus {
            val c = s.capture
            return when {
                c.countdown != null -> RemoteShutterStatus(
                    state = if (c.isCapturePaused) RemoteShutterState.PAUSED else RemoteShutterState.COUNTDOWN,
                    countdown = c.countdown,
                    shot = c.collageShotIndex,
                    total = c.collageShotTotal
                )
                c.isCaptureActive -> RemoteShutterStatus(
                    state = RemoteShutterState.CAPTURING,
                    shot = c.collageShotIndex,
                    total = c.collageShotTotal
                )
                s.cameraState !is CameraState.Ready -> RemoteShutterStatus(RemoteShutterState.NO_CAMERA)
                s.isStorageFull -> RemoteShutterStatus(RemoteShutterState.STORAGE_FULL)
                !s.isLiveViewInFront -> RemoteShutterStatus(RemoteShutterState.BUSY)
                else -> RemoteShutterStatus(RemoteShutterState.READY)
            }
        }
    }
}
