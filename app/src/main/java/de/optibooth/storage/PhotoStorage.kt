package de.optibooth.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.io.AtomicFiles
import de.optibooth.collage.PhotoSourceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns every persisted guest photo and all of its derived copies (clean sources/recipes, share
 * thumbnails, public MediaStore copy). Deleting here removes all of them – nothing derived may
 * outlive the photo. One instance per process (Hilt singleton): it is the single source of the
 * photos directory.
 *
 * Every photo exists once, in the current [PhotoPlace]: the public folder ([publicDir]), where it survives an
 * uninstall, or the app's own storage. [moveTo] changes the place while the booth runs; files handed out before
 * are found again by their name ([current]). Where the app cannot work in a public folder (before Android 11),
 * photos stay in the app and [systemGallery] gets a copy.
 *
 * Android hides a file in the public folder from all other apps until it is announced ([PublicGallery.announce]),
 * and again after each time it is replaced. So every write there ends with [announce] or [announceMissed].
 *
 * Exception to "nothing outlives the photo", by design: in the public folder the shots of a deleted collage stay
 * until they are deleted themselves. The guest gallery on phones no longer lists them ([PhotoSourceStore.isInUse]).
 */
class PhotoStorage(
    private val filesDir: File,
    private val systemGallery: PublicGallery,
    publicDir: File? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(context.filesDir, SystemGalleryExporter(context), publicFolder())

    companion object {
        private const val TAG = LogTags.APP
        const val PHOTOS_DIR = "photos"

        /**
         * Sources/recipes younger than this are never swept as orphans: a capture writes its
         * sources before its recipe, and a delete removes the photo before its recipe.
         */
        const val ORPHAN_GRACE_MS = 60L * 60 * 1000

        /** Space a move leaves free for the photos taken meanwhile. */
        const val MOVE_RESERVE_BYTES = 300L * 1024 * 1024

        /** End of a file taken over from an earlier installation whose original may be gone already: never a leftover to delete. */
        private const val RESTORED_MARK = ".restored"

        /** Where the folder picker opens for [restore]. */
        fun publicFolderUri(): Uri = PickedTree.startFolder()

        /** From Android 11 an app may work with plain files in Documents without a permission; Pictures would refuse the recipes. */
        private fun publicFolder(): File? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), PickedTree.FOLDER)
            } else {
                null
            }
    }

    private val inApp = PhotoPlace.inApp(filesDir)
    private val public = publicDir?.let(PhotoPlace::public)
    private val placeFile = File(filesDir, "photo_place")

    /** Reads one small file on first use. */
    private val placeHolder by lazy { AtomicReference(if (public != null && savedPlace().startsWith(PUBLIC)) public else inApp) }
    private val place: PhotoPlace get() = placeHolder.get()

    /** Photos can live in a public folder on this device. */
    val hasPublicFolder: Boolean get() = public != null

    val photosDir: File get() = place.photos.apply { if (!isDirectory) mkdirs() }

    /** Writing and deleting a photo take turns: a deleted one must not come back with a copy still being written. */
    private val lock = Any()

    val sources: PhotoSourceStore = PhotoSourceStore(
        dirs = { place.let { PhotoSourceStore.Dirs(it.sources, it.recipes) } },
        lock = lock,
        keepsCollageShots = { place === public },
        onWritten = ::announce
    ) { ShareThumbnails.evict(shareThumbsDir, it) }

    /** Always in the app: thumbnails are no photos of the operator. */
    val shareThumbsDir: File = ShareThumbnails.dirFor(inApp.photos)

    private val _savedCount = MutableStateFlow(0)
    val savedCount: StateFlow<Int> = _savedCount.asStateFlow()

    /** Copies for the system gallery, only where there is no public folder to work in. */
    @Volatile
    var systemGalleryExportEnabled: Boolean = true
    private val copiesToGallery: Boolean get() = public == null && systemGalleryExportEnabled

    /** Booth media: photos/collages (JPEG, WebP) and boomerang clips (MP4). */
    fun isPhotoFile(file: File): Boolean = isPhotoName(file.name) && file.isFile && !AtomicFiles.isTempFile(file)

    private fun isPhotoName(name: String): Boolean =
        name.endsWith(".jpg", true) || name.endsWith(".webp", true) || de.optibooth.io.MediaFiles.isVideoName(name)

    /**
     * Startup housekeeping, before the first write: finishes or removes what a process kill
     * interrupted and refreshes the count. Directory listings, no file is read.
     */
    fun prepare() {
        places.flatMap { it.dirs }.forEach { dir ->
            AtomicFiles.cleanTempFiles(dir)
            finishRestored(dir)
        }
        cleanUpAfterMove()
        announceMissed()
        refreshCount()
    }

    private fun announce(file: File) {
        if (place === public) systemGallery.announce(file)
    }

    /** After many files at once, and at the start for those a process kill or an older version left hidden. */
    private fun announceMissed() {
        if (place === public) systemGallery.announceMissed(place.photos)
    }

    private val places: List<PhotoPlace> get() = listOfNotNull(inApp, public)

    /**
     * Sweeps derived data whose photo is gone (GDPR: clean sources must not outlive the photo).
     * Reads every recipe, so keep it off the main thread; safe next to running captures
     * ([ORPHAN_GRACE_MS]).
     */
    fun sweepOrphans() {
        runCatching {
            // Asked by name: Android hides photos of an earlier installation from the listing, but not that they exist.
            val dir = place.photos
            val isLive = { base: String -> MEDIA_EXTENSIONS.any { File(dir, "$base.$it").exists() } }
            val removed = sources.sweepOrphans(isLive, olderThan = clock() - ORPHAN_GRACE_MS)
            if (removed > 0) Log.i(TAG, "STORAGE_ORPHANS_SWEPT count=$removed")
            // A photo deleted with a file manager or the gallery app leaves its thumbnails here.
            shareThumbsDir.listFiles()?.forEach { thumb ->
                val name = ShareThumbnails.photoNameOf(thumb.name) ?: return@forEach
                if (!File(dir, name).exists() && !sources.isInUse(name)) thumb.delete()
            }
        }.onFailure { Log.w(TAG, "STORAGE_ORPHAN_SWEEP_FAIL: ${it.message}") }
    }

    fun refreshCount() {
        // By name only: this runs after every photo, and a public folder takes its time for each file asked about.
        _savedCount.value = place.photos.list()?.count { isPhotoName(it) && !it.startsWith(".") } ?: 0
    }

    fun list(): List<File> =
        place.photos.listFiles { f -> isPhotoFile(f) }.orEmpty()
            .map { it to it.lastModified() } // read once: a photo deleted while sorting would change its key
            .sortedByDescending { it.second }
            .map { it.first }

    /** [file] where it is now: a [moveTo] may have happened since it was handed out. */
    private fun current(file: File): File {
        val known = places.firstOrNull { file.absoluteFile.parentFile in it.dirs } ?: return file
        return if (known === place) file else known.counterpart(file.absoluteFile, place)
    }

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
        val photo = existing?.let(::current)
        if (photo == null || photo.parentFile?.absolutePath != place.photos.absolutePath) return null
        return File(place.photos, "${photo.nameWithoutExtension}.$extension")
    }

    /**
     * Durably writes [bytes] to [target], then retires [replaces] (e.g. the JPEG a WebP re-save
     * supersedes).
     *
     * Invariant (deliberate): recipes/sources are keyed by the base name, and [overwriteTarget]
     * keeps it, so retiring a same-named [replaces] keeps the recipe – it now describes
     * [target] (the caller rewrites it right after). Only the gallery copy and thumbnails of
     * [replaces] go. A [replaces] with a different base name loses its recipe like a delete.
     *
     * @return the photo; not [target] if the photos have moved since that was made
     * @throws IOException if [replaces] has been deleted meanwhile
     */
    fun publish(target: File, bytes: ByteArray, mimeType: String, replaces: File? = null, exportToGallery: Boolean = true): File = synchronized(lock) {
        val photo = current(target)
        val old = replaces?.let(::current)
        if (old != null && !old.exists()) throw IOException("${old.name} was deleted meanwhile")
        AtomicFiles.write(photo, bytes)
        finishPublish(photo, old, exportToGallery) { systemGallery.export(photo.name, bytes, mimeType) }
        photo
    }

    /**
     * Like [publish] for a finished [temp] file from [newTempFile]: fsync + atomic rename, no
     * copy into memory.
     */
    fun publishFile(temp: File, target: File, mimeType: String, replaces: File? = null, exportToGallery: Boolean = true): File = synchronized(lock) {
        require(temp.absoluteFile.parentFile == target.absoluteFile.parentFile) { "temp must live next to $target" }
        val photo = current(target)
        if (photo == target) {
            AtomicFiles.commit(temp, photo)
        } else {
            temp.inputStream().use { input -> AtomicFiles.write(photo) { input.copyTo(it) } }
            temp.delete()
        }
        finishPublish(photo, replaces?.let(::current), exportToGallery) { systemGallery.exportFile(photo.name, photo, mimeType) }
        photo
    }

    private inline fun finishPublish(target: File, replaces: File?, exportToGallery: Boolean, export: () -> Unit) {
        if (replaces != null && replaces.absolutePath != target.absolutePath && replaces.exists()) {
            replaces.delete()
            if (replaces.nameWithoutExtension != target.nameWithoutExtension) sources.deleteRecipeFor(replaces)
            removeDerived(replaces)
        }
        ShareThumbnails.evict(shareThumbsDir, target.name)
        announce(target)
        if (exportToGallery && copiesToGallery) export()
        refreshCount()
    }

    /**
     * Copies the single [shots] of a collage into the public gallery as `<baseName>_shot<n>.jpg`, where the
     * booth has no public folder of its own (there they are in [PhotoPlace.sources] anyway).
     * Deliberate: they stay there when the collage is deleted; only [deleteAll] removes them too.
     */
    fun exportSingleShots(baseName: String, shots: List<ByteArray>) {
        if (!copiesToGallery) return
        shots.forEachIndexed { i, bytes -> systemGallery.export("${baseName}_shot${i + 1}.jpg", bytes, "image/jpeg") }
    }

    /**
     * Deletes [file] and everything derived from it. Derived data is cleaned even if the photo
     * itself is already gone (earlier partial delete, removed via the web share), so a retry
     * always completes the chain.
     *
     * [file] can also be a single shot: photos and collages made of it stay, but can no longer be edited.
     *
     * @return true if the photo no longer exists.
     */
    fun delete(file: File): Boolean = deleteOne(file, withShots = false).also { refreshCount() }

    /**
     * Like [delete] for several files. The lock is free in between, so that a photo being taken does not wait.
     *
     * @param withShots also the shots of collages, which otherwise stay
     * @return how many could not be deleted
     */
    fun delete(files: List<File>, withShots: Boolean): Int = files.count { !deleteOne(it, withShots) }.also { refreshCount() }

    private fun deleteOne(file: File, withShots: Boolean): Boolean = synchronized(lock) {
        val photo = current(file)
        if (photo.exists() && !photo.delete()) return false
        // An interrupted move may have left a copy, which the next one would take for the photo.
        places.filter { it !== place }.forEach { other ->
            place.counterpart(photo, other).delete()
            File(other.recipes, "${photo.nameWithoutExtension}.json").delete()
        }
        sources.deleteRecipeFor(photo, withShots)
        removeDerived(photo)
        Log.i(TAG, "PHOTO_DELETED file=${photo.name}")
        true
    }

    /** Also what is left at the other place, e.g. the shots of deleted collages in the public folder. */
    fun deleteAll(): Unit = synchronized(lock) {
        places.forEach { p -> p.files().forEach { it.delete() } }
        sources.reload()
        systemGallery.deleteAll()
        ShareThumbnails.clear(shareThumbsDir)
        Log.i(TAG, "PHOTOS_ALL_DELETED count=${savedCount.value}")
        refreshCount()
    }

    fun freeBytes(): Long = runCatching { photosDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

    fun usageBytes(): Long =
        filesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } + (public?.files()?.sumOf { it.length() } ?: 0L)

    private fun removeDerived(file: File) {
        systemGallery.delete(file.name)
        ShareThumbnails.evict(shareThumbsDir, file.name)
    }

    // ------------------------------------------------------------------ change of place

    private val moveLock = Any()

    /**
     * Brings all photos to the public folder or back into the app. The booth goes on meanwhile: everything is copied
     * first, then the place changes in one step, and only [cleanUpAfterMove] deletes the old files. A crash at any
     * point leaves one complete set.
     *
     * Takes as long as copying all photos takes; not for the main thread.
     */
    fun moveTo(publicFolder: Boolean): MoveResult = synchronized(moveLock) {
        val target = (if (publicFolder) public else inApp) ?: return MoveResult.UNCHANGED
        val source = place
        if (target === source) return MoveResult.UNCHANGED
        cleanUpAfterMove() // files left from the last move would bring back what was deleted since
        val seen = HashSet<File>()
        val copied = HashSet<File>()
        runCatching {
            val missing = movable(source).filterNot { isSame(it, source.counterpart(it, target)) }.sumOf { it.length() }
            target.dirs.forEach { if (!it.isDirectory && !it.mkdirs()) throw IOException("cannot create $it") }
            if (missing > 0 && missing + MOVE_RESERVE_BYTES > target.photos.usableSpace) return MoveResult.NO_SPACE
            copyMissing(source, target, seen, copied)
            synchronized(lock) {
                copyMissing(source, target, seen, copied) // taken or changed since
                seen.filterNot { it.exists() }.forEach { source.counterpart(it, target).delete() } // deleted since
                AtomicFiles.writeText(placeFile, (if (publicFolder) PUBLIC else APP) + CLEANUP)
                placeHolder.set(target)
                refreshCount()
            }
            announceMissed()
            Log.i(TAG, "STORAGE_MOVED public=$publicFolder files=${copied.size} bytes=$missing")
            MoveResult.MOVED
        }.getOrElse {
            Log.w(TAG, "STORAGE_MOVE_FAIL public=$publicFolder", it)
            // The photos are all still at the old place.
            if (place === source) copied.forEach { f -> source.counterpart(f, target).delete() }
            MoveResult.FAILED
        }
    }

    /** The shots of deleted collages stay in the public folder when the photos move into the app, where nobody could get at them. */
    private fun movable(from: PhotoPlace): List<File> = from.files().filterNot { f ->
        AtomicFiles.isTempFile(f) || f.name.endsWith(RESTORED_MARK) ||
            (from === public && f.parentFile == from.sources && f.lastModified() < clock() - ORPHAN_GRACE_MS && sources.isLeftOver(f.name))
    }

    private fun copyMissing(from: PhotoPlace, to: PhotoPlace, seen: MutableSet<File>, copied: MutableSet<File>) {
        for (file in movable(from)) {
            seen += file
            val copy = from.counterpart(file, to)
            if (isSame(file, copy)) continue
            try {
                file.inputStream().use { input -> AtomicFiles.write(copy) { input.copyTo(it) } }
            } catch (e: IOException) {
                if (file.exists()) throw e else continue // deleted while it was read
            }
            copied += file
            copy.setLastModified(file.lastModified()) // the gallery sorts by it
        }
    }

    private fun isSame(a: File, b: File): Boolean =
        b.canRead() && a.length() == b.length() && a.lastModified() / 1000 == b.lastModified() / 1000

    /** Deletes what the last [moveTo] left at the old place. Not at once: a picture on screen may still be read from there. */
    fun cleanUpAfterMove() = synchronized(moveLock) {
        val saved = savedPlace()
        if (saved.endsWith(CLEANUP)) {
            val old = if (place === inApp) public else inApp
            old?.let { movable(it).forEach(File::delete) }
            AtomicFiles.writeText(placeFile, saved.removeSuffix(CLEANUP))
        }
    }

    private fun savedPlace(): String = runCatching { placeFile.readText() }.getOrDefault(APP)

    /**
     * Copies of older versions in Pictures and Movies: the photos are in the public folder now, so the copies go.
     * A shot of a deleted collage exists only there and moves to the others.
     */
    fun replaceOldCopies() {
        if (place !== public) return
        val removed = systemGallery.removeCopies { copy ->
            if (BoothFileKind.isSingleCopy(copy.name)) {
                keepSingle(copy.open().use { it.readBytes() }, copy.lastModified)
                true
            } else {
                File(place.photos, copy.name).let { it.canRead() && it.length() == copy.size }
            }
        }
        if (removed > 0) Log.i(TAG, "STORAGE_OLD_COPIES_REMOVED count=$removed")
    }

    private fun keepSingle(bytes: ByteArray, lastModified: Long) = synchronized(lock) {
        val file = sources.sourceFile(PhotoSourceStore.sourceIdOf(bytes))
        if (!file.canRead()) {
            sources.saveRawSource(bytes)
            file.setLastModified(lastModified)
            announce(file) // again, with its date
        }
    }

    // ------------------------------------------------------------------ photos of an earlier installation

    /**
     * Takes over photos, shots and recipes from a folder the operator picked: Android no longer lets the app at the
     * files of an earlier installation, not even in its own folder. A copy that belongs to this installation takes
     * the place of each file; the original goes only when the copy is on the disk.
     */
    fun restore(files: List<PickedFile>): RestoreResult {
        var restored = 0
        var failed = 0
        files.mapNotNull { f -> BoothFileKind.of(f.name, f.folder)?.let { it to f } }
            .sortedBy { (kind, _) -> kind }
            .forEach { (kind, file) ->
                runCatching { takeOver(kind, file) }
                    .onSuccess { isNew -> if (isNew && kind == BoothFileKind.PHOTO) restored++ }
                    .onFailure {
                        failed++
                        Log.w(TAG, "RESTORE_FAIL file=${file.name}", it)
                    }
            }
        sources.reload()
        announceMissed()
        refreshCount()
        Log.i(TAG, "STORAGE_RESTORED photos=$restored failed=$failed of=${files.size}")
        return RestoreResult(restored, failed)
    }

    /** @return true if the booth did not have the file before */
    private fun takeOver(kind: BoothFileKind, file: PickedFile): Boolean = synchronized(lock) {
        if (kind == BoothFileKind.SINGLE_COPY) {
            keepSingle(file.open().use { it.readBytes() }, file.lastModified)
            file.delete?.invoke()
            return true
        }
        val dir = when (kind) {
            BoothFileKind.PHOTO -> place.photos
            BoothFileKind.RECIPE -> place.recipes
            else -> place.sources
        }
        val target = File(dir, file.name)
        val inPlace = file.path?.absolutePath.equals(target.absolutePath, ignoreCase = true)
        if (target.canRead()) {
            if (inPlace) return false // ours already
            if (target.length() != file.size) throw IOException("another ${file.name} is here already")
            file.delete?.invoke()
            return false
        }
        if (!inPlace && target.exists()) throw IOException("${file.name} of an earlier installation is in the way")
        val copy = File(dir.apply { mkdirs() }, ".${file.name}$RESTORED_MARK")
        try {
            FileOutputStream(copy).use { out ->
                file.open().use { it.copyTo(out) }
                out.fd.sync()
            }
            if (copy.length() != file.size) throw IOException("${file.name}: ${copy.length()} of ${file.size} bytes")
            // In place the original has to go first, Android does not let the copy replace it. From here on
            // finishRestored() completes the step after a crash.
            if (inPlace && file.delete?.invoke() != true) throw IOException("${file.name} cannot be replaced")
        } catch (t: Throwable) {
            if (!inPlace || target.exists()) copy.delete()
            throw t
        }
        AtomicFiles.moveReplacing(copy, target)
        target.setLastModified(file.lastModified)
        if (!inPlace) file.delete?.invoke()
        true
    }

    /** Completes a [takeOver] that was interrupted: without the original the copy is the only one left. */
    private fun finishRestored(dir: File) {
        dir.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(RESTORED_MARK) }?.forEach { copy ->
            val target = File(dir, copy.name.removePrefix(".").removeSuffix(RESTORED_MARK))
            if (target.exists()) copy.delete() else runCatching { AtomicFiles.moveReplacing(copy, target) }
        }
    }
}

private const val APP = "app"
private const val PUBLIC = "public"

/** The files at the other place are leftovers. Written in one step with the new place. */
private const val CLEANUP = " cleanup"

private val MEDIA_EXTENSIONS = listOf("jpg", "webp", de.optibooth.io.MediaFiles.VIDEO_EXTENSION)
