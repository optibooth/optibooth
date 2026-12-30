package de.optibooth.collage

import de.optibooth.settings.RetiredFrames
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
    private val baseDir: File,
    /** A source is gone for good: derived copies of it (thumbnails) must go as well. */
    private val onSourceDeleted: (sourceId: String) -> Unit = {}
) {

    /** Every single shot as the camera took it, also those inside collages. Read only outside this class. */
    val sourcesDir: File by lazy {
        File(baseDir, "sources").apply {
            if (!exists()) mkdirs()
            AtomicFiles.cleanTempFiles(this)
        }
    }

    private val recipesDir: File by lazy {
        File(baseDir, "recipes").apply {
            if (!exists()) mkdirs()
            AtomicFiles.cleanTempFiles(this)
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val lock = Any()

    /** sourceId → recipe file names referencing it (lazy; guarded by [lock]). */
    private var sourceRefs: MutableMap<String, MutableSet<String>>? = null

    /** recipe file name → its sourceIds (reverse of [sourceRefs]). */
    private val recipeRefs = HashMap<String, Set<String>>()

    fun saveRawSource(bytes: ByteArray): String {
        val hash = sha256Hex(bytes).take(24)
        val sourceId = "src_${hash}.jpg"
        val target = File(sourcesDir, sourceId)
        synchronized(lock) {
            // dedupe only on a complete file; a truncated one (crash mid-write) is repaired
            if (!target.isFile || target.length() != bytes.size.toLong()) {
                AtomicFiles.write(target, bytes)
            } else {
                // reused by a new photo: restart its orphan grace period (see sweepOrphans)
                target.setLastModified(System.currentTimeMillis())
            }
        }
        return sourceId
    }

    fun sourceFile(sourceId: String): File = File(sourcesDir, sourceId)

    fun listAllSources(): List<File> =
        sourcesDir.listFiles { f -> f.isFile && f.extension.equals("jpg", ignoreCase = true) && !AtomicFiles.isTempFile(f) }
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
        val frames = slotFramesOf(recipe, resolvedSlots.size).map(RetiredFrames::current)
        val framedSlots = resolvedSlots.mapIndexed { idx, slot -> slot.copy(frameId = frames[idx]) }
        val config = CollageEditorConfig(
            mode = if (recipe.captureDate == null) recipe.mode.asMosaic else recipe.mode, // no day: from version 1.11 or older
            frameId = RetiredFrames.current(FrameAssignment.fixed(recipe.frameId)),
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
        if (file.parentFile == sourcesDir) {
            return ResolvedSource(file = file, mirrored = false)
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

    fun deleteRecipeFor(outputFile: File) {
        synchronized(lock) {
            val recipeFile = recipeFileFor(outputFile)
            if (!recipeFile.exists()) return
            val refs = index()
            val ids = recipeRefs.remove(recipeFile.name) ?: emptySet()
            recipeFile.delete()
            release(ids, recipeFile.name, refs)
        }
    }

    /** [recipeName] no longer needs [ids]: a source without any other recipe goes. Caller holds [lock]. */
    private fun release(ids: Set<String>, recipeName: String, refs: MutableMap<String, MutableSet<String>>) {
        for (id in ids) {
            val users = refs[id]
            users?.remove(recipeName)
            if (users.isNullOrEmpty()) {
                refs.remove(id)
                sourceFile(id).delete()
                onSourceDeleted(id)
            }
        }
    }

    /**
     * Removes recipes whose photo is gone ([liveOutputs] = base names of existing photos) and
     * sources no remaining recipe references, both only if last modified before [olderThan]
     * (a capture in flight writes its sources before its recipe).
     *
     * @return number of deleted files
     */
    fun sweepOrphans(liveOutputs: Set<String>, olderThan: Long): Int = synchronized(lock) {
        var removed = 0
        recipesDir.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { recipe ->
            if (recipe.nameWithoutExtension !in liveOutputs && recipe.lastModified() < olderThan && recipe.delete()) removed++
        }
        sourceRefs = null // rebuild from what is left on disk
        val refs = index()
        // The sources of an unreadable recipe are unknown; its photo still needs them.
        if (recipesDir.listFiles { f -> f.isFile && f.extension == "json" }.orEmpty().any { it.name !in recipeRefs }) return removed
        sourcesDir.listFiles { f -> f.isFile && !AtomicFiles.isTempFile(f) }?.forEach { source ->
            if (refs[source.name].isNullOrEmpty() && source.lastModified() < olderThan && source.delete()) {
                onSourceDeleted(source.name)
                removed++
            }
        }
        removed
    }

    fun deleteAll() {
        synchronized(lock) {
            recipesDir.listFiles()?.forEach { it.delete() }
            sourcesDir.listFiles()?.forEach { it.delete() }
            sourceRefs = HashMap()
            recipeRefs.clear()
        }
    }

    private fun ensureSourceIdForFile(file: File): String {
        if (file.parentFile == sourcesDir && file.exists()) {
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
        val recipeFile = recipeFileFor(outputFile)
        synchronized(lock) {
            val refs = index() // before the write: it still knows the photos of the old recipe
            AtomicFiles.writeText(recipeFile, json.encodeToString(recipe))
            val before = recipeRefs[recipeFile.name].orEmpty()
            val ids = recipe.slots.map { it.sourceId }.toSet()
            recipeRefs[recipeFile.name] = ids
            ids.forEach { refs.getOrPut(it) { HashSet() }.add(recipeFile.name) }
            release(before - ids, recipeFile.name, refs)
        }
    }

    /** Builds the reference index from disk once (caller holds [lock]). */
    private fun index(): MutableMap<String, MutableSet<String>> {
        sourceRefs?.let { return it }
        val refs = HashMap<String, MutableSet<String>>()
        recipeRefs.clear()
        recipesDir.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { file ->
            val recipe = runCatching { json.decodeFromString<PhotoRecipe>(file.readText()) }.getOrNull() ?: return@forEach
            val ids = recipe.slots.map { it.sourceId }.toSet()
            recipeRefs[file.name] = ids
            ids.forEach { refs.getOrPut(it) { HashSet() }.add(file.name) }
        }
        sourceRefs = refs
        return refs
    }

    private fun loadRecipe(outputFile: File): PhotoRecipe? {
        val recipeFile = recipeFileFor(outputFile)
        if (!recipeFile.exists()) return null
        return runCatching {
            json.decodeFromString<PhotoRecipe>(recipeFile.readText())
        }.onFailure {
            Log.w(LogTags.APP, "PHOTO_RECIPE_LOAD_WARN: ${it.message}")
        }.getOrNull()
    }

    private fun recipeFileFor(outputFile: File): File =
        File(recipesDir, "${outputFile.nameWithoutExtension}.json")

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
