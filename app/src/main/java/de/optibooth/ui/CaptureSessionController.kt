package de.optibooth.ui

import de.optibooth.camera.CameraRepository
import de.optibooth.settings.ChristmasFrames
import de.optibooth.core.LocalizedException
import android.graphics.Bitmap
import de.optibooth.core.Log
import de.optibooth.R
import de.optibooth.audio.SoundFeedback
import de.optibooth.camera.CameraState
import de.optibooth.camera.CaptureEvent
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollagePreviewResult
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.COLLAGE_REVIEW_RANGE_SEC
import de.optibooth.collage.CollageService
import de.optibooth.share.PhotoShareInfo
import de.optibooth.settings.INTER_SHOT_RANGE_SEC
import de.optibooth.settings.isComposite
import de.optibooth.ui.components.PHOTO_MOMENT_MS
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import de.optibooth.camera.FocusResult
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameStore
import de.optibooth.render.OverlayRenderer
import de.optibooth.camera.CameraController
import de.optibooth.core.DispatcherProvider
import de.optibooth.storage.PhotoLibrary
import de.optibooth.ptp.PtpTransportException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * One capture session as a single state machine: countdown (pausable) → shots (driven by the
 * repository's capture flow) → review preview → fly-out. Owns [CaptureUiState].
 */
internal class CaptureSessionController(
    private val camera: CameraController,
    private val library: PhotoLibrary,
    private val sound: SoundFeedback,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<CaptureUiState>,
    private val screen: () -> OptiboothUiState,
    private val onBanner: (text: UiText, isError: Boolean) -> Unit,
    private val onClearBanner: () -> Unit,
    private val onOpenInGallery: (File) -> Unit,
    /** Renders immersive bases; null = immersive capture unavailable. */
    private val baseRenderer: CollageBaseRenderer? = null,
    private val collages: CollageService? = null,
    private val shareInfo: suspend (File) -> PhotoShareInfo? = { null },
    /** The file of a photo has changed. */
    private val onPhotoChanged: (File) -> Unit = {},
    private val decode: (File, maxDim: Int) -> Bitmap? = OverlayRenderer::decodeSampledBitmap
) {
    /** Look of the running collage; null for anything that is reviewed small. */
    private var reviewLook: CollageLook? = null
    private var reviewMode = CaptureMode.SINGLE
    private var restyleJob: Job? = null
    private val restyleMutex = Mutex()

    private var sessionJob: Job? = null
    private var reviewJob: Job? = null
    private var afJob: Job? = null

    // immersive capture (see ImmersiveCaptureState)
    private var baseJob: Job? = null
    private var focusJob: Job? = null
    /** Bases by number of baked photos: a retake steps back one. */
    private val immersiveBases = HashMap<Int, CollagePreviewResult>()
    private var shotsTaken = 0

    /** Photos saved from a collage that could not be finished. */
    private var shotsKept = 0

    init {
        scope.launch {
            camera.capturePaused.collect { paused -> state.update { it.copy(isCapturePaused = paused) } }
        }
    }

    private val isPaused: Boolean get() = camera.capturePaused.value

    /**
     * Starts a session (countdown → shots → review). Returns false if none was started.
     * [onFinished] runs exactly once per started session: with the saved photo, or null when the
     * session failed or was cancelled.
     */
    fun start(onFinished: ((File?) -> Unit)? = null): Boolean {
        val current = screen()
        if (current.cameraState !is CameraState.Ready) return false
        if (state.value.isCaptureActive || state.value.countdown != null) return false
        if (current.showGallery || current.showSettings) return false
        // Full storage would fail only after the guests posed (or corrupt a write): refuse up front.
        if (library.freeStorageBytes() < MIN_FREE_STORAGE_BYTES) {
            onBanner(UiText.Res(R.string.banner_storage_full), true)
            return false
        }
        val finished = AtomicBoolean(false)
        val report: (File?) -> Unit = { file -> if (finished.compareAndSet(false, true)) onFinished?.invoke(file) }

        val settings = current.boothSettings
        val countdownSec = settings.countdownSec.coerceIn(1, 10)
        val realFramePool = realFramePool(current.availableFrames)
        val mode = settings.captureMode
        // Drop ids of frames that no longer exist (e.g. deleted uploads still persisted).
        val storedFramePool = settings.collageFramePool.filterTo(mutableSetOf()) { it in realFramePool }
        val randomPool = randomFramePool(storedFramePool, current.availableFrames)
        val frameId = resolveActiveFrameId(settings.selectedFrameId, randomPool)
        // The mix belongs to "random": a frame picked by name, or none, is what every photo gets.
        val effectiveFramePool = if (settings.selectedFrameId == FrameStore.RANDOM_FRAME_ID) randomPool else emptySet()
        val collageConfig = CollageConfig(
            showFooter = settings.collageShowFooter,
            framesOnCollages = settings.framesOnCollages,
            look = settings.collageLook,
            footerText = settings.frameText,
            outputFormat = settings.outputFormat,
            maxFileSizeBytes = settings.maxFileSizePreset.maxBytes,
            framePool = effectiveFramePool,
            smartCropEnabled = settings.smartCropEnabled,
            photoLook = settings.photoLook
        )
        val photoTotal = mode.photoCount
        // The immersive stage is built around the live image; without one the classic collage flow runs.
        val renderer = baseRenderer.takeIf { settings.immersiveCollage && mode.isComposite && current.cameraTraits.hasLiveView }

        reviewJob?.cancel()
        resetImmersive()
        shotsKept = 0
        // The setup shows its first photo itself.
        reviewMode = mode
        reviewLook = settings.collageLook.takeIf { mode.isComposite && collages != null && !current.showSetup }
        state.update {
            it.copy(
                collageReview = null,
                miniPreviewBitmap = null,
                miniPreviewFile = null,
                miniPreviewInteractive = false,
                miniPreviewRemainingSec = 0,
                isCaptureActive = true,
                collageShotIndex = if (photoTotal > 1) 1 else 0,
                collageShotTotal = if (photoTotal > 1) photoTotal else 0,
                immersive = renderer?.let {
                    val pauseMs = settings.interShotSec.coerceIn(INTER_SHOT_RANGE_SEC) * CameraRepository.INTER_SHOT_SECOND_MS
                    ImmersiveCaptureState(mode, photoTotal, timing = ImmersiveTiming.forPause(pauseMs))
                }
            )
        }
        if (renderer != null) {
            // the empty template renders during the countdown; shot bases come from the capture flow
            baseJob = scope.launch {
                val base = try {
                    renderer.render(emptyList(), mode, false, frameId, settings.frameText, collageConfig)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "immersive_base_failed", t)
                    null
                } ?: return@launch
                immersiveBases[0] = base
                state.update { s -> s.copy(immersive = s.immersive?.let { im -> if (im.base == null) im.copy(base = base) else im }) }
            }
        }

        camera.setSessionRunning(true)
        val job = scope.launch {
            runCountdown(countdownSec, isPhoto = mode != CaptureMode.BOOMERANG)
            state.update { it.copy(countdown = null) }
            try {
                captureFlowOf(
                    camera.capturePhoto(
                frameId = frameId,
                frameText = settings.frameText,
                afBeforeShutter = settings.afBeforeShutter,
                mirrorPhoto = false, // only the live view is like a mirror: writing stays readable
                mode = mode,
                quality = settings.photoQuality,
                collageConfig = collageConfig,
                outputFormat = settings.outputFormat,
                maxFileSizeBytes = settings.maxFileSizePreset.maxBytes,
                interShotSec = settings.interShotSec,
                collageBaseMaxPx = if (renderer != null) IMMERSIVE_BASE_MAX_PX else 0,
                burstBoomerang = settings.burstBoomerang
                    )
                ).collect { event ->
                    if (event is CaptureEvent.Completed) report(event.result.getOrNull())
                    onCaptureEvent(event)
                }
            } catch (e: CaptureTimeoutException) {
                // Cancelling the flow releases the repository's busy flag; tell the guest.
                Log.w(TAG, "capture_timeout", e)
                onCaptureEvent(CaptureEvent.Completed(Result.failure(e)))
            }
        }
        sessionJob = job
        // Clears the busy flag on success, failure and cancellation alike. A newer session that
        // already replaced this job owns the flag, so a late completion must not clear it.
        job.invokeOnCompletion {
            if (sessionJob === job || sessionJob == null) {
                camera.setSessionRunning(false)
                camera.setCapturePaused(false) // a late tap must not outlive its session
                // an immersive session only outlives its flow as the review of a saved collage
                state.update { it.copy(isCaptureActive = false, isRendering = false, immersive = it.immersive?.takeIf { im -> im.result != null }) }
            }
            report(null)
        }
        return true
    }

    /** Session watchdog: no capture progress for [CAPTURE_IDLE_TIMEOUT_MS] (pauses excluded) aborts it. */
    private fun captureFlowOf(flow: Flow<CaptureEvent>) =
        flow.withInactivityTimeout(CAPTURE_IDLE_TIMEOUT_MS, CAPTURE_WATCHDOG_TICK_MS) { isPaused }

    /** Pausing restarts the countdown from the full duration once resumed. */
    private suspend fun runCountdown(countdownSec: Int, isPhoto: Boolean) {
        var sec = countdownSec
        while (sec >= 1) {
            if (isPaused) {
                state.update { it.copy(countdown = countdownSec, afStatus = null, afIndicator = null, focusAreas = persistentListOf()) }
                camera.capturePaused.first { !it }
                sec = countdownSec
                continue
            }
            onClearBanner()
            state.update { it.copy(countdown = sec, afStatus = null, afIndicator = null, focusAreas = persistentListOf()) }
            beep(isAccent = sec == 1)
            suspend fun pausedWithin(ms: Long) = withTimeoutOrNull(ms) { camera.capturePaused.first { it } } != null
            var pausedMidSecond = pausedWithin(500L)
            if (!pausedMidSecond) {
                if (sec == 1 && isPhoto) camera.expectPhotoSoon()
                pausedMidSecond = pausedWithin(500L)
            }
            if (!pausedMidSecond) sec--
        }
    }

    private suspend fun onCaptureEvent(event: CaptureEvent) {
        when (event) {
            is CaptureEvent.ShotProgress -> state.update {
                it.copy(
                    shotProgressText = if (event.total > 1) {
                        UiText.Res(R.string.capture_shot_progress, event.index, event.total)
                    } else {
                        UiText.Res(R.string.capture_in_progress)
                    },
                    collageShotIndex = if (event.total > 1) event.index else 0,
                    collageShotTotal = if (event.total > 1) event.total else 0,
                    canRetakeLastShot = false,
                    isRendering = false,
                    immersive = it.immersive?.copy(focusShot = event.index - 1)
                )
            }
            is CaptureEvent.InterShotCountdown -> {
                state.update { it.copy(countdown = event.seconds, canRetakeLastShot = event.seconds != null) }
                if (event.seconds != null && !isPaused) beep(isAccent = event.seconds == 1)
            }
            is CaptureEvent.ShotRetaken -> {
                focusJob?.cancel()
                shotsTaken = event.index - 1
                state.update { it.copy(immersive = it.immersive?.let(::stepBackImmersive)) }
                state.update {
                    it.copy(
                        miniPreviewBitmap = null,
                        miniPreviewFile = null,
                        miniPreviewInteractive = false,
                        miniPreviewRemainingSec = 0,
                        canRetakeLastShot = false,
                        isRendering = false
                    )
                }
            }
            is CaptureEvent.ShotFailed -> onBanner(UiText.Res(R.string.banner_shot_retry, event.index), true)
            is CaptureEvent.AfState -> {
                val st = when (event.locked) {
                    null -> AfStatus.FOCUSING
                    true -> AfStatus.SUCCESS
                    false -> AfStatus.FAILED
                }
                state.update { it.copy(afStatus = st, afIndicator = it.afIndicator?.copy(status = st), focusAreas = event.areas.toImmutableList()) }
                if (event.locked != null) {
                    scope.launch {
                        delay(AF_RESULT_MS)
                        state.update { it.copy(afStatus = null, afIndicator = it.afIndicator?.copy(status = AfStatus.IDLE), focusAreas = persistentListOf()) }
                    }
                }
            }
            CaptureEvent.ShutterFired -> {
                if (screen().settings.soundEnabled) sound.playShutterBeep()
                flash()
                freezeImmersiveShot()
                state.update { it.copy(isRendering = it.collageShotIndex == it.collageShotTotal) } // both 0 for a single photo
            }
            is CaptureEvent.CollageProgress -> onCollageProgress(event.base, event.filled)
            is CaptureEvent.IntermediateShot -> state.update {
                it.copy(
                    miniPreviewBitmap = event.bitmap,
                    miniPreviewFile = null,
                    miniPreviewInteractive = false,
                    miniPreviewRemainingSec = 0
                )
            }
            is CaptureEvent.ShotsKept -> shotsKept = event.count
            is CaptureEvent.Recording -> {
                if (event.progress == 0f && screen().settings.soundEnabled) sound.playShutterBeep()
                state.update {
                    it.copy(
                        boomerangRecording = event.progress,
                        boomerangProcessing = event.progress == null
                    )
                }
            }
            CaptureEvent.Recorded -> state.update { it.copy(boomerangRecorded = true) }
            is CaptureEvent.Completed -> {
                state.update {
                    it.copy(
                        shotProgressText = null,
                        collageShotIndex = 0,
                        collageShotTotal = 0,
                        canRetakeLastShot = false,
                        isRendering = false,
                        boomerangRecording = null,
                        boomerangProcessing = false,
                        boomerangRecorded = false
                    )
                }
                event.result.fold(
                    onSuccess = { file ->
                        val immersive = state.value.immersive != null
                        val maxDim = if (immersive || reviewLook != null) REVIEW_PX else 960
                        val bmp = withContext(dispatchers.default) { decode(file, maxDim) }
                        if (bmp != null) {
                            state.update { it.copy(immersive = it.immersive?.copy(result = bmp, focusShot = it.immersive.shotTotal)) }
                            showReview(bmp, file)
                        } else {
                            state.update { it.copy(immersive = null) }
                            onBanner(UiText.Res(R.string.banner_photo_decode_failed), true)
                        }
                    },
                    onFailure = { err ->
                        Log.w(TAG, "capture_failed", err)
                        state.update { it.copy(immersive = null) }
                        val cause = captureErrorMessage(err)
                        onBanner(if (shotsKept > 0) UiText.Res(R.string.banner_shots_kept, cause) else cause, true)
                    }
                )
            }
        }
    }

    private fun flash() {
        scope.launch {
            state.update { it.copy(showFlash = true) }
            delay((state.value.immersive?.timing ?: ImmersiveTiming()).flashMs)
            state.update { it.copy(showFlash = false) }
        }
    }

    private fun showReview(bitmap: Bitmap, file: File) {
        reviewJob?.cancel()
        val reviewSec = screen().settings.reviewSec.coerceIn(2, 30)
        val look = reviewLook
        val collageSec = screen().settings.collageReviewSec.coerceIn(COLLAGE_REVIEW_RANGE_SEC)
        if (look != null && collageSec > 0) {
            showCollageReview(bitmap, file, look, collageSec)
            return
        }
        reviewJob = scope.launch {
            if (state.value.immersive != null) {
                // Pulls back to the whole collage and ends; then like every other photo.
                delay(IMMERSIVE_REVEAL_MS)
                resetImmersive()
                state.update { it.copy(immersive = null) }
            }
            // Every photo starts large, see MiniPreviewAndFlyOverlay.
            var momentMs = PHOTO_MOMENT_MS
            for (sec in reviewSec downTo 1) {
                state.update {
                    it.copy(
                        miniPreviewBitmap = bitmap,
                        miniPreviewFile = file,
                        miniPreviewInteractive = true,
                        miniPreviewRemainingSec = sec
                    )
                }
                delay(1000 + momentMs)
                momentMs = 0L
            }
            dismissReview()
        }
    }

    /** Time to scan the code and to try the styles. */
    private fun showCollageReview(bitmap: Bitmap, file: File, look: CollageLook, seconds: Int) {
        reviewJob = scope.launch {
            // The immersive view first pulls back from the last photo to the whole collage.
            if (state.value.immersive != null) delay(IMMERSIVE_REVEAL_MS)
            state.update {
                it.copy(
                    miniPreviewBitmap = bitmap,
                    miniPreviewFile = file,
                    miniPreviewInteractive = true,
                    miniPreviewRemainingSec = seconds,
                    collageReview = CollageReview(reviewMode, look, seconds),
                    immersive = null
                )
            }
            resetImmersive()
            // On its own: a tap restarts the countdown, not the code.
            scope.launch {
                val info = shareInfo(file) ?: return@launch
                state.update { if (it.miniPreviewFile == file) it.copy(collageReview = it.collageReview?.copy(qr = info.qr, isOffline = info.url == null)) else it }
            }
            countReviewDown(seconds)
        }
    }

    private suspend fun countReviewDown(seconds: Int) {
        var left = seconds
        while (left > 0) {
            state.update { it.copy(miniPreviewRemainingSec = left) }
            delay(1000)
            left--
        }
        dismissReview()
    }

    /**
     * Somebody touched the finished collage: it stays until they are done. Only a booth left alone
     * goes on by itself, or it would never be ready for the next guests.
     */
    fun holdReview() {
        if (state.value.collageReview == null) return
        reviewJob?.cancel()
        state.update { it.copy(collageReview = it.collageReview?.copy(isHeld = true)) }
        reviewJob = scope.launch {
            delay(HELD_REVIEW_MS)
            dismissReview()
        }
    }

    /** The collage just taken in another look: on the screen at once, the file follows. */
    fun restyle(look: CollageLook) {
        val review = state.value.collageReview ?: return
        val file = state.value.miniPreviewFile ?: return
        val service = collages ?: return
        holdReview()
        if (review.look == look) return
        state.update { it.copy(collageReview = it.collageReview?.copy(look = look, isRendering = true)) }
        restyleJob?.cancel()
        restyleJob = scope.launch {
            val saved = restyleMutex.withLock {
                val picture = withContext(dispatchers.io) { runCatching { service.previewInLook(file, look, REVIEW_PX) }.getOrNull() }
                ensureActive() // another one was tapped meanwhile
                if (picture != null) state.update { if (it.miniPreviewFile == file) it.copy(miniPreviewBitmap = picture) else it }
                // What is on the screen has to be what the guest downloads, even if the review ends now.
                withContext(NonCancellable + dispatchers.io) { service.saveInLook(file, look) }
            }
            ensureActive()
            state.update { it.copy(collageReview = it.collageReview?.copy(isRendering = false)) }
            saved.onSuccess(onPhotoChanged).onFailure {
                Log.w(TAG, "collage_restyle_failed", it)
                onBanner(UiText.Res(R.string.editor_error_save), true)
            }
        }
    }

    fun openReviewInGallery() {
        val current = state.value
        if (!current.miniPreviewInteractive) return
        val file = current.miniPreviewFile ?: return
        endReview()
        onOpenInGallery(file)
    }

    /** The photo leaves the screen without flying anywhere: something else shows it next. */
    fun endReview() {
        reviewJob?.cancel()
        resetImmersive()
        state.update {
            it.copy(miniPreviewBitmap = null, miniPreviewFile = null, miniPreviewInteractive = false, miniPreviewRemainingSec = 0, flyingPhotoBitmap = null, immersive = null, collageReview = null)
        }
    }

    fun dismissReview() {
        reviewJob?.cancel()
        val lastBmp = state.value.miniPreviewBitmap
        val fromFullscreen = state.value.immersive != null || state.value.collageReview != null
        resetImmersive()
        state.update {
            it.copy(
                miniPreviewBitmap = null,
                miniPreviewFile = null,
                miniPreviewInteractive = false,
                miniPreviewRemainingSec = 0,
                flyingPhotoBitmap = lastBmp,
                flyingFromFullscreen = fromFullscreen,
                immersive = null,
                collageReview = null
            )
        }
        if (lastBmp != null) {
            scope.launch {
                delay(650)
                state.update { it.copy(flyingPhotoBitmap = null) }
            }
        }
    }

    fun togglePause() {
        camera.setCapturePaused(!isPaused)
    }

    fun retakeLastShot() {
        if (!state.value.canRetakeLastShot) return
        camera.requestRetakeLastShot()
        camera.setCapturePaused(false)
    }

    /** @param keepShots nobody chose to cancel: the photos a collage already has are kept as single ones. */
    fun cancel(keepShots: Boolean = false) {
        if (keepShots) camera.keepShotsWhenCancelled()
        sessionJob?.cancel()
        sessionJob = null
        camera.setCapturePaused(false)
        resetImmersive()
        state.update {
            it.copy(
                immersive = null,
                isCaptureActive = false,
                isRendering = false,
                countdown = null,
                shotProgressText = null,
                boomerangRecording = null,
                boomerangProcessing = false,
                boomerangRecorded = false,
                collageShotIndex = 0,
                collageShotTotal = 0,
                miniPreviewBitmap = null,
                miniPreviewFile = null,
                miniPreviewInteractive = false,
                miniPreviewRemainingSec = 0,
                canRetakeLastShot = false
            )
        }
    }

    private fun resetImmersive() {
        baseJob?.cancel()
        focusJob?.cancel()
        immersiveBases.clear()
        shotsTaken = 0
    }

    /**
     * Shutter: the live frame freezes into the current slot at once (the real photo needs the
     * download and a render), then the view travels on to the next slot or reveals the collage.
     */
    private fun freezeImmersiveShot() {
        val im = state.value.immersive ?: return
        if (im.isRevealed) return
        val shot = im.focusShot
        shotsTaken = shot + 1
        // providers reuse their live-view bitmaps: keep a copy (off the main thread, multi-MB)
        val frame = camera.liveViewBitmap.value?.takeIf { !it.isRecycled }
        if (frame != null) {
            scope.launch {
                val still = withContext(dispatchers.default) {
                    runCatching { frame.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                } ?: return@launch
                state.update { s ->
                    // dropped if the shot was retaken meanwhile
                    s.copy(immersive = s.immersive?.let { if (shotsTaken > shot) it.copy(frozen = it.frozen.toPersistentMap().putting(shot, still)) else it })
                }
            }
        }
        focusJob?.cancel()
        focusJob = scope.launch {
            // Nothing follows the last shot: it gets its full time.
            delay((if (shot + 1 < im.shotTotal) im.timing else ImmersiveTiming()).holdMs)
            state.update { s -> s.copy(immersive = s.immersive?.let { if (it.focusShot == shot) it.copy(focusShot = shot + 1) else it }) }
        }
    }

    private fun onCollageProgress(base: CollagePreviewResult, filled: Int) {
        // a base still showing a retaken shot (filled > shotsTaken) is stale
        if (filled > shotsTaken) return
        immersiveBases[filled] = base
        immersiveBases.keys.removeAll { it < filled - 1 }
        state.update { s ->
            s.copy(immersive = s.immersive?.let { im -> if (filled >= im.filled) im.copy(base = base, filled = filled) else im })
        }
    }

    /** Retake of the last shot: back to its slot with the base from before it. */
    private fun stepBackImmersive(im: ImmersiveCaptureState): ImmersiveCaptureState {
        val back = shotsTaken
        val previous = immersiveBases[back]
        val (base, filled) = if (im.filled > back && previous != null) previous to back else im.base to minOf(im.filled, back)
        return im.copy(focusShot = back, frozen = im.frozen.toPersistentMap().removing(back), base = base, filled = filled)
    }

    /** Tap-to-focus; coordinates are normalized to the camera image (0..1), already un-mirrored. */
    fun triggerFocus(xNorm: Float?, yNorm: Float?) {
        val current = screen()
        if (current.cameraState !is CameraState.Ready || !current.cameraTraits.hasLiveView || state.value.isCaptureActive ||
            state.value.countdown != null || current.showGallery || current.showSettings
        ) return
        val tap = if (xNorm != null && yNorm != null) xNorm.coerceIn(0f, 1f) to yNorm.coerceIn(0f, 1f) else null
        fun indicator(status: AfStatus) = tap?.let { (x, y) -> AfIndicatorState(x, y, status) }

        afJob?.cancel()
        afJob = scope.launch {
            state.update {
                it.copy(afStatus = AfStatus.FOCUSING, afIndicator = indicator(AfStatus.FOCUSING))
            }
            val st = when (camera.triggerFocus(tap?.first, tap?.second)) {
                FocusResult.SUCCESS -> AfStatus.SUCCESS
                FocusResult.FAILED -> AfStatus.FAILED
                FocusResult.FIXED_FOCUS -> AfStatus.FIXED_FOCUS
            }
            state.update { it.copy(afStatus = st, afIndicator = indicator(st)) }
            delay(1000)
            state.update { it.copy(afStatus = null, afIndicator = null) }
        }
    }

    private fun beep(isAccent: Boolean) {
        if (!screen().settings.soundEnabled) return
        sound.playCountdownBeep(isAccent)
    }

    companion object {
        private const val TAG = "CaptureSession"
        /** Head room for one full-quality collage or boomerang plus temp files. */
        internal const val MIN_FREE_STORAGE_BYTES = 200L * 1024 * 1024
        /** Below this the settings show a storage warning. */
        internal const val LOW_STORAGE_BYTES = 1024L * 1024 * 1024

        /**
         * Longest a running capture may go without any event (shot, countdown, result) before it
         * is aborted, so a wedged provider/encoder can never leave the booth "busy" all night.
         * Above the slowest legit gap: Sony shot timeout (30 s) + download/processing.
         */
        internal const val CAPTURE_IDLE_TIMEOUT_MS = 120_000L

        /** Long side of immersive bases: sharp when one small photo fills the view. */
        internal const val IMMERSIVE_BASE_MAX_PX = 2560
        /** Long side of a collage that fills the screen. */
        internal const val REVIEW_PX = 2048

        /** A touched collage goes away after this long without another touch. */
        internal const val HELD_REVIEW_MS = 60_000L

        /** The view pulls back and the finished collage fades in, see ImmersiveCollageStage. */
        internal const val IMMERSIVE_REVEAL_MS = 1_600L
        /** Time to see what is sharp, beyond the flash. */
        internal const val AF_RESULT_MS = 900L
        internal const val CAPTURE_WATCHDOG_TICK_MS = 1_000L

        internal fun realFramePool(frames: List<FrameOption>): List<String> =
            frames.asSequence()
                .map { it.id }
                .filter { it != "none" && it != FrameStore.RANDOM_FRAME_ID }
                .toList()

        /** What "random" picks from: the operator's [mix], or else every frame that fits any event. */
        internal fun randomFramePool(mix: Set<String>, frames: List<FrameOption>): Set<String> =
            mix.ifEmpty { realFramePool(frames.filter { it.inRandom }).toSet() }

        /** The same in versions up to 1.8, see [ChristmasFrames]. */
        internal fun formerRandomFrames(frames: List<FrameOption>): List<String> =
            // Without Christmas frames nothing changes, and an empty mix goes on taking new uploads.
            if (frames.none { it.id in ChristmasFrames.IDS }) emptyList()
            else realFramePool(frames.filter { it.inRandom || it.id in ChristmasFrames.IDS })

        internal fun resolveActiveFrameId(selectedId: String, pool: Collection<String>): String {
            if (selectedId != FrameStore.RANDOM_FRAME_ID) return selectedId
            return pool.randomOrNull() ?: "none"
        }

        /** User-facing text for a failed capture: actionable cause instead of a generic error. */
        internal fun captureErrorMessage(err: Throwable): UiText = when {
            err is PtpTransportException -> UiText.Res(R.string.banner_capture_connection_lost)
            err is LocalizedException -> UiText.Res(R.string.banner_capture_failed_reason, UiText.Res(err.textRes))
            err.message.isNullOrBlank() -> UiText.Res(R.string.banner_capture_failed)
            else -> UiText.Res(R.string.banner_capture_failed_reason, err.message.orEmpty())
        }
    }
}

/** Renders an immersive base for [shots] (empty = the template with holes only). */
internal fun interface CollageBaseRenderer {
    suspend fun render(
        shots: List<ByteArray>,
        mode: CaptureMode,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult?
}

/** A capture made no progress for too long and was aborted. */
internal class CaptureTimeoutException : LocalizedException(R.string.capture_error_timeout, "capture made no progress")

/** Real-time ticker of capture watchdogs (one daemon thread for the process). */
private val captureWatchdogTimer: ScheduledExecutorService by lazy {
    Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "capture-watchdog").apply { isDaemon = true } }
}

