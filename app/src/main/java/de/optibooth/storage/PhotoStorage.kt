package de.optibooth.storage

import android.content.Context
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.io.AtomicFiles
import de.optibooth.collage.PhotoSourceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owns every persisted guest photo and all of its derived copies (clean sources/recipes, share
 * thumbnails, public MediaStore copy). Deleting here removes all of them – nothing derived may
 * outlive the photo. One instance per process (Hilt singleton): it is the single source of the
 * photos directory.
 */
class PhotoStorage(
    private val filesDir: File,
    private val systemGallery: PublicGallery,
    private val clock: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(context.filesDir, SystemGalleryExporter(context))

    companion object {
        private const val TAG = LogTags.APP
        const val PHOTOS_DIR = "photos"

        /**
         * Sources/recipes younger than this are never swept as orphans: a capture writes its
         * sources before its recipe, and a delete removes the photo before its recipe.
         */
        const val ORPHAN_GRACE_MS = 60L * 60 * 1000
    }

    val photosDir: File by lazy { File(filesDir, PHOTOS_DIR).apply { if (!exists()) mkdirs() } }

    val sources: PhotoSourceStore by lazy { PhotoSourceStore(filesDir) { ShareThumbnails.evict(shareThumbsDir, it) } }

    private val shareThumbsDir: File get() = ShareThumbnails.dirFor(photosDir)

    private val _savedCount = MutableStateFlow(0)
    val savedCount: StateFlow<Int> = _savedCount.asStateFlow()

    /** Writing and deleting a photo take turns: a deleted one must not come back with a copy still being written. */
    private val lock = Any()

    @Volatile
    var systemGalleryExportEnabled: Boolean = true

    /** Booth media: photos/collages (JPEG, WebP) and boomerang clips (MP4). */
    fun isPhotoFile(file: File): Boolean =
        file.isFile && !AtomicFiles.isTempFile(file) &&
            (file.extension.equals("jpg", true) || file.extension.equals("webp", true) ||
                de.optibooth.io.MediaFiles.isVideo(file))

    /**
     * Startup housekeeping, before the first write: removes leftovers of writes interrupted by a
     * process kill and refreshes the count. Two directory listings, no file is read.
     */
    fun prepare() {
        AtomicFiles.cleanTempFiles(photosDir)
        refreshCount()
    }

    /**
     * Sweeps derived data whose photo is gone (GDPR: clean sources must not outlive the photo).
     * Reads every recipe, so keep it off the main thread; safe next to running captures
     * ([ORPHAN_GRACE_MS]).
     */
    fun sweepOrphans() {
        runCatching {
            val live = photosDir.listFiles { f -> isPhotoFile(f) }?.mapTo(HashSet()) { it.nameWithoutExtension } ?: return@runCatching
            val removed = sources.sweepOrphans(live, olderThan = clock() - ORPHAN_GRACE_MS)
            if (removed > 0) Log.i(TAG, "STORAGE_ORPHANS_SWEPT count=$removed")
        }.onFailure { Log.w(TAG, "STORAGE_ORPHAN_SWEEP_FAIL: ${it.message}") }
    }

    fun refreshCount() {
        _savedCount.value = photosDir.listFiles()?.count { isPhotoFile(it) } ?: 0
    }

    fun list(): List<File> =
        photosDir.listFiles { f -> isPhotoFile(f) }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun newOutputFile(prefix: String, extension: String): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return File(photosDir, "$prefix$timestamp.$extension")
    }

    /**
     * Temp file next to [target] for writers that need a path (MediaMuxer). Lives in the photos
     * directory with [AtomicFiles] naming, so [prepare] removes it after a crash; finish with
     * [publishFile].
     */
    fun newTempFile(target: File): File = AtomicFiles.tempFileFor(target)

    /** Target for re-saving [existing] in [extension]; null if [existing] is not a booth photo. */
    fun overwriteTarget(existing: File?, extension: String): File? {
        if (existing == null || existing.parentFile?.absolutePath != photosDir.absolutePath) return null
        return File(photosDir, "${existing.nameWithoutExtension}.$extension")
    }

    /**
     * Durably writes [bytes] to [target], then retires [replaces] (e.g. the JPEG a WebP re-save
     * supersedes) and mirrors the result into the system gallery.
     *
     * Invariant (deliberate): recipes/sources are keyed by the base name, and [overwriteTarget]
     * keeps it, so retiring a same-named [replaces] keeps the recipe – it now describes
     * [target] (the caller rewrites it right after). Only the gallery copy and thumbnails of
     * [replaces] go. A [replaces] with a different base name loses its recipe like a delete.
     *
     * @throws IOException if [replaces] has been deleted meanwhile
     */
    fun publish(target: File, bytes: ByteArray, mimeType: String, replaces: File? = null, exportToGallery: Boolean = true): Unit = synchronized(lock) {
        if (replaces != null && !replaces.exists()) throw IOException("${replaces.name} was deleted meanwhile")
        AtomicFiles.write(target, bytes)
        finishPublish(target, replaces, exportToGallery) { systemGallery.export(target.name, bytes, mimeType) }
    }

    /**
     * Like [publish] for a finished [temp] file from [newTempFile]: fsync + atomic rename, no
     * copy into memory.
     */
    fun publishFile(temp: File, target: File, mimeType: String, replaces: File? = null, exportToGallery: Boolean = true): Unit = synchronized(lock) {
        require(temp.absoluteFile.parentFile == target.absoluteFile.parentFile) { "temp must live next to $target" }
        AtomicFiles.commit(temp, target)
        finishPublish(target, replaces, exportToGallery) { systemGallery.exportFile(target.name, target, mimeType) }
    }

    private inline fun finishPublish(target: File, replaces: File?, exportToGallery: Boolean, export: () -> Unit) {
        if (replaces != null && replaces.absolutePath != target.absolutePath && replaces.exists()) {
            replaces.delete()
            if (replaces.nameWithoutExtension != target.nameWithoutExtension) sources.deleteRecipeFor(replaces)
            removeDerived(replaces)
        }
        ShareThumbnails.evict(shareThumbsDir, target.name)
        if (exportToGallery && systemGalleryExportEnabled) export()
        refreshCount()
    }

    /**
     * Copies the single [shots] of a collage into the public gallery as `<baseName>_shot<n>.jpg`.
     * Deliberate: they stay there when the collage is deleted; only [deleteAll] removes them too.
     */
    fun exportSingleShots(baseName: String, shots: List<ByteArray>) {
        if (!systemGalleryExportEnabled) return
        shots.forEachIndexed { i, bytes -> systemGallery.export("${baseName}_shot${i + 1}.jpg", bytes, "image/jpeg") }
    }

    /**
     * Deletes [file] and everything derived from it. Derived data is cleaned even if the photo
     * itself is already gone (earlier partial delete, removed via the web share), so a retry
     * always completes the chain.
     *
     * @return true if the photo no longer exists.
     */
    fun delete(file: File): Boolean = synchronized(lock) {
        if (file.exists() && !file.delete()) {
            refreshCount()
            return false
        }
        sources.deleteRecipeFor(file)
        removeDerived(file)
        refreshCount()
        true
    }

    fun deleteAll(): Unit = synchronized(lock) {
        photosDir.listFiles()?.forEach { it.delete() }
        sources.deleteAll()
        systemGallery.deleteAll()
        ShareThumbnails.clear(shareThumbsDir)
        refreshCount()
    }

    fun freeBytes(): Long = runCatching { photosDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

    fun usageBytes(): Long = filesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun removeDerived(file: File) {
        systemGallery.delete(file.name)
        ShareThumbnails.evict(shareThumbsDir, file.name)
    }
}
