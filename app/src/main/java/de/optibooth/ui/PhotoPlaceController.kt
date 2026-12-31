package de.optibooth.ui

import android.net.Uri
import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.storage.MoveResult
import de.optibooth.storage.PhotoLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the photos live: follows them when they move and brings back those of an earlier installation. */
internal class PhotoPlaceController(
    private val library: PhotoLibrary,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    /** Photos are being moved or restored. */
    private val busy: SubState<Boolean>,
    private val onPhotosChanged: () -> Unit,
    private val onBanner: (text: UiText, isError: Boolean) -> Unit
) {
    init {
        scope.launch { library.isBusy.collect { now -> busy.update { now } } }
        scope.launch {
            library.moves.collect { result ->
                when (result) {
                    MoveResult.MOVED -> onPhotosChanged()
                    MoveResult.NO_SPACE -> onBanner(UiText.Res(R.string.banner_photos_move_no_space), true)
                    MoveResult.FAILED -> onBanner(UiText.Res(R.string.banner_photos_move_failed), true)
                    MoveResult.UNCHANGED -> Unit
                }
            }
        }
    }

    fun restoreFrom(folder: Uri) {
        scope.launch {
            val attempt = withContext(dispatchers.io) { runCatching { library.restorePhotos(folder) } }
            val result = attempt.getOrNull()
            if (result != null) onPhotosChanged()
            when {
                attempt.isFailure -> onBanner(UiText.Res(R.string.banner_restore_failed), true)
                result == null -> onBanner(UiText.Res(R.string.banner_restore_wrong_folder), true)
                result.failed > 0 -> onBanner(UiText.Res(R.string.banner_restore_incomplete, result.restored, result.failed), true)
                result.restored == 0 -> onBanner(UiText.Res(R.string.banner_restore_nothing), false)
                else -> onBanner(UiText.Res(R.string.banner_restored, result.restored), false)
            }
        }
    }
}
