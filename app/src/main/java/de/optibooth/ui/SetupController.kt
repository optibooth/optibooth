package de.optibooth.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.OverlayRenderer
import de.optibooth.share.PhotoShareInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class SetupStep { CAMERA, EVENT, PHOTO, GUESTS }

/** First steps of the operator, on top of the running booth. */
@Immutable
data class SetupUiState(
    val isOpen: Boolean = false,
    val step: SetupStep = SetupStep.CAMERA,
    /** The first photo, taken during the setup. */
    val photo: File? = null,
    val preview: Bitmap? = null,
    val qr: Bitmap? = null,
    /** Sharing is on, but the booth has no network: there is no link to show. */
    val isOffline: Boolean = false,
    /** A phone has opened the page of [photo]: the way the guests take works. */
    val hasArrived: Boolean = false
)

/**
 * The setup is a first session with the real booth: its photo is a real photo, and its QR code is
 * the one guests get. Every choice is an ordinary setting and applies at once.
 */
internal class SetupController(
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<SetupUiState>,
    /** Starts a session like the shutter; false if none was started. */
    private val takePhoto: (onFinished: (File?) -> Unit) -> Boolean,
    /** Takes the photo just taken off the screen. */
    private val endReview: () -> Unit,
    private val isSharing: () -> Boolean,
    private val shareInfo: suspend (File) -> PhotoShareInfo,
    private val deletePhoto: suspend (File) -> Unit
) {
    private var photoJob: Job? = null
    private var linkJob: Job? = null

    fun open() = state.update { SetupUiState(isOpen = true) }

    fun close() {
        photoJob?.cancel()
        linkJob?.cancel()
        state.update { SetupUiState() }
    }

    fun go(step: SetupStep) = state.update { if (it.isOpen) it.copy(step = step) else it }

    fun shoot() {
        if (!state.value.isOpen || photoJob?.isActive == true) return
        takePhoto { file -> if (file != null) show(file) }
    }

    private fun show(file: File) {
        photoJob?.cancel()
        photoJob = scope.launch {
            val preview = withContext(dispatchers.default) { OverlayRenderer.decodeSampledBitmap(file, PREVIEW_MAX_PX) }
            delay(PHOTO_MOMENT_MS)
            endReview()
            val replaced = state.value.photo
            state.update {
                if (it.isOpen) SetupUiState(isOpen = true, step = SetupStep.GUESTS, photo = file, preview = preview) else it
            }
            loadShareLink()
            if (replaced != null && replaced != file) deletePhoto(replaced)
        }
    }

    /** Also when the address of the booth or its network changes: the QR code has to follow. */
    fun loadShareLink() {
        val photo = state.value.photo ?: return
        linkJob?.cancel()
        linkJob = scope.launch {
            val info = shareInfo(photo)
            state.update { if (it.photo == photo) it.copy(qr = info.qr, isOffline = isSharing() && info.url == null) else it }
        }
    }

    fun onPhotoOpened(fileName: String) = state.update { if (it.photo?.name == fileName) it.copy(hasArrived = true) else it }

    companion object {
        /** The photo fills the screen for a moment, as it does for guests. */
        internal const val PHOTO_MOMENT_MS = 1_300L
        private const val PREVIEW_MAX_PX = 960
    }
}
