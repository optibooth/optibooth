package de.optibooth.ui

import de.optibooth.R
import de.optibooth.camera.CameraController
import de.optibooth.core.DispatcherProvider
import de.optibooth.share.PhotoShareCoordinator
import de.optibooth.storage.PhotoLibrary
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Gallery grid + photo detail: listing, selection with its share QR, deletion. All IO off Main. */
internal class GalleryController(
    private val library: PhotoLibrary,
    private val camera: CameraController,
    private val shareCoordinator: PhotoShareCoordinator,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<GalleryUiState>,
    private val httpShareEnabled: () -> Boolean,
    private val onBanner: (text: UiText, isError: Boolean) -> Unit
) {
    private var selectJob: Job? = null
    private var shareJob: Job? = null

    fun open() {
        selectJob?.cancel()
        state.update { it.copy(isOpen = true, showsOriginals = false, marked = null, markedShare = null, deleteRequest = null, selectedFile = null, selectedQr = null, selectedUrl = null, fromReview = false) }
        refreshFiles()
    }

    /** Finished photos or the unedited shots. */
    fun showOriginals(originals: Boolean) {
        if (state.value.showsOriginals == originals) return
        state.update { it.copy(showsOriginals = originals, marked = null) }
        refreshFiles()
    }

    /** Opens the gallery directly on [file] (review preview tap, saved collage, import). */
    fun openWith(file: File, fromReview: Boolean = false) {
        state.update { it.copy(isOpen = true, showsOriginals = false, marked = null, markedShare = null, fromReview = fromReview) }
        scope.launch {
            val files = refreshFilesNow()
            select(files.firstOrNull { it.name == file.name } ?: file)
        }
    }

    fun close() {
        selectJob?.cancel()
        state.update { it.copy(isOpen = false, marked = null, markedShare = null, deleteRequest = null, selectedFile = null, selectedQr = null, selectedUrl = null, fromReview = false) }
        // Heavy bitmap work during gallery browsing can starve the USB bulk-transfer loop and
        // kick the Sony session into a reconnecting state. Nudge the stack back to Ready.
        camera.wakeUpIfStale()
    }

    fun refreshFiles() {
        scope.launch { refreshFilesNow() }
    }

    /** @return the files on show */
    private suspend fun refreshFilesNow(): List<File> {
        val originals = state.value.showsOriginals
        val (files, versions) = withContext(dispatchers.io) {
            val list = if (originals) library.listOriginals() else library.listPhotos()
            list to list.associate { it.absolutePath to it.lastModified() }
        }
        state.update {
            if (it.showsOriginals != originals) return@update it // switched meanwhile, the other list is on its way
            // The photos may have moved: the one on screen stays, at its new place.
            val selected = it.selectedFile?.let { old -> files.firstOrNull { f -> f.name == old.name } ?: old }
            val marked = it.marked?.mapNotNull { old -> files.firstOrNull { f -> f.name == old.name } }?.toImmutableSet()
            it.copy(files = files.toImmutableList(), versions = versions, selectedFile = selected, marked = marked)
        }
        return files
    }

    fun select(file: File?) {
        // Only the latest selection may win; an older QR build finishing late must not
        // overwrite the photo the guest is currently looking at.
        selectJob?.cancel()
        state.update { it.copy(selectedFile = file, selectedQr = null, selectedUrl = null, isOffline = false, fromReview = it.fromReview && file != null) }
        if (file != null) loadShareLink(file)
    }

    /** The booth's address changed: the QR of the photo on screen has to follow. */
    fun refreshShareLink() {
        state.value.selectedFile?.let(::loadShareLink)
    }

    private fun loadShareLink(file: File) {
        selectJob?.cancel()
        selectJob = scope.launch {
            val enabled = httpShareEnabled()
            val shareInfo = shareCoordinator.buildPhotoShareInfo(fileName = file.name, httpShareEnabled = enabled)
            state.update {
                if (it.selectedFile?.name != file.name) it
                else it.copy(selectedQr = shareInfo.qr, selectedUrl = shareInfo.url, isOffline = enabled && shareInfo.url == null)
            }
        }
    }

    /** Starts or ends marking photos. */
    fun mark(on: Boolean) = state.update { it.copy(marked = if (on) it.marked ?: persistentSetOf() else null) }

    /** Marks [files], or none of them if all were marked already. Starts marking if necessary. */
    fun toggleMarked(files: List<File>) = state.update {
        val marked = it.marked.orEmpty()
        // LinkedHashSet: a collage takes the photos in the order they were tapped.
        it.copy(marked = LinkedHashSet(marked).apply { if (marked.containsAll(files)) removeAll(files.toSet()) else addAll(files) }.toImmutableSet())
    }

    /** One QR code for [files], so that a guest scans only once. */
    fun shareMarked(files: List<File>) {
        if (files.isEmpty()) return
        shareJob?.cancel()
        shareJob = scope.launch {
            val info = shareCoordinator.buildPhotoSetShareInfo(files.map { it.name }, httpShareEnabled())
            state.update { if (it.isOpen) it.copy(markedShare = MarkedShare(files.size, info.qr)) else it }
        }
    }

    fun closeMarkedShare() {
        shareJob?.cancel()
        state.update { it.copy(markedShare = null) }
    }

    /** Asks first, see [GalleryUiState.deleteRequest]. */
    fun askToDelete(files: List<File>) {
        if (files.isEmpty()) return
        val originals = state.value.showsOriginals
        scope.launch {
            val left = if (originals) 0 else withContext(dispatchers.io) { library.shotsLeftBy(files) }
            state.update { if (it.isOpen) it.copy(deleteRequest = DeleteRequest(files.toImmutableList(), originals, left)) else it }
        }
    }

    fun cancelDelete() = state.update { it.copy(deleteRequest = null) }

    /** Deletes exactly [files]. A photo on screen makes way for its neighbour. */
    fun delete(files: List<File>, withShots: Boolean = false) {
        val isPhotoOpen = state.value.selectedFile != null
        val oldIdx = state.value.files.indexOfFirst { it.name == files.firstOrNull()?.name }
        scope.launch {
            val failed = withContext(dispatchers.io) { library.deletePhotos(files, withShots) }
            val updated = refreshFilesNow()
            state.update { it.copy(marked = null) }
            when {
                failed > 0 && files.size == 1 -> onBanner(UiText.Res(R.string.banner_photo_delete_failed), true)
                failed > 0 -> onBanner(UiText.Res(R.string.banner_photos_delete_failed, failed, files.size), true)
                files.size > 1 -> onBanner(UiText.Res(R.string.banner_photos_deleted, files.size), false)
            }
            if (isPhotoOpen && failed == 0) select(if (updated.isEmpty()) null else updated[oldIdx.coerceIn(0, updated.lastIndex)])
        }
    }

    fun deleteAll() {
        selectJob?.cancel()
        state.update { it.copy(files = persistentListOf(), marked = null, versions = emptyMap(), selectedFile = null, selectedQr = null, selectedUrl = null) }
        scope.launch { withContext(dispatchers.io) { library.deleteAllPhotos() } }
    }
}
