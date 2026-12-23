package de.optibooth.storage

import android.net.Uri
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** The booth's photo gallery: listing, import, deletion and storage figures. */
interface PhotoLibrary {
    val savedPhotoCount: StateFlow<Int>

    /** Mirror photos into the public system gallery (Pictures/Optibooth). */
    fun setSystemGalleryExport(enabled: Boolean) {}

    /** Free bytes on the volume that holds the photos. */
    fun freeStorageBytes(): Long = Long.MAX_VALUE

    /** Bytes used by photos, sources, frames and caches in app storage. */
    fun storageUsageBytes(): Long = 0L

    fun listPhotos(): List<File>
    fun deletePhoto(file: File): Boolean
    fun deleteAllPhotos()
    fun importPhotoFromUri(uri: Uri): File?
}
