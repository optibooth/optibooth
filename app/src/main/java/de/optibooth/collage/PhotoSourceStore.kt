package de.optibooth.collage

import de.optibooth.core.LogTags
import de.optibooth.core.Log
import de.optibooth.io.AtomicFiles
import de.optibooth.render.CollageConfig
import de.optibooth.render.FrameAssignment
import de.optibooth.render.ImageMath
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isComposite
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import de.optibooth.settings.CollageLook
import de.optibooth.settings.EventDate

/**
 * Non-destructive Source-First persistence:
 * - `sources/`: SHA-256 deduplicated raw unedited images (no frame, look, bokeh, or cutout baked in)
 * - `recipes/`: JSON recipe per gallery output referencing `sourceId`s + edit parameters
 *
 * All writes are atomic (temp file + rename). Recipe ↔ source references are kept in an
 * in-memory index (built once from disk) and every mutation runs under one lock, so deletes are
 * O(slots) instead of re-parsing every recipe per source.
 */
class PhotoSourceStore(
    /** Asked every time: the photos can move to another place while the booth runs. */
    private val dirs: () -> Dirs,
    /** Shared with the owner of the photos, so that nothing is written while they change their place. */
    private val lock: Any = Any(),
    /** The shots of a deleted collage stay on the disk for the operator. */
    private val keepsCollageShots: () -> Boolean = { false },
    /** A shot or recipe is complete on the disk. */
    private val onWritten: (File) -> Unit = {},
    /** A source is no longer in use: derived copies of it (thumbnails) must go. */
    private val onSourceReleased: (sourceId: String) -> Unit = {}
) {
    class Dirs(val sources: File, val recipes: File)

    constructor(baseDir: File, onSourceReleased: (sourceId: String) -> Unit = {}) :
        this(dirs = { Dirs(File(baseDir, "sources"), File(baseDir, "recipes")) }, onSourceReleased = onSourceReleased)

    companion object {
        private val SOURCE_ID = Regex("src_[0-9a-f]+\\.jpg")

        /** Recipes lie in a public folder: a name in one must never lead to another file. */
        fun isSourceId(name: String): Boolean = SOURCE_ID.matches(name)

        /** Named by content, so the same shot is stored only once. */
        fun sourceIdOf(bytes: ByteArray): String =
            "src_" + MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(24) + ".jpg"
    }

    /**
     * Only kept for the operator, no photo needs it. Never true while a recipe is unreadable (written by a newer
     * version): which sources it needs is unknown.
     */
    fun isLeftOver(sourceId: String): Boolean = synchronized(lock) {
        index()[sourceId].isNullOrEmpty() && recipeFiles().none { it.name !in recipeRefs }
    }

    /** Every single shot as the camera took it, also those inside collages. Read only outside this class. */
    val sourcesDir: File get() = dirs().sources

    private val recipesDir: File get() = dirs().recipes

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** sourceId → recipe file names referencing it (lazy; guarded by [lock]). */
    private var sourceRefs: MutableMap<String, MutableSet<String>>? = null

    /** recipe file name → its sourceIds (reverse of [sourceRefs]). */
    private val recipeRefs = HashMap<String, Refs>()

    private class Refs(val sourceIds: Set<String>, val isCollage: Boolean)

    private fun refsOf(recipe: PhotoRecipe) = Refs(recipe.slots.map { it.sourceId }.toSet(), recipe.mode.isComposite)

    /** The files changed behind the back of this class. */
    fun reload() = synchronized(lock) { sourceRefs = null }

    /** Part of a photo or collage that still exists; the guest gallery on phones leaves out the others. */
    fun isInUse(sourceId: String): Boolean = synchronized(lock) { !index()[sourceId].isNullOrEmpty() }

    fun saveRawSource(bytes: ByteArray): String {
        val sourceId = sourceIdOf(bytes)
        synchronized(lock) {
            val target = sourceFile(sourceId)
            // dedupe only on a complete file; a truncated one (crash mid-write) is repaired
            if (!target.isFile || target.length() != bytes.size.toLong()) {
                AtomicFiles.write(target, bytes)
                onWritten(target)
            } else {
                // reused by a new photo: restart its orphan grace period (see sweepOrphans)
                target.setLastModified(System.currentTimeMillis())
            }
        }
        return sourceId
    }

    fun sourceFile(sourceId: String): File = File(sourcesDir, sourceId)

    /** All shots, newest first, also those of deleted collages. */
    fun listAllSources(): List<File> =
        sourcesDir.listFiles { f -> isSourceId(f.name) && f.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun saveCaptureRecipe(
        outputFile: File,
        rawShots: List<ByteArray>,
        mirror: Boolean,
        mode: CaptureMode,
        frameId: String,
        frameText: String,
        config: CollageConfig,
        quality: PhotoQuality = PhotoQuality.MEDIUM,
        outputFormat: OutputFormat = config.outputFormat
    ) {
        if (rawShots.isEmpty()) return
        runCatching {
            val slots = rawShots.mapIndexed { idx, bytes ->
                val srcId = saveRawSource(bytes)
                PhotoRecipeSlot(sourceId = srcId, mirrored = mirror, index = idx)
            }
            // same seed the renderer derived for this capture; the drawn frames are frozen here,
            // so later edits never re-roll the random pick
            val seed = config.frameSeed ?: FrameAssignment.seedFor(rawShots.first())
            val slotFrames = if (mode.isComposite) {
                FrameAssignment.resolve(rawShots.size, frameId, config.framePool, seed, config.shotFrames)
            } else {
                List(rawShots.size) { frameId } // single photos carry the frame directly (no pool)
            }.map(FrameAssignment::fixed)
            val recipe = PhotoRecipe(
                mode = mode,
                frameId = frameId,
                frameText = frameText,
                showFooter = config.showFooter,
                framesOnCollages = config.framesOnCollages,
                photoLook = config.photoLook,
                smartCropEnabled = config.smartCropEnabled,
                framePool = config.framePool.toList(),
                quality = quality,
                outputFormat = outputFormat,
                slots = slots,
                slotCount = rawShots.size,
                frameSeed = seed,
                slotFrames = slotFrames,
                collageStyle = config.look.style,
                occasion = config.look.occasion,
                captureDate = (config.date ?: EventDate.today()).toString(),
                collageColor = config.look.color,
                mosaicGrid = config.look.mosaicColumns
            )
            writeRecipe(outputFile, recipe)
        }.onFailure {
            Log.w(LogTags.APP, "PHOTO_RECIPE_SAVE_WARN: ${it.message}")
        }
    }

    fun saveEditorRecipe(
        outputFile: File,
        config: CollageEditorConfig,
        slots: List<CollageSlotState>
    ) {
        runCatching {
            // keep each photo's slot position; empty slots are simply absent (no shifting)
            val recipeSlots = slots.mapIndexedNotNull { position, slot ->
                val f = slot.file ?: return@mapIndexedNotNull null
                val sourceId = ensureSourceIdForFile(f)
                PhotoRecipeSlot(sourceId = sourceId, mirrored = slot.mirrored, index = position)
            }
            val recipe = PhotoRecipe(
                mode = config.mode,
                frameId = config.frameId,
                frameText = config.frameText,
                showFooter = config.showFooter,
                framesOnCollages = config.framesOnCollages,
                photoLook = config.photoLook,
                smartCropEnabled = config.smartCropEnabled,
                quality = config.quality,
                outputFormat = config.outputFormat,
                slots = recipeSlots,
                slotCount = slots.size,
                slotFrames = slots.map { FrameAssignment.fixed(it.frameId) },
                collageStyle = config.look.style,
                occasion = config.look.occasion,
                captureDate = (config.date ?: EventDate.today()).toString(),
                collageColor = config.look.color,
                mosaicGrid = config.look.mosaicColumns
            )
            writeRecipe(outputFile, recipe)
        }.onFailure {
            Log.w(LogTags.APP, "EDITOR_RECIPE_SAVE_WARN: ${it.message}")
        }
    }

    /** How [outputFile] was made; also if its shots are gone. */
    fun loadConfig(outputFile: File): CollageEditorConfig? = loadRecipe(outputFile)?.let { configOf(it, outputFile) }

    private fun configOf(recipe: PhotoRecipe, outputFile: File): CollageEditorConfig =
        CollageEditorConfig(
            mode = recipe.mode,
            frameId = FrameAssignment.fixed(recipe.frameId),
            frameText = recipe.frameText,
            showFooter = recipe.showFooter,
            framesOnCollages = recipe.framesOnCollages,
            look = CollageLook(recipe.collageStyle, recipe.occasion, recipe.collageColor, recipe.mosaicGrid),
            photoLook = recipe.photoLook,
            smartCropEnabled = recipe.smartCropEnabled,
            quality = recipe.quality,
            outputFormat = recipe.outputFormat,
            // Recipes of older versions do not know their day; the file does.
            date = recipe.captureDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: outputFile.lastModified().takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        )

    fun loadSession(outputFile: File): CollageEditorSnapshot? {
        val recipe = loadRecipe(outputFile) ?: return null
        val positioned = recipe.slots.any { it.index != null }
        val resolvedSlots = if (positioned) {
            val maxIndex = recipe.slots.maxOf { it.index ?: -1 }
            val size = maxOf(recipe.slotCount ?: 0, maxIndex + 1, 0)
            val byIndex = recipe.slots.filter { it.index != null }.associateBy { it.index!! }
            List(size) { idx ->
                val slot = byIndex[idx]
                val f = slot?.let { sourceFile(it.sourceId).takeIf { file -> file.exists() } }
                CollageSlotState(index = idx, file = f, mirrored = f != null && slot.mirrored)
            }
        } else {
            // legacy recipes: list position = slot position
            recipe.slots.mapIndexed { idx, slot ->
                val f = sourceFile(slot.sourceId).takeIf { it.exists() }
                CollageSlotState(index = idx, file = f, mirrored = slot.mirrored)
            }
        }
        if (resolvedSlots.all { it.file == null }) return null
        val frames = slotFramesOf(recipe, resolvedSlots.size)
        val framedSlots = resolvedSlots.mapIndexed { idx, slot -> slot.copy(frameId = frames[idx]) }
        val config = configOf(recipe, outputFile)
        return CollageEditorSnapshot(
            config = config,
            slots = framedSlots.toImmutableList()
        )
    }

    /**
     * Fixed frame per slot. Legacy recipes (no [PhotoRecipe.slotFrames]) replay the seeded pool
     * assignment the renderer used back then, so the re-edit shows the frames of the saved photo.
     */
    private fun slotFramesOf(recipe: PhotoRecipe, size: Int): List<String> {
        val stored = recipe.slotFrames
        val frames = if (stored != null) {
            List(size) { stored.getOrNull(it) ?: recipe.frameId }
        } else if (!recipe.mode.isComposite) {
            List(size) { recipe.frameId }
        } else {
            val seed = recipe.frameSeed
                ?: recipe.slots.firstOrNull()?.let { ImageMath.fingerprint(sourceFile(it.sourceId)) }
                ?: 0L
            FrameAssignment.assign(size, recipe.frameId, recipe.framePool, seed)
        }
        return frames.map(FrameAssignment::fixed)
    }

    /**
     * Resolves a gallery output file (or raw source file) to its clean unedited source file
     * and preserves its mirror flag if a recipe exists.
     */
    fun resolveCleanSource(file: File): ResolvedSource {
        if (isSourceId(file.name)) {
            return ResolvedSource(file = sourceFile(file.name), mirrored = false)
        }
        val recipe = loadRecipe(file) ?: return ResolvedSource(file = file, mirrored = false)
        val firstSlot = recipe.slots.sortedBy { it.index ?: 0 }.firstOrNull { slot ->
            sourceFile(slot.sourceId).exists()
        } ?: return ResolvedSource(file = file, mirrored = false)
        return ResolvedSource(
            file = sourceFile(firstSlot.sourceId),
            mirrored = firstSlot.mirrored
        )
    }

    fun resolveCleanSourceFile(galleryFile: File): File = resolveCleanSource(galleryFile).file

    /** @param withShots also the shots that would stay after a collage */
    fun deleteRecipeFor(outputFile: File, withShots: Boolean = false) {
        synchronized(lock) {
            val recipeFile = recipeFileFor(outputFile)
            if (!recipeFile.exists()) return
            val refs = index()
            val gone = recipeRefs.remove(recipeFile.name)
            recipeFile.delete()
            if (gone != null) release(gone.sourceIds, recipeFile.name, refs, wasCollage = gone.isCollage && !withShots)
        }
    }

    /** How many shots stay behind if all of [outputFiles] are deleted: those of collages that nothing else uses. */
    fun shotsLeftBy(outputFiles: List<File>): Int = synchronized(lock) {
        if (!keepsCollageShots()) return 0
        val refs = index()
        val names = outputFiles.mapTo(HashSet()) { recipeFileFor(it).name }
        names.mapNotNull { recipeRefs[it] }.filter { it.isCollage }.flatMapTo(HashSet()) { it.sourceIds }
            .count { id -> sourceFile(id).exists() && names.containsAll(refs[id].orEmpty()) }
    }

    /** [recipeName] no longer needs [ids]: a source without any other recipe goes. Caller holds [lock]. */
    private fun release(ids: Set<String>, recipeName: String, refs: MutableMap<String, MutableSet<String>>, wasCollage: Boolean) {
        for (id in ids) {
            val users = refs[id]
            users?.remove(recipeName)
            if (users.isNullOrEmpty()) {
                refs.remove(id)
                if (!(wasCollage && keepsCollageShots())) sourceFile(id).delete()
                onSourceReleased(id)
            }
        }
    }

    /**
     * Removes recipes whose photo is gone ([isLive] by base name) with their sources, and sources no recipe
     * references, both only if last modified before [olderThan] (a capture in flight writes its
     * sources before its recipe).
     *
     * @return number of deleted files
     */
    fun sweepOrphans(isLive: (baseName: String) -> Boolean, olderThan: Long): Int = synchronized(lock) {
        var removed = 0
        sourceRefs = null // as it is on disk now
        recipeFiles().forEach { recipe ->
            if (!isLive(recipe.nameWithoutExtension) && recipe.lastModified() < olderThan) {
                deleteRecipeFor(recipe)
                if (!recipe.exists()) removed++
            }
        }
        // Unreferenced ones may be the shots of a deleted collage.
        if (keepsCollageShots()) return removed
        val refs = index()
        // The sources of an unreadable recipe are unknown; its photo still needs them.
        if (recipeFiles().any { it.name !in recipeRefs }) return removed
        sourcesDir.listFiles { f -> f.isFile && !AtomicFiles.isTempFile(f) }?.forEach { source ->
            if (refs[source.name].isNullOrEmpty() && source.lastModified() < olderThan && source.delete()) {
                onSourceReleased(source.name)
                removed++
            }
        }
        removed
    }

    private fun recipeFiles(): List<File> = recipesDir.listFiles { f -> f.extension == "json" && f.isFile }.orEmpty().asList()

    private fun ensureSourceIdForFile(file: File): String {
        // By name: the photos may have moved since the editor opened.
        if (isSourceId(file.name) && sourceFile(file.name).exists()) {
            return file.name
        }
        val existingRecipe = loadRecipe(file)
        val firstExistingId = existingRecipe?.slots?.firstOrNull()?.sourceId
        if (firstExistingId != null && sourceFile(firstExistingId).exists()) {
            return firstExistingId
        }
        return saveRawSource(file.readBytes())
    }

    private fun writeRecipe(outputFile: File, recipe: PhotoRecipe) {
        synchronized(lock) {
            val recipeFile = recipeFileFor(outputFile)
            val refs = index() // before the write: it still knows the photos of the old recipe
            AtomicFiles.writeText(recipeFile, json.encodeToString(recipe))
            onWritten(recipeFile)
            val before = recipeRefs[recipeFile.name]
            val now = refsOf(recipe)
            recipeRefs[recipeFile.name] = now
            now.sourceIds.forEach { refs.getOrPut(it) { HashSet() }.add(recipeFile.name) }
            if (before != null) release(before.sourceIds - now.sourceIds, recipeFile.name, refs, wasCollage = before.isCollage)
        }
    }

    /** Builds the reference index from disk once (caller holds [lock]). */
    private fun index(): MutableMap<String, MutableSet<String>> {
        sourceRefs?.let { return it }
        val refs = HashMap<String, MutableSet<String>>()
        recipeRefs.clear()
        recipeFiles().forEach { file ->
            val entry = refsOf(read(file) ?: return@forEach)
            recipeRefs[file.name] = entry
            entry.sourceIds.forEach { refs.getOrPut(it) { HashSet() }.add(file.name) }
        }
        sourceRefs = refs
        return refs
    }

    private fun loadRecipe(outputFile: File): PhotoRecipe? {
        val recipeFile = recipeFileFor(outputFile)
        if (!recipeFile.exists()) return null
        return read(recipeFile)
    }

    private fun read(recipeFile: File): PhotoRecipe? = runCatching {
        val recipe = json.decodeFromString<PhotoRecipe>(recipeFile.readText())
        recipe.copy(slots = recipe.slots.filter { isSourceId(it.sourceId) })
    }.onFailure {
        Log.w(LogTags.APP, "PHOTO_RECIPE_LOAD_WARN: ${it.message}")
    }.getOrNull()

    private fun recipeFileFor(outputFile: File): File =
        File(recipesDir, "${outputFile.nameWithoutExtension}.json")
}