/**
 * Emits like [this] but fails with [CaptureTimeoutException] once no element arrived for
 * [timeoutMs] of real time; time while [isPaused] does not count. The upstream is cancelled on
 * timeout. Measured on the wall clock (not coroutine delays), so virtual-time tests that keep a
 * capture open are unaffected.
 */
internal fun <T> Flow<T>.withInactivityTimeout(
    timeoutMs: Long,
    tickMs: Long,
    nanoTime: () -> Long = System::nanoTime,
    isPaused: () -> Boolean
): Flow<T> = channelFlow {
    val lastProgress = AtomicLong(nanoTime())
    val expired = CompletableDeferred<Unit>()
    val ticker = captureWatchdogTimer.scheduleWithFixedDelay({
        val now = nanoTime()
        if (isPaused()) {
            lastProgress.set(now)
        } else if (now - lastProgress.get() >= timeoutMs * 1_000_000) {
            expired.completeExceptionally(CaptureTimeoutException())
        }
    }, tickMs, tickMs, TimeUnit.MILLISECONDS)
    val guard = launch { expired.await() } // fails this flow (and cancels upstream) on timeout
    try {
        collect {
            lastProgress.set(nanoTime())
            send(it)
        }
    } finally {
        ticker.cancel(false)
        guard.cancel()
    }
}
