package de.optibooth.camera

import android.graphics.RectF
import de.optibooth.render.frame.FramePlan
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import de.optibooth.core.LocalizedException
import de.optibooth.R
import de.optibooth.core.LogTags
import de.optibooth.settings.INTER_SHOT_RANGE_SEC
import de.optibooth.settings.isComposite
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import de.optibooth.core.Log
import de.optibooth.collage.CollageEditorConfig
import de.optibooth.collage.CollageEditorSnapshot
import de.optibooth.collage.CollageService
import de.optibooth.render.CollagePreviewResult
import de.optibooth.collage.CollageSlotState
import de.optibooth.storage.MoveResult
import de.optibooth.storage.PhotoLibrary
import de.optibooth.storage.PhotoStorage
import de.optibooth.storage.PickedTree
import de.optibooth.storage.RestoreResult
import de.optibooth.collage.ResolvedSource
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CameraLook
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.SkinSmoothing
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.stream.Collectors
import kotlin.coroutines.resume
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import de.optibooth.io.AtomicFiles
import de.optibooth.io.MediaFiles
import de.optibooth.render.BitmapCodec
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollageShot
import de.optibooth.render.CollageSlotData
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.render.OverlayRenderer

class CameraRepository(
    private val context: Context,
    private val providers: List<CameraProvider> = listOf(
        UsbCameraProvider(context),
        OnboardCameraProvider(context, CameraCharacteristics.LENS_FACING_FRONT),
        OnboardCameraProvider(context, CameraCharacteristics.LENS_FACING_BACK)
    ),
    /** Process-wide singleton (Hilt): the single owner of the photos directory. */
    private val storage: PhotoStorage,
    private val overlayRenderer: OverlayRenderer = OverlayRenderer(context),
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    /** Self-healing reconnect of stalled live views (on in the app; off in tests with virtual time). */
    private val liveViewWatchdog: Boolean = false,
    private val deviceAvailability: DeviceAvailabilityMonitor = DeviceAvailabilityMonitor(context, providers)
) : CameraController, PhotoLibrary, CollageService {

    init {
        require(providers.isNotEmpty()) { "at least one CameraProvider is needed" }
    }

    companion object {
        /** After the photos have moved: a picture on screen or a download may still read the old file. */
        private const val OLD_FILES_GRACE_MS = 60_000L

        /** How often a photo of a collage is tried again before the session ends. */
        private const val MAX_SHOT_RETRIES = 2
        /** Time for the camera to come back (reconnecting takes a few seconds). */
        private const val RETRY_CAMERA_WAIT_MS = 20_000L
        private const val RESCUE_WAIT_MS = 20_000L
        /** Guests have to take up their pose again. */
        private const val MIN_RETRY_COUNTDOWN_SEC = 3

        private const val TAG = LogTags.APP
        private const val MAX_IMPORT_BYTES = 40 * 1024 * 1024
        private const val MAX_IMPORT_DIM = 6000
        /** One second of the pause between two photos; the way to the shutter takes the rest. */
        internal const val INTER_SHOT_SECOND_MS = 900L
        private const val INTER_SHOT_TICK_MS = 100L
        /** See [CameraProvider.expectPhotoSoon]; whole ticks. */
        private const val PHOTO_AHEAD_MS = 500L
        private const val MIN_BOOMERANG_FRAMES = 4

        /** Fewer photos make a jerky clip: then the live view is recorded instead. */
        private const val BURST_PREVIEW_SHORT_SIDE = 480
        private const val DECODE_AHEAD = 4
        private const val WATCHDOG_TICK_MS = 2_000L

        /** A provider callback (AF, diagnostics) that never answers must not hang the UI. */
        internal const val FOCUS_TIMEOUT_MS = 3_000L
        /** Longer than any countdown, so a tap still counts for the photo it was meant for. */
        internal const val FOCUS_POINT_MS = 30_000L
        internal const val DIAGNOSTICS_TIMEOUT_MS = 5_000L

        internal fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw IllegalArgumentException("image too large (> ${maxBytes / (1024 * 1024)} MB)")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    override val availableProviders: List<CameraProviderInfo> = providers.map { it.info }

    override val connectedProviderIds: StateFlow<Set<String>> = deviceAvailability.connectedIds

    // Recreated on every start(): the repository is a process-wide singleton, while stop() is
    // driven by the (re-creatable) UI lifecycle. A cancelled scope must never be reused.
    private var scope = newScope()

    private fun newScope() = CoroutineScope(SupervisorJob() + dispatchers.mainImmediate)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val captureDispatcher = dispatchers.io.limitedParallelism(1)

    private val _cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
    override val cameraState: StateFlow<CameraState> = _cameraState.asStateFlow()

    private val _liveViewBitmap = MutableStateFlow<Bitmap?>(null)
    override val liveViewBitmap: StateFlow<Bitmap?> = _liveViewBitmap.asStateFlow()

    private val _faces = MutableStateFlow<List<FocusArea>>(emptyList())
    override val faces: StateFlow<List<FocusArea>> = _faces.asStateFlow()

    private val _focusProblems = MutableStateFlow<Set<FocusProblem>>(emptySet())
    override val focusProblems: StateFlow<Set<FocusProblem>> = _focusProblems.asStateFlow()

    private val _cameraHealth = MutableStateFlow(CameraHealth.UNKNOWN)
    override val cameraHealth: StateFlow<CameraHealth> = _cameraHealth.asStateFlow()

    private val _cameraLooks = MutableStateFlow(CameraLooks.NONE)
    override val cameraLooks: StateFlow<CameraLooks> = _cameraLooks.asStateFlow()
    private var focusPointJob: Job? = null

    override val savedPhotoCount: StateFlow<Int> get() = storage.savedCount

    private val _exposureSummary = MutableStateFlow<String?>(null)
    override val exposureSummary: StateFlow<String?> = _exposureSummary.asStateFlow()

    private val _exposureControls = MutableStateFlow<ExposureState?>(null)
    override val exposureControls: StateFlow<ExposureState?> = _exposureControls.asStateFlow()

    override fun setExposure(param: ExposureParam, value: Long) = activeProvider.setExposure(param, value)

    private val _activeProviderInfo = MutableStateFlow(providers.first().info)
    override val activeProviderInfo: StateFlow<CameraProviderInfo> = _activeProviderInfo.asStateFlow()

    private val _capturePaused = MutableStateFlow(false)
    override val capturePaused: StateFlow<Boolean> = _capturePaused.asStateFlow()

    private val retakeRequested = AtomicBoolean(false)

    override fun setCapturePaused(paused: Boolean) {
        _capturePaused.value = paused
    }

    override fun requestRetakeLastShot() {
        retakeRequested.set(true)
    }

    @Volatile
    private var activeProvider: CameraProvider = providers.first()

    @Volatile
    private var desiredOriginalQuality = true
    private var desiredLook: Pair<CameraLook?, SkinSmoothing?> = null to null

    @Volatile
    private var desiredLiveViewQuality = LiveViewQuality.MEDIUM

    private val started = AtomicBoolean(false)
    private val captureBusy = AtomicBoolean(false)
    private var stateCollectJob: Job? = null
    private var liveViewCollectJob: Job? = null
    private var exposureCollectJob: Job? = null
    private var watchdogJob: Job? = null

    /** Last live frame (elapsedRealtime); the watchdog reconnects a session whose stream stalled. */
    @Volatile
    private var lastLiveFrameAt = 0L

    private val photoSourceStore get() = storage.sources

    private val wantsPublicFolder = MutableStateFlow<Boolean?>(null)
    private val photoWork = AtomicInteger()
    private val _isBusy = MutableStateFlow(false)
    override val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()
    private val _moves = MutableSharedFlow<MoveResult>(extraBufferCapacity = 4)
    override val moves: SharedFlow<MoveResult> = _moves.asSharedFlow()

    override fun setPublicFolder(enabled: Boolean) {
        storage.systemGalleryExportEnabled = enabled
        wantsPublicFolder.value = enabled
    }

    private inline fun <T> photoWork(work: () -> T): T {
        photoWork.incrementAndGet()
        _isBusy.value = true
        return try { work() } finally { _isBusy.value = photoWork.decrementAndGet() > 0 }
    }

    /** Runs as long as the booth: the operator may switch the place at any time. */
    private suspend fun keepPhotosInPlace() = wantsPublicFolder.filterNotNull().collectLatest { publicFolder ->
        val result = photoWork { storage.moveTo(publicFolder).also { if (publicFolder) storage.replaceOldCopies() } }
        if (result == MoveResult.UNCHANGED) return@collectLatest
        _moves.emit(result)
        if (result == MoveResult.MOVED) {
            delay(OLD_FILES_GRACE_MS)
            storage.cleanUpAfterMove()
        }
    }

    override fun restorePhotos(folder: Uri): RestoreResult? {
        val picked = PickedTree(context, folder)
        if (!picked.isBoothFolder) return null
        return photoWork { storage.restore(picked.files()) }
    }

    override fun setLiveViewPaused(paused: Boolean) {
        // The pause is no stall: without a fresh start the watchdog would reconnect a healthy
        // camera on its first tick after the slideshow or blackout.
        if (!paused) lastLiveFrameAt = android.os.SystemClock.elapsedRealtime()
        liveViewPaused = paused
        activeProvider.setLiveViewPaused(paused)
    }

    @Volatile
    private var liveViewPaused = false

    override fun storageUsageBytes(): Long = storage.usageBytes()

    override fun freeStorageBytes(): Long = storage.freeBytes()

    override fun listPhotos(): List<File> = storage.list()

    override fun listOriginals(): List<File> = photoSourceStore.listAllSources()

    override fun deletePhoto(file: File): Boolean = storage.delete(file)

    override fun deletePhotos(files: List<File>, withShots: Boolean): Int = storage.delete(files, withShots)

    override fun shotsLeftBy(files: List<File>): Int = photoSourceStore.shotsLeftBy(files)

    override fun deleteAllPhotos() = storage.deleteAll()

    override fun loadCollageSession(photoFile: File): CollageEditorSnapshot? =
        photoSourceStore.loadSession(photoFile)

    override fun shotsOf(photoFile: File): List<CollageShot> {
        val session = photoSourceStore.loadSession(photoFile) ?: return emptyList()
        val config = session.config
        if (!config.mode.isComposite) return emptyList()
        return CollageShot.of(config.mode, config.look, config.photoLook, hasTitle = config.showFooter && config.frameText.isNotBlank()) { index ->
            session.slots.getOrNull(index)?.let { slot -> slot.file?.let { it to slot.mirrored } }
        }
    }

    override fun resolveCleanSource(galleryFile: File): ResolvedSource =
        photoSourceStore.resolveCleanSource(galleryFile)

    override fun listSourcePhotos(): List<File> =
        photoSourceStore.listAllSources()

    override fun buildCollageEditorPreview(
        slots: List<CollageSlotData?>,
        slotFrames: List<String>,
        config: CollageEditorConfig,
        maxW: Int,
        maxH: Int
    ): CollagePreviewResult = overlayRenderer.buildEditableCollagePreview(
        slots = slots,
        mode = config.mode,
        maxW = maxW,
        maxH = maxH,
        frameId = slotFrames.firstOrNull() ?: config.frameId,
        frameText = config.frameText,
        config = config.toCollageConfig(slotFrames)
    )

    override fun saveEditedCollage(
        slots: List<CollageSlotData?>,
        slotStates: List<CollageSlotState>,
        config: CollageEditorConfig,
        overwriteFile: File?
    ): Result<File> = runCatching {
        val slotFrames = slotStates.map { it.frameId }
        val bytes = overlayRenderer.buildEditableCollage(
            slots = slots,
            mode = config.mode,
            quality = config.quality,
            frameId = slotFrames.firstOrNull() ?: config.frameId,
            frameText = config.frameText,
            config = config.toCollageConfig(slotFrames)
        )
        require(bytes.isNotEmpty()) { "collage could not be rendered (no pictures)" }
        val ext = config.outputFormat.extension
        val overwriteTarget = storage.overwriteTarget(overwriteFile, ext)
        val target = overwriteTarget
            ?: storage.newOutputFile(if (config.mode.isComposite) "${config.mode.name}_EDIT_" else "EDIT_", ext)
        // The new version must be durable before the previous one (other format) goes away.
        val outFile = storage.publish(target, bytes, config.outputFormat.mimeType, replaces = overwriteFile.takeIf { overwriteTarget != null })
        photoSourceStore.saveEditorRecipe(outFile, config, slotStates)
        Log.i(
            TAG,
            "COLLAGE_EDITOR_SAVED file=${outFile.name} bytes=${bytes.size} mode=${config.mode.name} overwrite=${overwriteFile != null}"
        )
        outFile
    }

    override fun previewInLook(photoFile: File, look: CollageLook, maxPx: Int): Bitmap? {
        val session = photoSourceStore.loadSession(photoFile) ?: return null
        val config = session.config.copy(look = look)
        return buildCollageEditorPreview(slotDataOf(session), session.slots.map { it.frameId }, config, maxPx, maxPx).bitmap
    }

    override fun saveInLook(photoFile: File, look: CollageLook): Result<File> = runCatching {
        val session = checkNotNull(photoSourceStore.loadSession(photoFile)) { "no recipe for ${photoFile.name}" }
        // A gap would replace a good collage: the photos of a collage just taken are all there, or it is being deleted.
        check(session.slots.none { it.file == null }) { "photos of ${photoFile.name} are gone" }
        saveEditedCollage(slotDataOf(session), session.slots, session.config.copy(look = look), overwriteFile = photoFile).getOrThrow()
    }

    private fun slotDataOf(session: CollageEditorSnapshot): List<CollageSlotData?> =
        session.slots.map { slot -> slot.file?.let { CollageSlotData(bytes = it.readBytes(), mirrored = slot.mirrored) } }

    override fun importPhotoFromUri(uri: Uri): File? {
        return runCatching {
            val rawInput = context.contentResolver.openInputStream(uri)?.use { input ->
                readBounded(input, MAX_IMPORT_BYTES)
            } ?: return null
            // Untrusted input (the picker offers files of any app): never decode at full resolution.
            val bmp = BitmapCodec.decodeUpright(rawInput, MAX_IMPORT_DIM, mirror = false) ?: return null
            try {
                val bytes = java.io.ByteArrayOutputStream().use { baos ->
                    check(bmp.compress(Bitmap.CompressFormat.JPEG, 94, baos)) { "import could not be encoded" }
                    baos.toByteArray()
                }
                val outFile = storage.publish(storage.newOutputFile("IMPORT_", "jpg"), bytes, "image/jpeg", exportToGallery = false)
                photoSourceStore.saveCaptureRecipe(
                    outputFile = outFile,
                    rawShots = listOf(bytes),
                    mirror = false,
                    mode = CaptureMode.SINGLE,
                    frameId = "none",
                    frameText = "",
                    config = CollageConfig(footerText = "")
                )
                outFile
            } finally {
                bmp.recycle()
            }
        }.onFailure {
            Log.w(TAG, "IMPORT_PHOTO_FAIL: ${it.message}")
        }.getOrNull()
    }

    /**
     * Countdown between two collage shots, keeping live view alive via the provider. Pausing
     * restarts it from the full duration.
     *
     * @return true if the guest asked to retake the previous shot.
     */
    private suspend fun ProducerScope<CaptureEvent>.interShotCountdown(
        provider: CameraProvider,
        seconds: Int
    ): Boolean {
        var sec = seconds
        while (sec >= 1) {
            if (retakeRequested.compareAndSet(true, false)) return true
            if (_capturePaused.value) {
                send(CaptureEvent.InterShotCountdown(seconds))
                while (_capturePaused.value) {
                    if (retakeRequested.compareAndSet(true, false)) return true
                    kotlinx.coroutines.delay(INTER_SHOT_TICK_MS)
                }
                sec = seconds
                continue
            }
            send(CaptureEvent.InterShotCountdown(sec))
            var waited = 0L
            var pausedMidSecond = false
            while (waited < INTER_SHOT_SECOND_MS) {
                if (retakeRequested.compareAndSet(true, false)) return true
                if (_capturePaused.value) {
                    pausedMidSecond = true
                    break
                }
                if (sec == 1 && waited == INTER_SHOT_SECOND_MS - PHOTO_AHEAD_MS) provider.expectPhotoSoon()
                val slice = minOf(INTER_SHOT_TICK_MS, INTER_SHOT_SECOND_MS - waited)
                provider.pauseBetweenShots(slice)
                waited += slice
            }
            if (_capturePaused.value) pausedMidSecond = true // tapped during the last slice
            if (!pausedMidSecond) sec--
        }
        return retakeRequested.getAndSet(false) // tapped during the last slice
    }

    /** Like [runCatching] but never swallows coroutine cancellation. */
    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    override fun setProvider(providerId: String) {
        val target = providers.firstOrNull { it.info.id == providerId } ?: providers.first()
        if (target === activeProvider && started.get()) return

        val wasStarted = started.get() && !suspendedInBackground
        if (started.get()) {
            activeProvider.stop()
        }

        activeProvider = target
        _activeProviderInfo.value = target.info
        _liveViewBitmap.value = null
        focusPointJob?.cancel()
        _faces.value = emptyList()
        _focusProblems.value = emptySet()
        _cameraHealth.value = CameraHealth.UNKNOWN
        _cameraLooks.value = CameraLooks.NONE
        _exposureSummary.value = null
        _exposureControls.value = null
        _cameraState.value = CameraState.Disconnected

        target.setDownloadQuality(desiredOriginalQuality)
        desiredLook.let { (look, skin) -> target.setLook(look, skin) }
        target.setLiveViewQuality(desiredLiveViewQuality)
        target.setLiveViewPaused(liveViewPaused)
        bindProviderFlows(target)

        if (wasStarted && !suspendedInBackground) {
            target.start()
        }
        Log.i(TAG, "CAMERA_PROVIDER_SWITCHED id=${target.info.id}")
    }

    private fun bindProviderFlows(provider: CameraProvider) {
        stateCollectJob?.cancel()
        liveViewCollectJob?.cancel()
        exposureCollectJob?.cancel()

        stateCollectJob = scope.launch {
            provider.cameraState.collect {
                _cameraState.value = it
                // A device that turned out to be no camera (phone) must leave the camera list.
                if (it is CameraState.Error) deviceAvailability.refresh()
            }
        }
        liveViewCollectJob = scope.launch {
            launch { provider.faces.collect { _faces.value = it } }
            launch { provider.focusProblems.collect { _focusProblems.value = it } }
            launch { provider.health.collect { _cameraHealth.value = it } }
            launch { provider.looks.collect { _cameraLooks.value = it } }
            provider.liveViewBitmap.collect {
                if (it != null) lastLiveFrameAt = android.os.SystemClock.elapsedRealtime()
                _liveViewBitmap.value = it
            }
        }
        exposureCollectJob = scope.launch {
            launch { provider.exposureControls.collect { _exposureControls.value = it } }
            provider.exposureSummary.collect { _exposureSummary.value = it }
        }
    }

    override fun setDownloadQuality(original: Boolean) {
        desiredOriginalQuality = original
        activeProvider.setDownloadQuality(original)
    }

    override fun setCameraLook(look: CameraLook?, skin: SkinSmoothing?) {
        desiredLook = look to skin
        activeProvider.setLook(look, skin)
    }

    override fun setLiveViewQuality(quality: LiveViewQuality) {
        desiredLiveViewQuality = quality
        activeProvider.setLiveViewQuality(quality)
    }

    override suspend fun triggerFocus(xNorm: Float?, yNorm: Float?): FocusResult {
        focusPointJob?.cancel()
        val provider = activeProvider
        if (xNorm != null) {
            // A tap without a photo must not keep the focus away from the faces of the next guests.
            focusPointJob = scope.launch {
                delay(FOCUS_POINT_MS)
                if (!captureBusy.get()) provider.clearFocusPoint() // a running session clears it at its end
            }
        }
        return awaitFocus(provider, xNorm, yNorm)
    }

    private suspend fun awaitFocus(provider: CameraProvider, xNorm: Float?, yNorm: Float?): FocusResult =
        withTimeoutOrNull(FOCUS_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                provider.triggerFocus(xNorm, yNorm) { result ->
                    if (cont.isActive) cont.resume(result)
                }
            }
        } ?: FocusResult.FAILED.also { Log.w(TAG, "AF_TIMEOUT provider=${provider.info.id}") }

    override suspend fun requestDiagnostics(): String =
        withTimeoutOrNull(DIAGNOSTICS_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                activeProvider.requestDiagnostics { text ->
                    if (cont.isActive) cont.resume(text)
                }
            }
        } ?: "No answer from the camera (timeout)"

    override fun forceReconnect() {
        activeProvider.forceReconnect()
    }

    override fun wakeUpIfStale() {
        if (!started.get()) return
        activeProvider.wakeUpIfStale()
    }

    @Volatile
    private var suspendedInBackground = false

    /** Kept while nothing runs yet: the app may be left before its settings are read. */
    @Volatile
    private var inForeground = true

    @Synchronized
    override fun setInForeground(foreground: Boolean) {
        inForeground = foreground
        if (!started.get()) return
        if (foreground) {
            if (suspendedInBackground) {
                suspendedInBackground = false
                activeProvider.start()
            } else {
                activeProvider.wakeUpIfStale()
            }
        } else if (!captureBusy.get()) {
            // Never pull the camera away mid-session: [endCapture] releases it.
            suspendInBackground()
        }
    }

    private fun suspendInBackground() {
        if (suspendedInBackground) return
        suspendedInBackground = true
        activeProvider.stop()
    }

    @Synchronized
    private fun endCapture() {
        captureBusy.set(false)
        if (!inForeground && started.get()) suspendInBackground()
    }

    override fun start(initialProviderId: String) {
        if (started.getAndSet(true)) return
        if (!scope.isActive) scope = newScope()
        scope.launch(dispatchers.io) {
            storage.prepare()
            storage.sweepOrphans()
            keepPhotosInPlace()
        }
        deviceAvailability.start()
        val target = providers.firstOrNull { it.info.id == initialProviderId } ?: providers.first()
        activeProvider = target
        _activeProviderInfo.value = target.info
        target.setDownloadQuality(desiredOriginalQuality)
        desiredLook.let { (look, skin) -> target.setLook(look, skin) }
        target.setLiveViewQuality(desiredLiveViewQuality)
        target.setLiveViewPaused(liveViewPaused)
        bindProviderFlows(target)
        if (inForeground) target.start() else suspendedInBackground = true
        if (liveViewWatchdog) startWatchdog()
    }

    /**
     * Self-healing for long events: a session that claims to be ready but has not delivered a
     * live frame for [LiveViewWatchdog.STALL_MS] (USB hiccup, camera went to sleep), or that is
     * stuck connecting for [LiveViewWatchdog.CONNECTING_STALL_MS] (lost permission result,
     * hung handshake), is reconnected automatically.
     */
    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            var readySince = 0L
            var connectingSince = 0L
            while (isActive) {
                kotlinx.coroutines.delay(WATCHDOG_TICK_MS)
                val now = android.os.SystemClock.elapsedRealtime()
                val state = _cameraState.value
                if (state is CameraState.Connecting) {
                    readySince = 0L
                    if (connectingSince == 0L) connectingSince = now
                    if (LiveViewWatchdog.isConnectingStuck(now - connectingSince, suspendedInBackground)) {
                        Log.w(TAG, "CONNECTING_STALL ms=${now - connectingSince} provider=${activeProvider.info.id} -> recover")
                        connectingSince = 0L
                        activeProvider.recoverStalled()
                    }
                    continue
                }
                connectingSince = 0L
                if (state !is CameraState.Ready) { readySince = 0L; continue }
                if (readySince == 0L) readySince = now
                val idleFor = now - maxOf(lastLiveFrameAt, readySince)
                if (LiveViewWatchdog.isStalled(idleFor, liveViewPaused, captureBusy.get(), suspendedInBackground, state.traits.hasLiveView)) {
                    Log.w(TAG, "LIVE_VIEW_STALL idleMs=$idleFor provider=${activeProvider.info.id} -> reconnect")
                    lastLiveFrameAt = now
                    readySince = 0L
                    activeProvider.recoverStalled()
                }
            }
        }
    }

    override fun onUsbAttachedIntent() {
        deviceAvailability.refresh()
        activeProvider.onUsbAttachedIntent()
    }

    // All of them: the camera may be changed while a session runs.
    override fun setSessionRunning(running: Boolean) = providers.forEach { it.setSessionRunning(running) }

    override fun expectPhotoSoon() = activeProvider.expectPhotoSoon()

    private val keepShots = AtomicBoolean(false)

    /** A cancelled session is still saving its photos. */
    private val rescuing = MutableStateFlow(false)

    override fun keepShotsWhenCancelled() = keepShots.set(true)

    override fun capturePhoto(
        frameId: String,
        frameText: String,
        afBeforeShutter: Boolean,
        mirrorPhoto: Boolean,
        mode: CaptureMode,
        quality: PhotoQuality,
        collageConfig: CollageConfig,
        outputFormat: OutputFormat,
        maxFileSizeBytes: Int,
        interShotSec: Int,
        collageBaseMaxPx: Int,
        burstBoomerang: Boolean,
        boomerangMs: Long
    ): Flow<CaptureEvent> = channelFlow {
        if (_cameraState.value !is CameraState.Ready) {
            send(CaptureEvent.Completed(Result.failure(LocalizedException(R.string.capture_error_not_ready, "camera not ready"))))
            return@channelFlow
        }
        // The photos of a collage somebody left are still being saved: that ends, unlike another session.
        withTimeoutOrNull(RESCUE_WAIT_MS) { rescuing.first { !it } }
        if (!captureBusy.compareAndSet(false, true)) {
            send(CaptureEvent.Completed(Result.failure(LocalizedException(R.string.capture_error_busy, "capture already running"))))
            return@channelFlow
        }

        val provider = activeProvider
        val totalShots = mode.photoCount
        retakeRequested.set(false)
        keepShots.set(false)

        if (mode == CaptureMode.BOOMERANG) {
            try {
                val result = runCatchingCancellable {
                    val burst = burstBoomerang && (_cameraState.value as? CameraState.Ready)?.traits?.canBurst == true
                    val clip = (if (burst) burstClip(provider, afBeforeShutter, boomerangMs) { send(it) } else null) ?: liveViewClip(boomerangMs) { send(it) }
                    send(CaptureEvent.Recorded)
                    saveBoomerang(clip, mirrorPhoto, frameId, frameText, collageConfig.photoLook)
                }
                send(CaptureEvent.Completed(result))
            } finally {
                provider.clearFocusPoint()
                endCapture()
            }
            return@channelFlow
        }

        /** Photos that are not saved yet. */
        val unsaved = mutableListOf<ByteArray>()
        suspend fun saveUnsaved(): Int {
            val shots = unsaved.toList().also { unsaved.clear() }
            return withContext(NonCancellable) { shots.count { saveSingleShot(it, mirrorPhoto, quality, outputFormat, maxFileSizeBytes, collageConfig) } }
        }
        try {
            val result = runCatchingCancellable {
                var capturedShotsForSession: List<ByteArray> = emptyList()
                val finalBytes = if (!mode.isComposite) {
                    val raw = provider.captureRawShot(
                        useAf = afBeforeShutter,
                        onAfState = { trySend(CaptureEvent.AfState(it.locked, it.areas)) },
                        onShutterFired = { trySend(CaptureEvent.ShutterFired) }
                    )
                    unsaved += raw
                    capturedShotsForSession = listOf(raw)
                    overlayRenderer.processSinglePhoto(
                        raw, mirrorPhoto, frameId, quality, frameText,
                        outputFormat = outputFormat,
                        maxFileSizeBytes = maxFileSizeBytes,
                        photoLook = collageConfig.photoLook
                    )
                } else {
                    val shots = unsaved
                    val interShotMax = interShotSec.coerceIn(INTER_SHOT_RANGE_SEC)
                    var baseJob: Job? = null
                    var idx = 1
                    var failures = 0 // of the current photo
                    while (idx <= totalShots) {
                        // Pause is only offered during a countdown. One tapped as it ran out has no
                        // resume button any more: drop it, waiting here would hang the session.
                        _capturePaused.value = false
                        retakeRequested.set(false) // would discard the next photo instead of the one it was meant for
                        send(CaptureEvent.ShotProgress(idx, totalShots))
                        val shot = runCatchingCancellable {
                            provider.captureRawShot(
                                useAf = afBeforeShutter,
                                onAfState = { trySend(CaptureEvent.AfState(it.locked, it.areas)) },
                                onShutterFired = { trySend(CaptureEvent.ShutterFired) }
                            )
                        }
                        val raw = shot.getOrElse { e ->
                            // One missed focus or a cable that slipped must not cost the photos taken so far.
                            // The first photo has nothing to lose: its error is told right away.
                            if (shots.isEmpty() || ++failures > MAX_SHOT_RETRIES) throw e
                            Log.w(TAG, "SHOT_RETRY shot=$idx/$totalShots failure=$failures", e)
                            send(CaptureEvent.ShotRetaken(idx))
                            send(CaptureEvent.ShotFailed(idx))
                            withTimeoutOrNull(RETRY_CAMERA_WAIT_MS) { _cameraState.first { it is CameraState.Ready } } ?: throw e
                            // Ready may be another camera by now; the one of this session is stopped.
                            if (activeProvider !== provider) throw e
                            val retakePrevious = interShotCountdown(provider, maxOf(interShotMax, MIN_RETRY_COUNTDOWN_SEC))
                            send(CaptureEvent.InterShotCountdown(null))
                            if (activeProvider !== provider) throw e
                            if (retakePrevious) {
                                baseJob?.cancel()
                                shots.removeAt(shots.size - 1)
                                idx--
                                failures = 0
                                send(CaptureEvent.ShotRetaken(idx))
                            }
                            null
                        } ?: continue
                        failures = 0
                        shots.add(raw)
                        if (collageBaseMaxPx > 0 && idx < totalShots) {
                            // Off the capture thread: the inter-shot countdown must not wait for
                            // the render. The last shot gets none (the print render needs the CPU).
                            val snapshot = shots.toList()
                            baseJob?.cancel()
                            baseJob = launch(dispatchers.default) {
                                runCatchingCancellable {
                                    overlayRenderer.buildCollageBase(
                                        shots = snapshot,
                                        mode = mode,
                                        maxW = collageBaseMaxPx,
                                        maxH = collageBaseMaxPx,
                                        mirror = mirrorPhoto,
                                        frameId = frameId,
                                        frameText = frameText,
                                        config = collageConfig
                                    )
                                }.onSuccess { send(CaptureEvent.CollageProgress(it, snapshot.size)) }
                                    .onFailure { Log.w(TAG, "collage_base_failed", it) }
                            }
                        }
                        if (idx < totalShots) {
                            if (collageBaseMaxPx <= 0) runCatchingCancellable {
                                val previewBmp = overlayRenderer.buildCollagePreview(
                                    shots = shots,
                                    mode = mode,
                                    mirror = mirrorPhoto,
                                    frameId = frameId,
                                    frameText = frameText,
                                    config = collageConfig
                                )
                                send(CaptureEvent.IntermediateShot(previewBmp))
                            }
                            val retake = interShotCountdown(provider, interShotMax)
                            send(CaptureEvent.InterShotCountdown(null))
                            if (retake) {
                                baseJob?.cancel() // a late base would still show the discarded shot
                                shots.removeAt(shots.size - 1)
                                send(CaptureEvent.ShotRetaken(idx))
                                continue
                            }
                        }
                        idx++
                    }
                    capturedShotsForSession = shots.toList()
                    overlayRenderer.buildCollage(shots, mode, quality, mirrorPhoto, frameId, frameText, collageConfig)
                }

                val prefix = if (mode.isComposite) "${mode.name}_" else "IMG_"
                val outFile = storage.publish(storage.newOutputFile(prefix, outputFormat.extension), finalBytes, outputFormat.mimeType)
                unsaved.clear()
                if (capturedShotsForSession.isNotEmpty()) {
                    photoSourceStore.saveCaptureRecipe(
                        outputFile = outFile,
                        rawShots = capturedShotsForSession,
                        mirror = mirrorPhoto,
                        mode = mode,
                        frameId = frameId,
                        frameText = frameText,
                        config = collageConfig,
                        quality = quality,
                        outputFormat = outputFormat
                    )
                    if (mode.isComposite) {
                        storage.exportSingleShots(outFile.nameWithoutExtension, capturedShotsForSession)
                    }
                }
                Log.i(
                    TAG,
                    "MVP_PHOTO_SAVED provider=${provider.info.id} file=${outFile.name} bytes=${finalBytes.size} fmt=${outputFormat.name} frame=$frameId mirror=$mirrorPhoto mode=${mode.name} qual=${quality.name}"
                )
                outFile
            }
            if (result.isFailure && unsaved.isNotEmpty()) send(CaptureEvent.ShotsKept(saveUnsaved()))
            send(CaptureEvent.Completed(result))
        } catch (e: CancellationException) {
            if (keepShots.get() && unsaved.isNotEmpty()) {
                rescuing.value = true
                saveUnsaved()
            }
            throw e
        } finally {
            provider.clearFocusPoint() // a tap counts for all photos of its session, not for the next guests
            endCapture()
            rescuing.value = false
        }
    }.flowOn(captureDispatcher)

    /** A photo of a collage that will not be finished becomes one of its own; with its source, the editor can still make a collage. */
    private fun saveSingleShot(
        raw: ByteArray,
        mirror: Boolean,
        quality: PhotoQuality,
        outputFormat: OutputFormat,
        maxFileSizeBytes: Int,
        config: CollageConfig
    ): Boolean = runCatching {
        val rendered = runCatching {
            overlayRenderer.processSinglePhoto(
                raw, mirror, "none", quality, "",
                outputFormat = outputFormat, maxFileSizeBytes = maxFileSizeBytes, photoLook = config.photoLook
            )
        }.onFailure { Log.w(TAG, "SHOT_KEPT_UNEDITED", it) }.getOrNull()
        // Better the picture of the camera than none.
        val format = if (rendered != null) outputFormat else OutputFormat.JPEG
        val outFile = storage.publish(storage.newOutputFile("IMG_", format.extension), rendered ?: raw, format.mimeType)
        photoSourceStore.saveCaptureRecipe(
            outputFile = outFile, rawShots = listOf(raw), mirror = mirror, mode = CaptureMode.SINGLE,
            frameId = "none", frameText = "", config = config, quality = quality, outputFormat = outputFormat
        )
        Log.i(TAG, "COLLAGE_SHOT_KEPT file=${outFile.name}")
    }.onFailure { Log.w(TAG, "COLLAGE_SHOT_LOST", it) }.isSuccess

    /** Recorded frames of a boomerang, not yet turned into a video. */
    private class Clip(
        val count: Int,
        val durationMs: Long,
        val source: String,
        val videoSize: Pair<Int, Int>,
        /** The encoder frees each frame, otherwise [close] does. */
        val singleUse: Boolean,
        val frames: Sequence<Bitmap>,
        val close: () -> Unit = {}
    )

    /**
     * Photos in quick succession: sharp, unlike the live view. The photos appear on screen
     * as they arrive, because the camera sends no live view meanwhile.
     * @return null if the camera did not deliver: the guests get a clip of the live view instead.
     */
    private suspend fun burstClip(provider: CameraProvider, useAf: Boolean, durationMs: Long, emit: suspend (CaptureEvent) -> Unit): Clip? {
        val photos = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        runCatchingCancellable {
            coroutineScope {
                val started = CompletableDeferred<Unit>()
                val preview = Channel<ByteArray>(Channel.CONFLATED)
                val progress = launch {
                    emit(CaptureEvent.Recording(0f))
                    started.await()
                    val steps = 20
                    for (i in 1..steps) {
                        delay(durationMs / steps)
                        emit(CaptureEvent.Recording(i / steps.toFloat()))
                    }
                    emit(CaptureEvent.Recording(null))
                }
                val show = launch(dispatchers.default) {
                    for (jpeg in preview) BitmapCodec.decodeUnrotated(jpeg, BURST_PREVIEW_SHORT_SIDE)?.let {
                        lastLiveFrameAt = android.os.SystemClock.elapsedRealtime()
                        _liveViewBitmap.value = it
                    }
                }
                try {
                    provider.captureBurst(durationMs, useAf, onShutterFired = { started.complete(Unit) }) { jpeg ->
                        photos += jpeg
                        preview.trySend(jpeg)
                    }
                } finally {
                    preview.close()
                    show.cancel()
                    progress.cancel()
                }
            }
        }.onFailure { Log.w(TAG, "BOOMERANG_BURST_FAIL", it) }
        val taken = photos.toList()
        if (taken.size < BoomerangMath.minPhotos(durationMs)) {
            Log.w(TAG, "BOOMERANG_FALLBACK photos=${taken.size}")
            return null
        }
        emit(CaptureEvent.Recording(null))
        val (w, h) = withContext(dispatchers.default) { BitmapCodec.orientedSize(taken.first()) } ?: return null
        val size = BoomerangMath.videoSize(w, h, BoomerangMath.PHOTO_LONG_SIDE)
        // A few at a time: decoding takes longer than the rest, all at once would need ~170 MB.
        val frames = taken.asSequence().chunked(DECODE_AHEAD).flatMap { few ->
            few.parallelStream().map { BitmapCodec.decodeSampledBytes(it, minOf(size.first, size.second)) }.collect(Collectors.toList()).filterNotNull()
        }
        return Clip(taken.size, durationMs, "burst", size, singleUse = true, frames)
    }

    /** Live view, sampled at up to 15 fps and kept as small RGB_565 copies (the provider reuses its bitmaps). */
    private suspend fun liveViewClip(durationMs: Long, emit: suspend (CaptureEvent) -> Unit): Clip {
        if (liveViewPaused) throw LocalizedException(R.string.capture_error_not_ready, "the live view is paused")
        val frames = ArrayList<Bitmap>()
        try {
            emit(CaptureEvent.Recording(0f))
            val start = android.os.SystemClock.elapsedRealtime()
            var last = 0L
            kotlinx.coroutines.withTimeoutOrNull(durationMs) {
                _liveViewBitmap.collect { bmp ->
                    if (bmp == null || bmp.isRecycled) return@collect
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - last < BoomerangMath.minFrameIntervalMs) return@collect
                    last = now
                    frames += BoomerangEncoder.snapshot(bmp)
                    emit(CaptureEvent.Recording(((now - start).toFloat() / durationMs).coerceIn(0f, 1f)))
                }
            }
            val duration = android.os.SystemClock.elapsedRealtime() - start
            emit(CaptureEvent.Recording(null))
            if (frames.size < MIN_BOOMERANG_FRAMES) {
                throw LocalizedException(R.string.capture_error_boomerang_frames, "too few live frames for a boomerang (${frames.size})")
            }
            val size = BoomerangMath.videoSize(frames[0].width, frames[0].height)
            return Clip(frames.size, duration, "live", size, singleUse = false, frames.asSequence()) { frames.forEach { it.recycle() } }
        } catch (t: Throwable) {
            frames.forEach { it.recycle() }
            throw t
        }
    }

    /** Encodes a forward/backward loop as MP4 with the same look, mirroring and frame as a single photo. */
    private suspend fun saveBoomerang(
        clip: Clip,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        look: de.optibooth.settings.PhotoLook
    ): File {
        val started = android.os.SystemClock.elapsedRealtime()
        val aspect = clip.videoSize.let { (w, h) -> w / h.toFloat() }
        val plan = runCatching { overlayRenderer.framePlan(frameId, aspect, frameText) }.getOrDefault(FramePlan.over(aspect))
        val (w, h) = if (plan.aspect == aspect) clip.videoSize else clip.videoSize.let { (w, h) -> plan.pictureSize(w, h) }.let { (w, h) -> BoomerangMath.videoSize(w, h) }
        val (left, top, right, bottom) = plan.photoRect(0f, 0f, w.toFloat(), h.toFloat())
        val fps = BoomerangMath.playbackFps(clip.count, clip.durationMs)
        var overlay: Bitmap? = null
        var tmp: File? = null
        try {
            overlay = runCatching { overlayRenderer.renderFrameOverlay(frameId, w, h, frameText) }.getOrNull()
            val target = storage.newOutputFile("BOOM_", MediaFiles.VIDEO_EXTENSION)
            // Temp next to the target (AtomicFiles naming): swept by PhotoStorage.prepare() after a crash.
            val temp = storage.newTempFile(target).also { tmp = it }
            val job = currentCoroutineContext()[Job]
            BoomerangEncoder(w, h, fps, RectF(left, top, right, bottom)).encode(clip.frames, mirror, temp, clip.singleUse, checkpoint = { job?.ensureActive() }) { composed ->
                val looked = GpuEffectsRenderer.applyPhotoLook(composed, look)
                overlay?.let { android.graphics.Canvas(looked).drawBitmap(it, 0f, 0f, null) }
                looked
            }
            val outFile = storage.publishFile(temp, target, MediaFiles.VIDEO_MIME)
            Log.i(
                TAG,
                "BOOMERANG_SAVED file=${outFile.name} source=${clip.source} frames=${clip.count} durationMs=${clip.durationMs} fps=$fps " +
                    "size=${w}x$h bytes=${outFile.length()} encodeMs=${android.os.SystemClock.elapsedRealtime() - started}"
            )
            return outFile
        } finally {
            clip.close()
            tmp?.delete()
            overlay?.recycle()
        }
    }

    override fun stop() {
        started.set(false)
        suspendedInBackground = false
        stateCollectJob?.cancel(); stateCollectJob = null
        liveViewCollectJob?.cancel(); liveViewCollectJob = null
        exposureCollectJob?.cancel(); exposureCollectJob = null
        watchdogJob?.cancel(); watchdogJob = null
        activeProvider.stop()
        deviceAvailability.stop()
        scope.cancel()
    }
}

/** Pure stall rule of the live-view watchdog (unit-tested). */
internal object LiveViewWatchdog {
    const val STALL_MS = 12_000L

    /** Longer than the USB permission timeout, so a pending dialog gets its chance first. */
    const val CONNECTING_STALL_MS = 45_000L

    /** [hasLiveView] false: no frames is the normal state of this body, a reconnect would only loop. */
    fun isStalled(
        idleMs: Long,
        liveViewPaused: Boolean,
        capturing: Boolean,
        inBackground: Boolean,
        hasLiveView: Boolean
    ): Boolean =
        hasLiveView && !liveViewPaused && !capturing && !inBackground && idleMs >= STALL_MS

    fun isConnectingStuck(connectingMs: Long, inBackground: Boolean): Boolean =
        !inBackground && connectingMs >= CONNECTING_STALL_MS
}
