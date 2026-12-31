package de.optibooth.storage

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.io.File

/** The booth's photo gallery: listing, import, deletion and storage figures. */
interface PhotoLibrary {
    val savedPhotoCount: StateFlow<Int>

    /**
     * Keep the photos in Documents/Optibooth, where they survive an uninstall, or in the app only. Moves those
     * already taken in the background ([isBusy], [moves]). Before Android 11: copy photos into Pictures/Optibooth.
     */
    fun setPublicFolder(enabled: Boolean) {}

    /** Photos are being moved or restored. */
    val isBusy: StateFlow<Boolean> get() = MutableStateFlow(false)

    /** The photos have moved, or could not. */
    val moves: Flow<MoveResult> get() = emptyFlow()

    /**
     * Takes over the photos of an earlier installation from the folder the operator picked.
     * @return null if it is no folder of the booth
     */
    fun restorePhotos(folder: Uri): RestoreResult? = null

    /** Free bytes on the volume that holds the photos. */
    fun freeStorageBytes(): Long = Long.MAX_VALUE

    /** Bytes used by photos, sources, frames and caches in app storage. */
    fun storageUsageBytes(): Long = 0L

    fun listPhotos(): List<File>

    /** The shots as the camera took them, newest first; [deletePhoto] takes them, too. */
    fun listOriginals(): List<File> = emptyList()
    fun deletePhoto(file: File): Boolean

    /**
     * @param withShots also the shots of collages, which otherwise stay ([shotsLeftBy])
     * @return how many of [files] could not be deleted
     */
    fun deletePhotos(files: List<File>, withShots: Boolean): Int = files.count { !deletePhoto(it) }

    /** How many originals stay behind when [files] are deleted. */
    fun shotsLeftBy(files: List<File>): Int = 0
    fun deleteAllPhotos()
    fun importPhotoFromUri(uri: Uri): File?
}
