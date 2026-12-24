package de.optibooth.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.LiveViewQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Debug-only camera that replaces the shot, nothing else: images in `files/demo/` (JPEG/PNG,
 * sorted by name) become the live view and the captured frames, one image per shot. Collage,
 * frames, looks, storage and sharing run unchanged on top. Used for store screenshots and demos.
 *
 * Feed it (debug build, run-as):
 *   adb push img.jpg /data/local/tmp/ && adb shell run-as de.optibooth sh -c 'mkdir -p files/demo && cp /data/local/tmp/img.jpg files/demo/'
 * Optional `files/demo/label.txt`: model name shown while ready (default "Demo camera").
 */
class DemoCameraProvider(
    private val context: Context,
    private val dispatchers: DispatcherProvider
) : CameraProvider {

    override val info = CameraProviderInfo(
        id = ID,
        displayName = "Demo pictures",
        requiresUsb = false,
        requiresCameraPermission = false,
        kind = CameraKind.USB_PTP,
        // Behind every real camera: picked only explicitly in the camera settings.
        priority = CameraProviderInfo.PRIORITY_BACK + 10
    )

    private val _cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
    override val cameraState: StateFlow<CameraState> = _cameraState
    private val _liveView = MutableStateFlow<Bitmap?>(null)
    override val liveViewBitmap: StateFlow<Bitmap?> = _liveView
    override val exposureSummary: StateFlow<String?> = MutableStateFlow(null)

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    private var streamJob: Job? = null
    private val dir get() = File(context.filesDir, "demo")

    private var images: List<File> = emptyList()
    @Volatile private var index = 0
    @Volatile private var paused = false
    /** Two copies of the current preview, alternated so every emission is a new frame (watchdog). */
    @Volatile private var frames: Pair<Bitmap, Bitmap>? = null

    override fun isPhysicallyConnected(): Boolean = true

    override fun start() {
        streamJob?.cancel()
        _cameraState.value = CameraState.Connecting
        streamJob = scope.launch {
            images = withContext(dispatchers.io) {
                dir.listFiles { f -> f.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }
                    ?.sortedBy { it.name }.orEmpty()
            }
            if (images.isEmpty()) {
                _cameraState.value = CameraState.Error("No demo pictures in files/demo")
                return@launch
            }
            index %= images.size
            loadPreview()
            val label = withContext(dispatchers.io) {
                File(dir, "label.txt").takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }
            } ?: "Demo camera"
            _cameraState.value = CameraState.Ready(label)
            var flip = false
            while (isActive) {
                if (!paused) frames?.let { (a, b) -> _liveView.value = if (flip) a else b }
                flip = !flip
                delay(FRAME_MS)
            }
        }
    }

    override fun stop() {
        streamJob?.cancel()
        streamJob = null
        _liveView.value = null
        _cameraState.value = CameraState.Disconnected
    }

    override fun forceReconnect() {
        stop()
        start()
    }

    override fun setLiveViewPaused(paused: Boolean) {
        this.paused = paused
    }

    override fun setDownloadQuality(original: Boolean) {}
    override fun setLiveViewQuality(quality: LiveViewQuality) {}

    override fun triggerFocus(xNorm: Float?, yNorm: Float?, onResult: (FocusResult) -> Unit) =
        onResult(FocusResult.FIXED_FOCUS)

    override fun requestDiagnostics(onResult: (String) -> Unit) =
        onResult("Demo camera: ${images.size} pictures in ${dir.path}")

    override suspend fun captureRawShot(
        useAf: Boolean,
        onAfState: (AfUpdate) -> Unit,
        onShutterFired: () -> Unit
    ): ByteArray {
        val file = images.getOrNull(index) ?: throw IllegalStateException("no demo pictures")
        val ready = _cameraState.value
        _cameraState.value = CameraState.Capturing
        try {
            onShutterFired()
            val jpeg = withContext(dispatchers.io) { toJpeg(file) }
            index = (index + 1) % images.size
            loadPreview()
            return jpeg
        } finally {
            _cameraState.value = ready
        }
    }

    private suspend fun loadPreview() = withContext(dispatchers.io) {
        val file = images[index]
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PREVIEW_WIDTH) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@withContext
        frames = bmp to bmp.copy(bmp.config ?: Bitmap.Config.ARGB_8888, false)
    }

    private fun toJpeg(file: File): ByteArray {
        if (file.extension.lowercase() in setOf("jpg", "jpeg")) return file.readBytes()
        val bmp = BitmapFactory.decodeFile(file.path) ?: throw IllegalStateException("Unlesbar: ${file.name}")
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    companion object {
        const val ID = "demo"
        private const val FRAME_MS = 200L
        private const val PREVIEW_WIDTH = 1280
    }
}
