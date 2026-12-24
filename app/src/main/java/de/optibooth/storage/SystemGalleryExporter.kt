package de.optibooth.storage

import de.optibooth.core.LogTags
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import de.optibooth.core.Log
import java.io.File
import java.io.OutputStream

/** Public copy of booth media outside the app sandbox; [PhotoStorage] keeps it in sync. */
interface PublicGallery {
    fun export(displayName: String, bytes: ByteArray, mimeType: String) =
        export(displayName, mimeType) { it.write(bytes) }

    /** Streams [file] instead of loading it (clips can be several MB). */
    fun exportFile(displayName: String, file: File, mimeType: String) =
        export(displayName, mimeType) { out -> file.inputStream().use { it.copyTo(out) } }

    fun export(displayName: String, mimeType: String, write: (OutputStream) -> Unit)
    fun delete(displayName: String)
    fun deleteAll()
}

/**
 * Mirrors booth photos into the public system gallery (Pictures/Optibooth) and keeps that copy
 * in sync: deleting a photo in the app also removes its public copy, so guest photos don't
 * silently outlive an in-app "delete" (GDPR). Exception by design: the single shots of a collage
 * ([PhotoStorage.exportSingleShots]) go only with "delete all". Only entries owned by this app are touched.
 */
class SystemGalleryExporter(private val context: Context) : PublicGallery {

    companion object {
        private const val TAG = LogTags.APP
        private val RELATIVE_DIR = "${Environment.DIRECTORY_PICTURES}/Optibooth/"
        private val VIDEO_RELATIVE_DIR = "${Environment.DIRECTORY_MOVIES}/Optibooth/"

        /**
         * LIKE ignores the letter case: Android may report the folder as `pictures/Optibooth/`, and with
         * `=` the public copies would then outlive every delete in the app.
         */
        internal const val IN_DIR = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"

        private fun isVideo(name: String) = de.optibooth.io.MediaFiles.isVideoName(name)
    }

    private fun collection(name: String) =
        if (isVideo(name)) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    private fun dir(name: String) = if (isVideo(name)) VIDEO_RELATIVE_DIR else RELATIVE_DIR

    private val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private val resolver: ContentResolver get() = context.contentResolver

    override fun export(displayName: String, mimeType: String, write: (OutputStream) -> Unit) {
        if (!supported) return
        // Overwrites (collage re-edit) replace the old public copy instead of duplicating it.
        delete(displayName)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir(displayName))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection(displayName), values) }
            .onFailure { Log.w(TAG, "MEDIASTORE_INSERT_FAIL: ${it.message}") }
            .getOrNull() ?: return
        try {
            resolver.openOutputStream(uri)?.use(write)
                ?: throw IllegalStateException("openOutputStream returned null")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            Log.w(TAG, "MEDIASTORE_WRITE_FAIL: ${t.message}")
            // Never leave a half-written pending entry behind.
            runCatching { resolver.delete(uri, null, null) }
        }
    }

    override fun delete(displayName: String) {
        if (!supported) return
        runCatching {
            resolver.delete(
                collection(displayName),
                "$IN_DIR AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(dir(displayName), displayName)
            )
        }.onFailure { Log.w(TAG, "MEDIASTORE_DELETE_FAIL: ${it.message}") }
    }

    override fun deleteAll() {
        if (!supported) return
        runCatching {
            resolver.delete(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                IN_DIR,
                arrayOf(RELATIVE_DIR)
            )
            resolver.delete(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                IN_DIR,
                arrayOf(VIDEO_RELATIVE_DIR)
            )
        }.onFailure { Log.w(TAG, "MEDIASTORE_DELETE_ALL_FAIL: ${it.message}") }
    }
}
