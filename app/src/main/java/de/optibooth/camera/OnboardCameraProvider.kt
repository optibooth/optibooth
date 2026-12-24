package de.optibooth.camera

import de.optibooth.core.LocalizedException
import de.optibooth.R
import de.optibooth.core.LogTags
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.optibooth.core.Log
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.camera2.interop.cameraId
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import de.optibooth.settings.LiveViewQuality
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
    private val lifecycleLock = Any()

    @Volatile
    private var desiredOriginalQuality = true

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
            runCatching { cameraProvider?.unbindAll() }
            lifecycleOwner?.moveToDestroyed()
            lifecycleOwner = null
            boundCamera = null
            imageCapture = null
            imageAnalysis = null
            execToShutdown?.shutdownNow()
        }
        _liveViewBitmap.value = null
        _exposureSummary.value = null
        _exposureControls.value = null
        _cameraState.value = CameraState.Disconnected
    }

    override fun forceReconnect() = synchronized(lifecycleLock) {
        if (!running.get()) return@synchronized
        mainHandler.post {
            runCatching { cameraProvider?.unbindAll() }
            bindCameraX()
        }
    }

    override fun isPhysicallyConnected(): Boolean {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        return runCatching {
            cm.cameraIdList.any { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == lensFacing
            }
        }.getOrDefault(false)
    }

    override fun setDownloadQuality(original: Boolean) = synchronized(lifecycleLock) {
        val changed = desiredOriginalQuality != original
        desiredOriginalQuality = original
        if (changed && running.get()) {
            forceReconnect()
        }
    }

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

    private fun bindCameraX() {
        if (!running.get()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _cameraState.value = CameraState.Error("camera permission required", CameraErrorReason.CAMERA_PERMISSION)
            return
        }
        _cameraState.value = CameraState.Connecting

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
                val previewTarget = when (liveViewQuality) {
                    LiveViewQuality.LOW -> Size(640, 480)
                    LiveViewQuality.MEDIUM -> Size(960, 720)
                    LiveViewQuality.FULL -> Size(1280, 960)
                }
                val analysisResolution = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            previewTarget,
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(analysisResolution)
                    .setTargetRotation(displayRotation)
                    .build()

                val executor = analysisExecutor ?: return@addListener
                analysis.setAnalyzer(executor) { imageProxy ->
                    processAnalysisFrame(imageProxy)
                }

                val captureBuilder = ImageCapture.Builder()
                    .setCaptureMode(
                        if (desiredOriginalQuality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                        else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    )
                    .setTargetRotation(displayRotation)

                if (!desiredOriginalQuality) {
                    captureBuilder.setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1920, 1440),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                    )
                }

                val capture = captureBuilder.build()

                provider.unbindAll()
                lifecycleOwner?.moveToDestroyed()
                val owner = ProviderLifecycleOwner().also { it.moveToStarted() }
                lifecycleOwner = owner

                val camera = provider.bindToLifecycle(owner, selector, analysis, capture)
                boundCamera = camera
                imageAnalysis = analysis
                imageCapture = capture

                val label = info.displayName
                readyModelLabel = label
                _exposureSummary.value = "${previewTarget.width}×${previewTarget.height} Live"
                publishExposure(camera, applyDesired = true)
                _cameraState.value = CameraState.Ready(label)
                Log.i(TAG, "CAMERAX_READY id=${info.id}")
            }.onFailure { err ->
                Log.e(TAG, "CAMERAX_BIND_FAIL: ${err.message}", err)
                _cameraState.value = CameraState.Error(err.message ?: context.getString(R.string.camera_error_start_failed))
            }
        }, ContextCompat.getMainExecutor(context))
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
            if (!running.get() || liveViewPaused) return
            val q = liveViewQuality
            if (q == LiveViewQuality.LOW && frameSkipCounter.incrementAndGet() % 2 != 0) {
                return
            }
            val rawBmp = imageProxy.toBitmap()
            val rot = imageProxy.imageInfo.rotationDegrees
            val finalBmp = if (rot != 0) {
                val matrix = Matrix().apply { postRotate(rot.toFloat()) }
                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                if (rotated !== rawBmp) rawBmp.recycle()
                rotated
            } else {
                rawBmp
            }
            if (!running.get()) {
                finalBmp.recycle()
                return
            }
            _liveViewBitmap.value = finalBmp
        } catch (t: Throwable) {
            Log.w(TAG, "CAMERAX_FRAME_ERR: ${t.message}")
        } finally {
            imageProxy.close()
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
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val point = factory.createPoint((xNorm ?: 0.5f).coerceIn(0f, 1f), (yNorm ?: 0.5f).coerceIn(0f, 1f))
        if (!hasAutoFocus(camera)) {
            val aeAction = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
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
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        val future = camera.cameraControl.startFocusAndMetering(action)
        future.addListener({
            val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
            onResult(if (ok) FocusResult.SUCCESS else FocusResult.FAILED)
        }, ContextCompat.getMainExecutor(context))
    }

    override suspend fun captureRawShot(
        useAf: Boolean,
        onAfState: (AfUpdate) -> Unit,
        onShutterFired: () -> Unit
    ): ByteArray {
        val capture = imageCapture ?: throw LocalizedException(R.string.capture_error_not_ready, "device camera not ready")
        val camera = boundCamera
        if (useAf && camera != null && hasAutoFocus(camera)) {
            val area = listOf(FocusArea.at(0.5f, 0.5f))
            onAfState(AfUpdate(null, area))
            val afResult = withTimeoutOrNull(1500L) {
                suspendCancellableCoroutine<FocusResult> { cont ->
                    triggerFocus(0.5f, 0.5f) { res ->
                        if (cont.isActive) cont.resume(res)
                    }
                }
            }
            // no answer in time is no focus either
            onAfState(AfUpdate(afResult != null && afResult != FocusResult.FAILED, area))
        }

        _cameraState.value = CameraState.Capturing
        try {
            return withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine<ByteArray> { cont ->
                    val exec = analysisExecutor ?: ContextCompat.getMainExecutor(context)
                    onShutterFired()
                    capture.takePicture(
                        exec,
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                try {
                                    val bytes = imageProxyToJpegBytes(image)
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
            if (running.get() && boundCamera != null) {
                _cameraState.value = CameraState.Ready(readyModelLabel)
            }
        }
    }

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
