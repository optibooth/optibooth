package de.optibooth.camera

import android.os.SystemClock
import de.optibooth.core.LocalizedException
import de.optibooth.R
import de.optibooth.core.LogTags
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.optibooth.core.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.camera2.interop.cameraId
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import de.optibooth.settings.LiveViewQuality
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OnboardCameraProvider(
    private val context: Context,
    private val lensFacing: Int
) : CameraProvider {

    companion object {
        const val ID_FRONT = "onboard_front"
        const val ID_BACK = "onboard_back"
        private const val TAG = LogTags.APP
        /** A tap counts for the photo after the longest countdown, not for the next guests. */
        private const val TAP_HOLD_SEC = 15L
        /** Several exposures in the dark take their time. */
        private const val CAPTURE_TIMEOUT_MS = 15_000L
        /** Longest wait for the exposure before a photo in a dim room. */
        private const val LIGHT_TIMEOUT_MS = 900L
        private const val LIGHT_UNCHANGED_MS = 300L
        private const val NO_PHOTO_MS = 3_000L
        /** An open camera shows something long before. */
        private const val FIRST_FRAME_MS = 6_000L
        private const val RETRY_MS = 15_000L
        /** One on screen, one about to be drawn, one being filled, one spare. */
        private const val REUSED_FRAMES = 4
    }

    private val isFront = lensFacing == CameraCharacteristics.LENS_FACING_FRONT
    private val mainHandler = Handler(Looper.getMainLooper())

    override val info = CameraProviderInfo(
        id = if (isFront) ID_FRONT else ID_BACK,
        displayName = context.getString(if (isFront) R.string.camera_front else R.string.camera_back),
        requiresUsb = false,
        requiresCameraPermission = true,
        kind = if (isFront) CameraKind.FRONT else CameraKind.BACK,
        priority = if (isFront) CameraProviderInfo.PRIORITY_FRONT else CameraProviderInfo.PRIORITY_BACK
    )

    private val _cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
    override val cameraState: StateFlow<CameraState> = _cameraState.asStateFlow()

    private val _liveViewBitmap = MutableStateFlow<Bitmap?>(null)
    override val liveViewBitmap: StateFlow<Bitmap?> = _liveViewBitmap.asStateFlow()

    private val _exposureSummary = MutableStateFlow<String?>(null)
    override val exposureSummary: StateFlow<String?> = _exposureSummary.asStateFlow()

    private val _exposureControls = MutableStateFlow<ExposureState?>(null)
    override val exposureControls: StateFlow<ExposureState?> = _exposureControls.asStateFlow()

    /** Exposure compensation index chosen by the operator; re-applied after every (re)bind. */
    @Volatile
    private var desiredEvIndex = 0

    private val running = AtomicBoolean(false)
    private val frameSkipCounter = AtomicInteger(0)

    @Volatile
    private var meter = LiveViewMeter()

    /** null: left to the camera. */
    @Volatile
    private var requestedRate: IntRange? = null

    @Volatile
    private var photoMayTakeLonger = false

    /** Since when the camera may expose longer than [requestedRate] allows; 0: it may not. */
    @Volatile
    private var openedAt = 0L
    private val backToFluent = Runnable { boundCamera?.let(::keepFluent) }

    /** Of the last photo, for the diagnostics. */
    @Volatile
    private var photoTiming: String? = null

    @Volatile
    private var exposure: LiveExposure? = null

    private val exposureListener = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
            exposure = LiveExposure.next(exposure, time)
        }
    }

    @Volatile
    private var sessionRunning = false

    /** Plans that never delivered a picture; until the app ends. Main thread, like the next three. */
    private val failedPlans = mutableSetOf<BindPlan>()
    private var boundPlan: BindPlan? = null
    private val checkFirstFrame = Runnable(::onFirstFrameDue)
    private val retryBind = Runnable { if (running.get()) rebind() }

    @Volatile
    private var isOpen = false

    @Volatile
    private var hasFrame = false

    /** Why there is no picture; stays on screen while [retryBind] keeps trying. */
    @Volatile
    private var trouble: CameraState.Error? = null

    /** Graphics driver without what [GpuLiveFrames] needs: the slower way until the app ends. */
    @Volatile
    private var gpuFailed = false

    @Volatile
    private var gpuFrames: AutoCloseable? = null

    /** The device was too slow for the live view: smaller until the app ends, see [LiveViewSize]. */
    @Volatile
    private var stepsDown = 0
    /** Analysis thread only, like the counters below. */
    private val reused = arrayOfNulls<Bitmap>(REUSED_FRAMES)
    private var nextReused = 0
    private var frameCount = 0
    private var frameWorkMs = 0L
    private var speedLogged = false
    private val lifecycleLock = Any()

    @Volatile
    private var liveViewQuality = LiveViewQuality.MEDIUM

    @Volatile
    private var readyModelLabel: String = info.displayName

    @Volatile
    private var boundCamera: Camera? = null

    @Volatile
    private var imageCapture: ImageCapture? = null

    @Volatile
    private var imageAnalysis: ImageAnalysis? = null

    @Volatile
    private var cameraProvider: ProcessCameraProvider? = null

    private var analysisExecutor: ExecutorService? = null
    private var lifecycleOwner: ProviderLifecycleOwner? = null
    private var displayListenerRegistered = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (!running.get()) return
            val rot = currentDisplayRotation()
            imageAnalysis?.targetRotation = rot
            imageCapture?.targetRotation = rot
        }
    }

    private class ProviderLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun moveToStarted() {
            registry.currentState = Lifecycle.State.CREATED
            registry.currentState = Lifecycle.State.STARTED
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun moveToDestroyed() {
            if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                registry.currentState = Lifecycle.State.DESTROYED
            }
        }
    }

    override fun start() = synchronized(lifecycleLock) {
        if (running.getAndSet(true)) return@synchronized
        if (analysisExecutor == null) {
            analysisExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "camera-analysis-${info.id}").apply { isDaemon = true }
            }
        }
        if (!displayListenerRegistered) {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.registerDisplayListener(displayListener, mainHandler)
            displayListenerRegistered = true
        }
        mainHandler.post { bindCameraX() }
    }

    override fun stop() = synchronized(lifecycleLock) {
        running.set(false)
        if (displayListenerRegistered) {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
        val execToShutdown = analysisExecutor
        analysisExecutor = null
        mainHandler.post {
            mainHandler.removeCallbacks(checkFirstFrame)
            mainHandler.removeCallbacks(retryBind)
            isOpen = false
            trouble = null
            runCatching { cameraProvider?.unbindAll() }
            lifecycleOwner?.moveToDestroyed()
            lifecycleOwner = null
            boundCamera = null
            imageCapture = null
            imageAnalysis = null
            // On its own thread, after a frame that may still be in work.
            val gpu = gpuFrames
            gpuFrames = null
            execToShutdown?.execute { runCatching { gpu?.close() } }
            execToShutdown?.shutdown()
        }
        _liveViewBitmap.value = null
        _exposureSummary.value = null
        _exposureControls.value = null
        _cameraState.value = CameraState.Disconnected
    }

    override fun forceReconnect() = synchronized(lifecycleLock) {
        if (!running.get()) return@synchronized
        mainHandler.post {
            trouble = null
            rebind()
        }
    }

    private fun rebind() {
        runCatching { cameraProvider?.unbindAll() }
        bindCameraX()
    }

    private fun onCameraXState(state: androidx.camera.core.CameraState) {
        isOpen = state.type == androidx.camera.core.CameraState.Type.OPEN
        when (BindRecovery.troubleOf(state.error?.code)) {
            CameraTrouble.IN_USE -> fail(CameraState.Error("camera in use, code ${state.error?.code}", CameraErrorReason.CAMERA_IN_USE))
            CameraTrouble.SESSION_BROKEN -> tryNextPlan("error ${state.error?.code}")
            CameraTrouble.NONE -> if (isOpen) trouble = null
        }
    }

    private fun onFirstFrameDue() {
        if (!running.get() || hasFrame || trouble != null) return
        // Not open yet: the watchdog of the repository looks after a camera that hangs there.
        if (isOpen) tryNextPlan("no picture") else mainHandler.postDelayed(checkFirstFrame, FIRST_FRAME_MS)
    }

    private fun tryNextPlan(reason: String) {
        val plan = boundPlan ?: return
        Log.w(TAG, "CAMERAX_PLAN_FAILED $plan: $reason")
        if (BindRecovery.isLastResort(plan)) {
            fail(CameraState.Error("camera delivers no picture: $reason", CameraErrorReason.START_FAILED))
        } else {
            failedPlans += plan
            // Not from within the callback of the session that ends with this.
            mainHandler.post { if (running.get()) rebind() }
        }
    }

    private fun fail(error: CameraState.Error) {
        if (!running.get()) return
        Log.w(TAG, "CAMERAX_TROUBLE ${error.message}")
        trouble = error
        _cameraState.value = error
        mainHandler.removeCallbacks(retryBind)
        mainHandler.postDelayed(retryBind, RETRY_MS)
    }

    /** Ready is what guests can see, not what was asked for. Analysis thread. */
    private fun onFrameArrived() {
        hasFrame = true
        val state = _cameraState.value
        if (isOpen && trouble == null && (state is CameraState.Connecting || state is CameraState.Error)) {
            // It came back by itself: the scheduled attempt would interrupt a working camera.
            if (_cameraState.compareAndSet(state, readyState())) mainHandler.removeCallbacks(retryBind)
        }
    }

    private fun readyState() = CameraState.Ready(readyModelLabel, CameraTraits(isBuiltIn = true))

    override fun isPhysicallyConnected(): Boolean {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        return runCatching {
            cm.cameraIdList.any { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == lensFacing
            }
        }.getOrDefault(false)
    }

    /** Saves time on USB only. */
    override fun setDownloadQuality(original: Boolean) = Unit

    @Volatile
    private var liveViewPaused = false

    override fun setLiveViewPaused(paused: Boolean) {
        liveViewPaused = paused
    }

    override fun setLiveViewQuality(quality: LiveViewQuality) {
        val changed = liveViewQuality != quality
        liveViewQuality = quality
        if (changed && running.get()) {
            forceReconnect()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindCameraX() {
        if (!running.get()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _cameraState.value = CameraState.Error("camera permission required", CameraErrorReason.CAMERA_PERMISSION)
            return
        }
        mainHandler.removeCallbacks(retryBind)
        if (trouble == null) _cameraState.value = CameraState.Connecting

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!running.get()) return@addListener
            runCatching {
                val provider = future.get()
                cameraProvider = provider

                val selector = CameraSelector.Builder()
                    .requireLensFacing(
                        if (isFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    )
                    .build()

                if (!provider.hasCamera(selector)) {
                    _cameraState.value = CameraState.Error("${info.id} not found", CameraErrorReason.NOT_FOUND)
                    return@addListener
                }

                val displayRotation = currentDisplayRotation()
                val (liveWidth, liveHeight) = LiveViewSize.of(liveViewQuality, stepsDown)
                val previewTarget = Size(liveWidth, liveHeight)
                val analysisResolution = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            previewTarget,
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val executor = analysisExecutor ?: return@addListener
                fun liveUseCase(onGpu: Boolean) = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(analysisResolution)
                    .setTargetRotation(displayRotation)
                    .apply {
                        if (onGpu) setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                        // Turned in native code, without a second bitmap per frame.
                        else setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).setOutputImageRotationEnabled(true)
                        Camera2Interop.Extender(this).setSessionCaptureCallback(exposureListener)
                    }
                    .build()
                    .also { it.setAnalyzer(executor, ::processAnalysisFrame) }

                // Always the best the camera has: unlike with a USB camera, there is no transfer to wait for.
                fun photoUseCase(ultraHdr: Boolean) = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setTargetRotation(displayRotation)
                    .apply { if (ultraHdr) setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR) }
                    .build()

                provider.unbindAll()
                lifecycleOwner?.moveToDestroyed()
                val owner = ProviderLifecycleOwner().also { it.moveToStarted() }
                lifecycleOwner = owner

                val cameraInfo = provider.getCameraInfo(selector)
                val onGpu = !gpuFailed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    ImageAnalysis.getImageAnalysisCapabilities(cameraInfo).isOutputFormatSupported(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                // Best first; what a device offers does not always work together. The last one works everywhere.
                val offered = listOfNotNull(
                    BindPlan(onGpu = true, ultraHdr = true).takeIf { onGpu && offersUltraHdr(cameraInfo) },
                    BindPlan(onGpu = true, ultraHdr = false).takeIf { onGpu },
                    BindPlan(onGpu = false, ultraHdr = false)
                )
                val plans = BindRecovery.plansToTry(offered, failedPlans)
                isOpen = false
                hasFrame = false
                lateinit var analysis: ImageAnalysis
                lateinit var capture: ImageCapture
                val camera = plans.firstNotNullOf { plan ->
                    analysis = liveUseCase(plan.onGpu)
                    capture = photoUseCase(plan.ultraHdr)
                    try {
                        val rates = ratesFor(cameraInfo, SessionConfig(analysis, capture))
                        requestedRate = LiveViewRate.choose(rates)
                        photoMayTakeLonger = LiveViewRate.allowsLongerExposure(rates)
                        provider.bindToLifecycle(owner, selector, analysis, capture).also { boundPlan = plan }
                    } catch (e: IllegalArgumentException) {
                        if (plan == plans.last()) throw e
                        Log.w(TAG, "CAMERAX_PLAN_REFUSED $plan: ${e.message?.take(120)}")
                        provider.unbindAll()
                        null
                    }
                }
                meter = LiveViewMeter()
                exposure = null
                keepFluent(camera)
                boundCamera = camera
                imageAnalysis = analysis
                imageCapture = capture

                readyModelLabel = info.displayName
                val live = analysis.resolutionInfo?.resolution ?: previewTarget
                _exposureSummary.value = "${live.width}×${live.height} Live"
                publishExposure(camera, applyDesired = true)
                camera.cameraInfo.cameraState.observe(owner, ::onCameraXState)
                mainHandler.removeCallbacks(checkFirstFrame)
                mainHandler.postDelayed(checkFirstFrame, FIRST_FRAME_MS)
                Log.i(TAG, "CAMERAX_BOUND id=${info.id} live=$live photo=${capture.resolutionInfo?.resolution} gpu=${analysis.outputImageFormat == ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE} ultraHdr=${capture.outputFormat == ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR}")
            }.onFailure { err ->
                Log.e(TAG, "CAMERAX_BIND_FAIL: ${err.message}", err)
                fail(CameraState.Error(err.message ?: "camera could not be started", CameraErrorReason.START_FAILED))
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** What the camera can do together with these use cases, so that a rate never costs the better plan. */
    private fun ratesFor(info: CameraInfo, session: SessionConfig): List<IntRange> =
        runCatching { info.getSupportedFrameRateRanges(session).map { it.lower..it.upper } }.getOrDefault(emptyList())

    /** Not part of the session: it has to change for a photo, and a new session would interrupt the live view. */
    @OptIn(ExperimentalCamera2Interop::class)
    @Synchronized
    private fun keepFluent(camera: Camera) {
        openedAt = 0L
        val rate = requestedRate ?: return
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(
            CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(rate.first, rate.last))
                .build()
        )
    }

    /**
     * In a dim room the frame rate of the live view cuts the exposure short, and the photo would be darker:
     * the camera gets its full time back until [keepFluent]. False: there is light enough.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    @Synchronized
    private fun openForLight(camera: Camera): Boolean {
        if (openedAt != 0L) return true
        val rate = requestedRate?.takeIf { photoMayTakeLonger } ?: return false
        if (!LiveViewRate.isLimiting(exposure?.timeNs ?: return false, rate)) return false
        exposure = null
        openedAt = SystemClock.elapsedRealtime()
        Camera2CameraControl.from(camera.cameraControl).clearCaptureRequestOptions()
        return true
    }

    /** Usually done by the end of the countdown, see [expectPhotoSoon]. */
    private suspend fun awaitLight() {
        val rate = requestedRate ?: return
        withTimeoutOrNull(LIGHT_TIMEOUT_MS) {
            // The first frames may still come from before the change. After a while a short exposure is what the camera wants.
            while (exposure?.let {
                    it.steadyFrames >= LiveExposure.STEADY &&
                        (!LiveViewRate.fits(it.timeNs, rate) || SystemClock.elapsedRealtime() - openedAt > LIGHT_UNCHANGED_MS)
                } != true
            ) delay(15)
        }
    }

    /** The countdown may be paused or given up right after this: without a photo everything goes back by itself. */
    override fun expectPhotoSoon() {
        val camera = boundCamera ?: return
        if (_cameraState.value !is CameraState.Ready || !openForLight(camera)) return
        mainHandler.removeCallbacks(backToFluent)
        mainHandler.postDelayed(backToFluent, NO_PHOTO_MS)
    }

    /** Only if it costs no resolution: some devices offer a smaller picture in this format. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun offersUltraHdr(info: CameraInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR !in ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats) return false
        val sizes = info.cameraCharacteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
        fun pixels(format: Int) = sizes.getOutputSizes(format)?.maxOfOrNull { it.width.toLong() * it.height } ?: 0L
        return pixels(ImageFormat.JPEG_R) >= pixels(ImageFormat.JPEG)
    }

    /** CameraX offers exposure compensation only; the rest stays automatic on device cameras. */
    private fun publishExposure(camera: Camera, applyDesired: Boolean) {
        val es = camera.cameraInfo.exposureState
        if (!es.isExposureCompensationSupported) {
            _exposureControls.value = null
            return
        }
        val range = es.exposureCompensationRange
        val index = desiredEvIndex.coerceIn(range.lower, range.upper)
        if (applyDesired && index != es.exposureCompensationIndex) {
            camera.cameraControl.setExposureCompensationIndex(index)
        }
        _exposureControls.value = ExposureState(
            listOf(
                ExposureControl(
                    param = ExposureParam.EV,
                    current = index.toLong(),
                    options = ExposureBias.indexOptions(range.lower, range.upper, es.exposureCompensationStep.toFloat(), index),
                    writable = true,
                    labels = EvIndexLabels(es.exposureCompensationStep.toFloat())
                )
            )
        )
    }

    override fun setExposure(param: ExposureParam, value: Long) {
        if (param != ExposureParam.EV) return
        desiredEvIndex = value.toInt()
        ContextCompat.getMainExecutor(context).execute {
            val camera = boundCamera ?: return@execute
            publishExposure(camera, applyDesired = true)
        }
    }

    private fun processAnalysisFrame(imageProxy: ImageProxy) {
        try {
            if (!running.get()) return
            onFrameArrived()
            if (liveViewPaused) return
            val q = liveViewQuality
            if (q == LiveViewQuality.LOW && frameSkipCounter.incrementAndGet() % 2 != 0) {
                return
            }
            val startedAt = SystemClock.elapsedRealtime()
            if (imageProxy.format == ImageFormat.PRIVATE) {
                _liveViewBitmap.value = convertOnGpu(imageProxy) ?: return
                measure(imageProxy)
                judgeSpeed(SystemClock.elapsedRealtime() - startedAt)
                return
            }
            val rawBmp = copyToReused(imageProxy) ?: imageProxy.toBitmap()
            val rot = imageProxy.imageInfo.rotationDegrees
            val finalBmp = if (rot != 0) {
                val matrix = Matrix().apply { postRotate(rot.toFloat()) }
                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                if (rotated !== rawBmp && rawBmp !in reused) rawBmp.recycle()
                rotated
            } else {
                rawBmp
            }
            if (!running.get()) {
                if (finalBmp !in reused) finalBmp.recycle()
                return
            }
            _liveViewBitmap.value = finalBmp
            measure(imageProxy)
            judgeSpeed(SystemClock.elapsedRealtime() - startedAt)
        } catch (t: Throwable) {
            Log.w(TAG, "CAMERAX_FRAME_ERR: ${t.message}")
        } finally {
            imageProxy.close()
        }
    }

    private fun measure(image: ImageProxy) {
        val before = meter.latest
        if (meter.add(image.imageInfo.timestamp, SystemClock.elapsedRealtimeNanos()) && before == null) {
            Log.i(TAG, "CAMERAX_LIVE_RATE ${rateSummary()}")
        }
    }

    private fun rateSummary(): String {
        val r = meter.latest
        return "%.1f fps (asked for %s), %s ms behind".format(java.util.Locale.US, r?.framesPerSecond ?: 0.0, requestedRate ?: "-", r?.delayMs ?: "?")
    }

    /** null: the graphics driver cannot do it, the camera starts again without. */
    private fun convertOnGpu(image: ImageProxy): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || gpuFailed) return null
        return try {
            val gpu = gpuFrames as? GpuLiveFrames ?: GpuLiveFrames().also { gpuFrames = it }
            checkNotNull(image.hardwareBuffer) { "live frame without a buffer" }.use {
                gpu.convert(it, image.cropRect, image.imageInfo.rotationDegrees)
            }
        } catch (e: Exception) {
            withoutGpu(e)
        } catch (e: LinkageError) { // native library missing or not loadable
            withoutGpu(e)
        }
    }

    private fun withoutGpu(cause: Throwable): Bitmap? {
        Log.w(TAG, "CAMERAX_GPU_FAIL: ${cause.message}", cause)
        gpuFailed = true
        forceReconnect()
        return null
    }

    /**
     * Live frames are several MB each: a few bitmaps take turns instead of new ones 30 times a second.
     * As with USB cameras, whoever keeps a frame has to copy it. null: rows with padding, copied by CameraX.
     */
    private fun copyToReused(image: ImageProxy): Bitmap? {
        val plane = image.planes.singleOrNull() ?: return null
        if (plane.pixelStride != 4 || plane.rowStride != image.width * 4) return null
        nextReused = (nextReused + 1) % reused.size
        val target = reused[nextReused]?.takeIf { it.width == image.width && it.height == image.height }
            ?: Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also { reused[nextReused] = it }
        plane.buffer.rewind()
        target.copyPixelsFromBuffer(plane.buffer)
        return target
    }

    private fun judgeSpeed(frameMs: Long) {
        frameWorkMs += frameMs
        if (++frameCount < LiveViewSize.SAMPLE_FRAMES) return
        val tooSlow = LiveViewSize.isTooSlow(frameWorkMs, frameCount)
        if (tooSlow || !speedLogged) Log.i(TAG, "CAMERAX_LIVE_SPEED msPerFrame=${frameWorkMs / frameCount} stepsDown=$stepsDown")
        speedLogged = true
        frameCount = 0
        frameWorkMs = 0L
        // Not from the countdown to the last photo: the camera restarts.
        if (tooSlow && !sessionRunning && _cameraState.value is CameraState.Ready && LiveViewSize.canStepDown(liveViewQuality, stepsDown)) {
            stepsDown++
            speedLogged = false
            forceReconnect()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun hasAutoFocus(camera: Camera): Boolean {
        val afModes = runCatching {
            camera.cameraInfo.cameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        }.getOrNull()
        if (afModes != null) {
            return afModes.any { it != CameraCharacteristics.CONTROL_AF_MODE_OFF }
        }
        val center = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
        val afOnly = FocusMeteringAction.Builder(center, FocusMeteringAction.FLAG_AF).build()
        return camera.cameraInfo.isFocusMeteringSupported(afOnly)
    }

    override fun triggerFocus(xNorm: Float?, yNorm: Float?, onResult: (FocusResult) -> Unit) {
        val camera = boundCamera
        if (camera == null) {
            onResult(FocusResult.FAILED)
            return
        }
        val analysis = imageAnalysis
        val factory = if (analysis != null) SurfaceOrientedMeteringPointFactory(1f, 1f, analysis) else SurfaceOrientedMeteringPointFactory(1f, 1f)
        // The point is on the upright picture, the camera measures on the sensor, which lies on its side in most devices.
        val (x, y) = SensorPoint.of(
            (xNorm ?: 0.5f).coerceIn(0f, 1f), (yNorm ?: 0.5f).coerceIn(0f, 1f),
            camera.cameraInfo.getSensorRotationDegrees(currentDisplayRotation())
        )
        val point = factory.createPoint(x, y)
        if (!hasAutoFocus(camera)) {
            val aeAction = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(TAP_HOLD_SEC, TimeUnit.SECONDS)
                .build()
            if (camera.cameraInfo.isFocusMeteringSupported(aeAction)) {
                val future = camera.cameraControl.startFocusAndMetering(aeAction)
                future.addListener(
                    { onResult(FocusResult.FIXED_FOCUS) },
                    ContextCompat.getMainExecutor(context)
                )
            } else {
                onResult(FocusResult.FIXED_FOCUS)
            }
            return
        }
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(TAP_HOLD_SEC, TimeUnit.SECONDS)
            .build()
        val future = camera.cameraControl.startFocusAndMetering(action)
        future.addListener({
            val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
            onResult(if (ok) FocusResult.SUCCESS else FocusResult.FAILED)
        }, ContextCompat.getMainExecutor(context))
    }

    /** A tap counts for one session: the next guests stand somewhere else. */
    override fun clearFocusPoint() {
        ContextCompat.getMainExecutor(context).execute { boundCamera?.cameraControl?.cancelFocusAndMetering() }
    }

    override fun setSessionRunning(running: Boolean) {
        sessionRunning = running
    }

    override suspend fun captureRawShot(
        useAf: Boolean,
        onAfState: (AfUpdate) -> Unit,
        onShutterFired: () -> Unit
    ): ByteArray {
        val capture = imageCapture ?: throw LocalizedException(R.string.capture_error_not_ready, "device camera not ready")
        // Nothing is forced onto the middle of the picture: in the best mode CameraX itself focuses and
        // measures right before the photo, on the point of a tap or where the camera sees fit (faces).
        _cameraState.value = CameraState.Capturing
        val askedAt = SystemClock.elapsedRealtime()
        val camera = boundCamera
        var slowed = false
        try {
            mainHandler.removeCallbacks(backToFluent)
            slowed = camera != null && openForLight(camera)
            if (slowed) awaitLight()
            return withTimeoutOrNull(CAPTURE_TIMEOUT_MS) {
                suspendCancellableCoroutine<ByteArray> { cont ->
                    var startedAt = SystemClock.elapsedRealtime()
                    val exec = analysisExecutor ?: ContextCompat.getMainExecutor(context)
                    capture.takePicture(
                        exec,
                        object : ImageCapture.OnImageCapturedCallback() {
                            // Focusing comes first: a sound before it would let the guests go too early.
                            override fun onCaptureStarted() {
                                startedAt = SystemClock.elapsedRealtime()
                                onShutterFired()
                            }

                            override fun onCaptureSuccess(image: ImageProxy) {
                                try {
                                    val doneAt = SystemClock.elapsedRealtime()
                                    val bytes = imageProxyToJpegBytes(image)
                                    photoTiming = "${startedAt - askedAt} ms to the shutter, ${doneAt - startedAt} ms to the picture, ${exposureOf(bytes)}"
                                    Log.i(TAG, "CAMERAX_PHOTO_TIME $photoTiming")
                                    if (cont.isActive) cont.resume(bytes)
                                } catch (t: Throwable) {
                                    if (cont.isActive) cont.resumeWithException(t)
                                } finally {
                                    image.close()
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                if (cont.isActive) cont.resumeWithException(exception)
                            }
                        }
                    )
                }
            } ?: throw LocalizedException(R.string.capture_error_timeout, "timed out while taking the photo")
        } finally {
            if (slowed && camera != null && camera === boundCamera) keepFluent(camera)
            if (running.get() && boundCamera != null) {
                _cameraState.value = trouble ?: readyState()
            }
        }
    }

    private fun exposureOf(jpeg: ByteArray): String = runCatching {
        "exposed %.0f ms".format(java.util.Locale.US, ExifInterface(jpeg.inputStream()).getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0) * 1000)
    }.getOrDefault("exposure unknown")

    private fun imageProxyToJpegBytes(image: ImageProxy): ByteArray {
        val buffer = image.planes[0].buffer
        if (image.planes.size == 1) {
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            return bytes
        }
        val bmp = image.toBitmap()
        return try {
            val baos = ByteArrayOutputStream(512 * 1024)
            check(bmp.compress(Bitmap.CompressFormat.JPEG, 95, baos)) { "photo could not be encoded" }
            baos.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    override fun requestDiagnostics(onResult: (String) -> Unit) {
        val camera = boundCamera
        if (camera == null) {
            onResult("${info.displayName} not active")
            return
        }
        val info2 = camera.cameraInfo
        val chars = info2.cameraCharacteristics
        val level = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            else -> "UNKNOWN"
        }
        val sensorRot = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val text = buildString {
            appendLine("Source: ${info.displayName}")
            appendLine("Camera ID: ${info2.cameraId} | Level: $level")
            appendLine("Sensor rotation: ${sensorRot}°")
            appendLine("Live view: ${imageAnalysis?.resolutionInfo?.resolution} | Photo: ${imageCapture?.resolutionInfo?.resolution} | Steps down: $stepsDown")
            appendLine("Live view speed: ${rateSummary()} | GPU: ${imageAnalysis?.outputImageFormat == ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE}")
            appendLine("Last photo: ${photoTiming ?: "-"} | Ultra HDR: ${imageCapture?.outputFormat == ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR}")
            runCatching { append(DeviceCameraReport.of(context, info2.cameraId, chars)) }.onFailure { appendLine("Report failed: $it") }
        }
        onResult(text)
    }

    private fun currentDisplayRotation(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val rot = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation
            if (rot != null) return rot
        }
        @Suppress("DEPRECATION")
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        return wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }
}
