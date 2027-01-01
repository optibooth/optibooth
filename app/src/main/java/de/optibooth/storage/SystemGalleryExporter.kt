package de.optibooth.storage

import de.optibooth.core.LogTags
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import de.optibooth.core.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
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

    /** Goes through all copies and removes those [isObsolete] accepts. @return how many */
    fun removeCopies(isObsolete: (PublicCopy) -> Boolean): Int = 0

    /** [file], written by the booth itself into a public folder, is complete: gallery apps may show it. */
    fun announce(file: File) = Unit

    /** Like [announce] for every file in [dir] and its folders that is still hidden. */
    fun announceMissed(dir: File) = Unit
}

class PublicCopy(val name: String, val size: Long, val lastModified: Long, val open: () -> InputStream)

/**
 * Mirrors booth photos into the public system gallery (Pictures/Optibooth) where the booth has no public folder to
 * work in (before Android 11; later only copies of older app versions are left to remove) and keeps that copy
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

    override fun removeCopies(isObsolete: (PublicCopy) -> Boolean): Int {
        if (!supported) return 0
        return listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to RELATIVE_DIR,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to VIDEO_RELATIVE_DIR
        ).sumOf { (collection, dir) ->
            runCatching {
                copiesIn(collection, dir).count { (uri, copy) ->
                    runCatching { isObsolete(copy) && resolver.delete(uri, null, null) > 0 }
                        .onFailure { Log.w(TAG, "MEDIASTORE_COPY_KEPT: ${it.message}") }
                        .getOrDefault(false)
                }
            }.onFailure { Log.w(TAG, "MEDIASTORE_QUERY_FAIL: ${it.message}") }.getOrDefault(0)
        }
    }

    /**
     * Android marks a file made with plain file access as pending, and only a scan ends that. Renaming the finished
     * temp file does not. The file still belongs to this app afterwards.
     */
    override fun announce(file: File) = scan(listOf(file.absolutePath))

    override fun announceMissed(dir: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val query = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, IN_DIR)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(pathPattern(dir)))
            }
            val hidden = mutableListOf<String>()
            val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            resolver.query(files, arrayOf(MediaStore.MediaColumns.DATA), query, null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { hidden += it }
            }
            // Names with a dot are files still being written.
            val complete = hidden.filterNot { File(it).name.startsWith(".") }
            if (complete.isEmpty()) return
            scan(complete)
            Log.i(TAG, "MEDIASTORE_ANNOUNCED count=${complete.size}")
        }.onFailure { Log.w(TAG, "MEDIASTORE_ANNOUNCE_FAIL: ${it.message}") }
    }

    private fun pathPattern(dir: File) = "${dir.relativeTo(Environment.getExternalStorageDirectory()).path}/%"

    /** Returns at once, Android reads the files in the background. */
    private fun scan(paths: List<String>) {
        runCatching { MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null) }
            .onFailure { Log.w(TAG, "MEDIASTORE_SCAN_FAIL: ${it.message}") }
    }

    private fun copiesIn(collection: Uri, dir: String): List<Pair<Uri, PublicCopy>> {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
        val copies = mutableListOf<Pair<Uri, PublicCopy>>()
        // Without a permission Android lists only the entries of this installation.
        resolver.query(collection, columns, IN_DIR, arrayOf(dir), null)?.use { c ->
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                val name = c.getString(1) ?: continue
                copies += uri to PublicCopy(name, c.getLong(2), c.getLong(3) * 1000) {
                    resolver.openInputStream(uri) ?: throw IOException("cannot open $name")
                }
            }
        }
        return copies
    }
}
