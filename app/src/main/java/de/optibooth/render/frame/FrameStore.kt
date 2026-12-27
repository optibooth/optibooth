package de.optibooth.render.frame

import java.util.Locale
import de.optibooth.R
import de.optibooth.core.LogTags
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import de.optibooth.core.Log
import android.util.LruCache
import com.caverock.androidsvg.PreserveAspectRatio
import com.caverock.androidsvg.SVG
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import de.optibooth.io.AtomicFiles
import de.optibooth.settings.bundledFrameId

internal class FrameStore(private val context: Context) {

    private val overlaysDir = File(context.filesDir, "overlays").apply { if (!exists()) mkdirs() }
    private val labelsFile = File(overlaysDir, "custom_labels.json")
    private val stickerCache = ConcurrentHashMap<String, SVG>()
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    /** Guards the one-time copy of the bundled frames (listFrames may run on several threads). */
    private val bundledLock = Any()
    @Volatile private var bundledChecked = false
    private val bundledFrames by lazy {
        context.assets.open(BundledFrames.MANIFEST).use { BundledFrames.parse(it.reader().readText()) }
    }
    private val notInRandom by lazy {
        runCatching { bundledFrames.filterNot { it.inRandom }.mapTo(HashSet()) { bundledFrameId(it.file) } }.getOrDefault(emptySet())
    }

    init {
        purgeNonUserOverlays()
    }

    /**
     * Copies the frames shipped in `assets/frames/` ([BundledFrames]) into the user's frames, each
     * set once per install: afterwards they are ordinary frames, and deleted ones stay deleted
     * (marker file per set).
     * Fixed file names make a copy that was interrupted (crash, full disk) safe to repeat.
     */
    private fun ensureBundledFrames() {
        if (bundledChecked) return
        synchronized(bundledLock) {
            if (bundledChecked) return
            bundledChecked = true
            runCatching {
                for ((set, entries) in bundledFrames.groupBy { it.set }) {
                    val marker = File(context.filesDir, BundledFrames.marker(set))
                    if (marker.exists()) continue
                    val start = System.currentTimeMillis()
                    entries.forEachIndexed { i, entry ->
                        val file = File(overlaysDir, bundledFrameId(entry.file))
                        AtomicFiles.write(file, context.assets.open("${BundledFrames.DIR}/${entry.file}").use { it.readBytes() })
                        file.setLastModified(start + i * 1000L) // listFrames sorts by mtime: keep the manifest order
                        saveCustomLabel(file.name, entry.label(Locale.getDefault()))
                    }
                    AtomicFiles.writeText(marker, "")
                    Log.i(LogTags.APP, "BUNDLED_FRAMES set=$set copied=${entries.size}")
                }
            }.onFailure { Log.w(LogTags.APP, "BUNDLED_FRAMES_FAIL (retried on next start): ${it.message}") }
        }
    }

    /**
     * Frames are user uploads and copied bundled frames (all named `custom_*`, plus `custom_labels.json`).
     * Any other file in [overlaysDir] is not a frame and is removed.
     */
    private fun purgeNonUserOverlays() {
        // also removes leftovers of interrupted atomic writes (".custom_*.tmp-*")
        val stale = overlaysDir.listFiles { f -> f.isFile && !f.name.startsWith(CUSTOM_PREFIX) }
            ?: return
        stale.forEach { f ->
            if (f.delete()) {
                Log.i(LogTags.APP, "OVERLAY_PURGE ${f.name}")
            } else {
                Log.w(LogTags.APP, "OVERLAY_PURGE_FAIL ${f.name}")
            }
        }
    }

    fun listFrames(): List<FrameOption> {
        ensureBundledFrames()
        val list = mutableListOf(
            FrameOption("none", context.getString(R.string.frame_none), null),
            FrameOption(RANDOM_FRAME_ID, context.getString(R.string.common_random), null)
        )
        val labels = loadCustomLabels()
        val customs = overlaysDir.listFiles { f ->
            f.name.startsWith(CUSTOM_PREFIX) &&
                (f.extension.equals("png", true) || f.extension.equals("svg", true))
        }?.sortedBy { it.lastModified() } ?: emptyList()

        customs.forEachIndexed { idx, file ->
            val label = labels[file.name]?.takeIf { it.isNotBlank() } ?: context.getString(R.string.frame_custom_unnamed, idx + 1)
            list.add(FrameOption(file.name, label, file, inRandom = file.name !in notInRandom))
        }
        return list
    }

    /** Only user-uploaded frames (`custom_*`) have an overlay file. */
    fun resolveOverlayFile(frameId: String): File? =
        if (isCustomFrameId(frameId)) File(overlaysDir, frameId) else null

    /**
     * Loads a vector sticker from `assets/stickers/<name>`, applies a hex color mapping
     * (e.g. "#000000" -> "#FFFFFF") and caches the parsed SVG per (name, palette).
     */
    fun loadSticker(name: String, recolor: Map<String, String> = emptyMap()): SVG? {
        val key = name + recolor.entries.joinToString(prefix = "|") { "${it.key}>${it.value}" }
        stickerCache[key]?.let { return it }
        val svg = runCatching {
            var text = context.assets.open("stickers/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
            recolor.forEach { (from, to) -> text = text.replace(from, to, ignoreCase = true) }
            SVG.getFromString(text).apply {
                if (documentViewBox == null && documentWidth > 0f && documentHeight > 0f) {
                    setDocumentViewBox(0f, 0f, documentWidth, documentHeight)
                }
                setDocumentWidth("100%")
                setDocumentHeight("100%")
                setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)
            }
        }.onFailure {
            Log.w(LogTags.APP, "STICKER_LOAD_ERR $name: ${it.message}")
        }.getOrNull() ?: return null
        stickerCache[key] = svg
        return svg
    }

    fun loadAssetTypeface(fontAssetPath: String): Typeface? {
        typefaceCache[fontAssetPath]?.let { return it }
        return runCatching {
            Typeface.createFromAsset(context.assets, fontAssetPath)
        }.getOrNull()?.also { typefaceCache[fontAssetPath] = it }
    }

    fun importCustomOverlay(uri: Uri): FrameOption? {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val baos = ByteArrayOutputStream(64 * 1024)
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_IMPORT_BYTES) {
                        throw IllegalArgumentException("Overlay file exceeds 25 MB limit")
                    }
                    baos.write(buf, 0, n)
                }
                baos.toByteArray()
            } ?: return null
            importCustomOverlayBytes(bytes, null)
        }.getOrElse {
            Log.w(LogTags.APP, "OVERLAY_IMPORT_FAIL: ${it.message}")
            null
        }
    }

    fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption? {
        if (bytes.isEmpty() || bytes.size > MAX_IMPORT_BYTES) return null
        return runCatching {
            // unique, collision-free names (two imports in the same millisecond used to overwrite)
            val base = "${CUSTOM_PREFIX}${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
            val file: File
            if (looksLikeSvg(bytes)) {
                val rawSvg = bytes.toString(Charsets.UTF_8)
                val reject = ImportLimits.rejectSvg(bytes.size, rawSvg)
                if (reject != null) {
                    Log.w(LogTags.APP, "OVERLAY_IMPORT_REJECT svg: $reject")
                    return null
                }
                // Scripts, handlers, foreignObject and external refs never reach disk (or the web preview).
                val svgText = SvgSanitizer.sanitize(rawSvg)
                if (svgText == null) {
                    Log.w(LogTags.APP, "OVERLAY_IMPORT_REJECT svg: not a well-formed SVG document")
                    return null
                }
                SVG.getFromString(svgText)
                file = File(overlaysDir, "$base.svg")
                AtomicFiles.writeText(file, svgText)
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val reject = ImportLimits.rejectRaster(opts.outWidth, opts.outHeight)
                if (reject != null) {
                    Log.w(LogTags.APP, "OVERLAY_IMPORT_REJECT ${opts.outWidth}x${opts.outHeight}: $reject")
                    return null
                }
                file = File(overlaysDir, "$base.png")
                val isPng = bytes.size >= 8 &&
                    bytes[0] == 0x89.toByte() &&
                    bytes[1] == 0x50.toByte() &&
                    bytes[2] == 0x4E.toByte() &&
                    bytes[3] == 0x47.toByte()
                val sample = ImportLimits.sampleSize(opts.outWidth, opts.outHeight)
                if (isPng && sample == 1) {
                    AtomicFiles.write(file, bytes)
                } else {
                    // JPEG/WebP → PNG; oversized rasters are sampled down to print size first
                    val decOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decOpts) ?: return null
                    try {
                        AtomicFiles.write(file) { out ->
                            check(bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { "frame could not be written" }
                        }
                    } finally {
                        bmp.recycle()
                    }
                }
            }

            val cleanLabel = label?.trim()?.take(40)
            if (!cleanLabel.isNullOrEmpty()) {
                saveCustomLabel(file.name, cleanLabel)
            }
            listFrames().firstOrNull { it.id == file.name }
        }.getOrElse {
            Log.w(LogTags.APP, "OVERLAY_IMPORT_BYTES_FAIL: ${it.message}")
            null
        }
    }

    /** Plain file name of a user upload; rejects path separators so ids cannot escape [overlaysDir]. */
    private fun isCustomFrameId(frameId: String): Boolean =
        frameId.startsWith(CUSTOM_PREFIX) && frameId != labelsFile.name &&
            '/' !in frameId && '\\' !in frameId

    private fun looksLikeSvg(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, min(bytes.size, 512))
            .toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            .lowercase()
        return head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"))
    }

    fun deleteCustomOverlay(frameId: String) {
        if (isCustomFrameId(frameId)) {
            synchronized(lockFor(frameId)) {
                File(overlaysDir, frameId).delete()
                dropAdaptive(frameId)
                adaptiveRoot(frameId).deleteRecursively()
            }
            removeCustomLabel(frameId)
        }
    }

    @Synchronized
    private fun loadCustomLabels(): Map<String, String> {
        if (!labelsFile.exists()) return emptyMap()
        return runCatching {
            val obj = JSONObject(labelsFile.readText())
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { k ->
                map[k] = obj.optString(k, "")
            }
            map
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    private fun saveCustomLabel(fileName: String, label: String) {
        runCatching {
            val obj = if (labelsFile.exists()) JSONObject(labelsFile.readText()) else JSONObject()
            obj.put(fileName, label)
            AtomicFiles.writeText(labelsFile, obj.toString())
        }
    }

    @Synchronized
    private fun removeCustomLabel(fileName: String) {
        if (!labelsFile.exists()) return
        runCatching {
            val obj = JSONObject(labelsFile.readText())
            obj.remove(fileName)
            AtomicFiles.writeText(labelsFile, obj.toString())
        }
    }

    // ------------------------------------------------------------------
    // Adaptive frames ("anchored layers"). Layout on disk:
    //   <frameId>.adaptive/corrections.json   manual anchor/fit choices (survive rebuilds)
    //   <frameId>.adaptive/v_<hash(key)>/      one immutable decomposition per source key
    //       frame.json + p*.png                (SVG text variants each get their own dir)
    // A variant is built in a temp dir and renamed into place, so concurrent renders that still
    // hold an older AdaptiveFrame keep reading complete, unchanged piece files.
    // ------------------------------------------------------------------

    private val buildLocks = ConcurrentHashMap<String, Any>()
    private val adaptiveCache = object : LinkedHashMap<String, AdaptiveFrame>(ADAPTIVE_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AdaptiveFrame>?) = size > ADAPTIVE_CACHE_ENTRIES
    }
    private val pieceCache = object : LruCache<String, Bitmap>(PIECE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val frameJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private fun lockFor(frameId: String): Any = buildLocks.getOrPut(frameId) { Any() }

    private fun adaptiveRoot(frameId: String) = File(overlaysDir, frameId + ADAPTIVE_SUFFIX)

    private fun versionDir(frameId: String, key: String) = File(adaptiveRoot(frameId), versionName(key))

    private fun cacheKey(frameId: String, key: String) = "$frameId|$key"

    private fun cached(frameId: String, key: String): AdaptiveFrame? =
        synchronized(adaptiveCache) { adaptiveCache[cacheKey(frameId, key)] }

    private fun sourceKey(src: File, frameText: String): String =
        if (src.extension.equals("svg", true)) "v${FrameDecomposer.VERSION}:svg:${src.length()}:${src.lastModified()}:${frameText.hashCode()}"
        else "v${FrameDecomposer.VERSION}:png:${src.length()}:${src.lastModified()}"

    /**
     * Anchored-layer description of a user frame. Built on first use by [FrameDecomposer] and
     * persisted next to the original (the original file is never modified). Manual corrections
     * (anchor / fit per part) live in their own file and are re-applied by region overlap, so
     * they survive rebuilds, part-count changes and corrupt manifests.
     */
    fun loadAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? {
        if (!isCustomFrameId(frameId)) return null
        val src = File(overlaysDir, frameId)
        if (!src.isFile) return null
        val key = sourceKey(src, frameText)
        cached(frameId, key)?.let { return it }
        synchronized(lockFor(frameId)) {
            cached(frameId, key)?.let { return it }
            val base = readManifest(frameId, key)
                ?: runCatching { buildAdaptive(frameId, src, key, frameText, replace = true) }
                    .onFailure { Log.w(LogTags.APP, "FRAME_ADAPTIVE_BUILD_FAIL $frameId: ${it.message}") }
                    .getOrNull()
                ?: return null
            migrateLegacyLayout(frameId, base)
            val merged = FrameCorrections.apply(base, loadCorrections(frameId))
            synchronized(adaptiveCache) { adaptiveCache[cacheKey(frameId, key)] = merged }
            return merged
        }
    }

    /** Persists manual corrections (anchor / fit). Piece images are unchanged. */
    fun saveAdaptiveFrame(frameId: String, frame: AdaptiveFrame) {
        if (!isCustomFrameId(frameId)) return
        synchronized(lockFor(frameId)) {
            val file = File(adaptiveRoot(frameId).apply { mkdirs() }, CORRECTIONS)
            // store only real deviations from the automatic result; keep other variants' corrections
            val auto = readManifest(frameId, frame.sourceKey)
            val parts = FrameCorrections.unrelated(loadCorrections(frameId), frame) + FrameCorrections.diff(auto, frame)
            AtomicFiles.writeText(file, frameJson.encodeToString(FrameCorrectionsFile(parts = parts)))
            synchronized(adaptiveCache) {
                // other variants (texts) re-merge the new corrections on next load
                adaptiveCache.keys.removeAll { it.startsWith("$frameId|") }
                adaptiveCache[cacheKey(frameId, frame.sourceKey)] = frame
            }
        }
    }

    /** Throws away corrections and runs the automatic decomposition again (atomic swap). */
    fun redetectAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? {
        if (!isCustomFrameId(frameId)) return null
        val src = File(overlaysDir, frameId)
        if (!src.isFile) return null
        synchronized(lockFor(frameId)) {
            File(adaptiveRoot(frameId), CORRECTIONS).delete()
            dropAdaptive(frameId)
            val key = sourceKey(src, frameText)
            val built = runCatching { buildAdaptive(frameId, src, key, frameText, replace = true) }
                .onFailure { Log.w(LogTags.APP, "FRAME_ADAPTIVE_REDETECT_FAIL $frameId: ${it.message}") }
                .getOrNull() ?: return null
            synchronized(adaptiveCache) { adaptiveCache[cacheKey(frameId, key)] = built }
            return built
        }
    }

    /**
     * Piece bitmap of the decomposition [sourceKey] (cached; never recycle the result).
     * Mipmaps keep large pieces from aliasing when drawn small (tiles, thumbnails, previews).
     */
    fun loadFramePiece(frameId: String, sourceKey: String, file: String): Bitmap? {
        if (file.isEmpty() || '/' in file || '\\' in file || !isCustomFrameId(frameId)) return null
        val version = versionName(sourceKey)
        val key = "$frameId/$version/$file"
        pieceCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        val f = File(File(adaptiveRoot(frameId), version), file)
        if (!f.isFile) return null
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return null
        bmp.setHasMipMap(true)
        pieceCache.put(key, bmp)
        return bmp
    }

    private fun dropAdaptive(frameId: String) {
        synchronized(adaptiveCache) { adaptiveCache.keys.removeAll { it.startsWith("$frameId|") } }
        // entries are only dropped, never recycled: an in-flight render may still draw them
        pieceCache.snapshot().keys.filter { it.startsWith("$frameId/") }.forEach { pieceCache.remove(it) }
    }

    /** Manifest of variant [key] if complete and readable (null → rebuild). */
    private fun readManifest(frameId: String, key: String): AdaptiveFrame? {
        val dir = versionDir(frameId, key)
        val manifest = File(dir, MANIFEST)
        if (!manifest.isFile) return null
        val stored = runCatching { frameJson.decodeFromString<AdaptiveFrame>(manifest.readText()) }
            .onFailure { Log.w(LogTags.APP, "FRAME_MANIFEST_CORRUPT $frameId: ${it.message}") }
            .getOrNull() ?: return null
        if (stored.sourceKey != key) return null
        if (stored.parts.flatMap { it.pieces }.any { !File(dir, it.file).isFile }) return null
        dir.setLastModified(System.currentTimeMillis()) // LRU for pruning
        return stored
    }

    private fun loadCorrections(frameId: String): List<PartCorrection> {
        val file = File(adaptiveRoot(frameId), CORRECTIONS)
        if (!file.isFile) return emptyList()
        return runCatching { frameJson.decodeFromString<FrameCorrectionsFile>(file.readText()).parts }
            .onFailure { Log.w(LogTags.APP, "FRAME_CORRECTIONS_CORRUPT $frameId: ${it.message}") }
            .getOrDefault(emptyList())
    }

    /**
     * One-time migration of the pre-versioned layout (`<id>.adaptive/frame.json` + pieces): the
     * user's deviations from [auto] become corrections, the old flat files are removed.
     */
    private fun migrateLegacyLayout(frameId: String, auto: AdaptiveFrame) {
        val root = adaptiveRoot(frameId)
        val legacy = File(root, MANIFEST)
        if (!legacy.isFile) return
        val corrections = File(root, CORRECTIONS)
        if (!corrections.isFile) {
            runCatching { frameJson.decodeFromString<AdaptiveFrame>(legacy.readText()) }.getOrNull()?.let { old ->
                val diff = FrameCorrections.diff(auto, old)
                if (diff.isNotEmpty()) {
                    runCatching { AtomicFiles.writeText(corrections, frameJson.encodeToString(FrameCorrectionsFile(parts = diff))) }
                }
            }
        }
        root.listFiles { f -> f.isFile && f.name != CORRECTIONS }?.forEach { it.delete() }
    }

    /**
     * Decomposes [src] into a fresh temp dir and atomically moves it to the variant dir of [key].
     * With [replace] an existing variant dir is swapped out (renamed away, then deleted).
     */
    private fun buildAdaptive(frameId: String, src: File, key: String, frameText: String, replace: Boolean): AdaptiveFrame {
        val root = adaptiveRoot(frameId).apply { mkdirs() }
        val tmp = File(root, ".build-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val spec = decomposeInto(tmp, src, key, frameText)
            AtomicFiles.writeText(File(tmp, MANIFEST), frameJson.encodeToString(spec))
            val target = versionDir(frameId, key)
            if (target.exists()) {
                if (!replace) return spec
                val trash = File(root, ".trash-${UUID.randomUUID()}")
                if (!target.renameTo(trash)) error("cannot move old variant aside")
                trash.deleteRecursively()
                pieceCache.snapshot().keys.filter { it.startsWith("$frameId/${target.name}/") }.forEach { pieceCache.remove(it) }
            }
            if (!tmp.renameTo(target)) error("cannot publish variant")
            pruneVersions(root, keep = target)
            Log.i(LogTags.APP, "FRAME_ADAPTIVE_BUILT $frameId ${target.name} parts=${spec.parts.joinToString { "${it.anchor}/${it.fit}" }}")
            return spec
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    /** Keeps the [MAX_VERSIONS] most recently used variants (+ [keep]); removes stale temp dirs. */
    private fun pruneVersions(root: File, keep: File) {
        val now = System.currentTimeMillis()
        root.listFiles { f -> f.isDirectory && (f.name.startsWith(".build-") || f.name.startsWith(".trash-")) }
            ?.filter { now - it.lastModified() > STALE_TMP_MS }
            ?.forEach { it.deleteRecursively() }
        val versions = root.listFiles { f -> f.isDirectory && f.name.startsWith("v_") && f != keep }
            ?.sortedByDescending { it.lastModified() } ?: return
        versions.drop(MAX_VERSIONS - 1).forEach { it.deleteRecursively() }
    }

    private fun decomposeInto(dir: File, src: File, key: String, frameText: String): AdaptiveFrame {
        val isSvg = src.extension.equals("svg", true)
        val spec: AdaptiveFrame
        if (isSvg) {
            // vector frames: rasterize once at print size, then treat like a PNG
            val raw = src.readText(Charsets.UTF_8)
            val resolved = SvgFrameTemplates.resolve(raw, frameText)
            val svg = SVG.getFromString(resolved).apply {
                if (documentViewBox == null && documentWidth > 0f && documentHeight > 0f) setDocumentViewBox(0f, 0f, documentWidth, documentHeight)
            }
            val box = svg.documentViewBox
            val aspect = if (box != null && box.height() > 0f) box.width() / box.height() else 1.5f
            val w = if (aspect >= 1f) SVG_RASTER_LONG else (SVG_RASTER_LONG * aspect).toInt()
            val h = if (aspect >= 1f) (SVG_RASTER_LONG / aspect).toInt() else SVG_RASTER_LONG
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)
            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                svg.renderToCanvas(android.graphics.Canvas(full), android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()))
                spec = decomposeBitmap(full, key)
                for (p in spec.parts.flatMap { it.pieces }) {
                    val crop = Bitmap.createBitmap(full, p.srcL, p.srcT, p.w, p.h)
                    writePng(File(dir, p.file), crop)
                    if (crop !== full) crop.recycle()
                }
            } finally {
                full.recycle()
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.absolutePath, bounds)
            val sw = bounds.outWidth
            val sh = bounds.outHeight
            require(sw > 0 && sh > 0) { "undecodable frame" }
            // analysis grid from a sampled decode; crops via region decoder (no full 24 MP decode)
            var sample = 1
            while (max(sw, sh) / (sample * 2) >= GRID_LONG) sample *= 2
            val sampled = BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("sampled decode failed")
            val gridScale = GRID_LONG.toFloat() / max(sampled.width, sampled.height)
            val gw = max(1, (sampled.width * gridScale).toInt())
            val gh = max(1, (sampled.height * gridScale).toInt())
            val grid = Bitmap.createScaledBitmap(sampled, gw, gh, true)
            if (grid !== sampled) sampled.recycle()
            val px = IntArray(gw * gh)
            grid.getPixels(px, 0, gw, 0, 0, gw, gh)
            grid.recycle()
            spec = FrameDecomposer.decompose(IntArray(px.size) { px[it] ushr 24 }, gw, gh, sw, sh, key)
            val decoder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(src.absolutePath)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(src.absolutePath, false)
            }
            try {
                for (p in spec.parts.flatMap { it.pieces }) {
                    val crop = decoder.decodeRegion(Rect(p.srcL, p.srcT, p.srcR, p.srcB), BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }) ?: error("region decode failed for ${p.file}")
                    writePng(File(dir, p.file), crop)
                    crop.recycle()
                }
            } finally {
                decoder.recycle()
            }
        }
        return spec
    }

    private fun decomposeBitmap(full: Bitmap, key: String): AdaptiveFrame {
        val scale = GRID_LONG.toFloat() / max(full.width, full.height)
        val gw = max(1, (full.width * scale).toInt())
        val gh = max(1, (full.height * scale).toInt())
        val grid = Bitmap.createScaledBitmap(full, gw, gh, true)
        val px = IntArray(gw * gh)
        grid.getPixels(px, 0, gw, 0, 0, gw, gh)
        if (grid !== full) grid.recycle()
        return FrameDecomposer.decompose(IntArray(px.size) { px[it] ushr 24 }, gw, gh, full.width, full.height, key)
    }

    private fun writePng(file: File, bmp: Bitmap) {
        AtomicFiles.write(file) { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) { "frame could not be written" } }
    }

    companion object {
        const val RANDOM_FRAME_ID = "random"
        private const val ADAPTIVE_SUFFIX = ".adaptive"
        private const val MANIFEST = "frame.json"
        private const val CORRECTIONS = "corrections.json"
        /** Decomposed variants kept per frame (SVG text variants, rebuilds still being drawn). */
        private const val MAX_VERSIONS = 8
        /** In-memory decompositions (frameId × sourceKey); editor + live view alternate texts. */
        private const val ADAPTIVE_CACHE_ENTRIES = 16
        private const val GRID_LONG = 600
        private const val SVG_RASTER_LONG = 4800
        private const val PIECE_CACHE_BYTES = 96 * 1024 * 1024
        /** Temp build/trash dirs older than this are leftovers of a crash. */
        private const val STALE_TMP_MS = 10 * 60 * 1000L
        private const val CUSTOM_PREFIX = "custom_"
        private const val MAX_IMPORT_BYTES = 25 * 1024 * 1024

        /** Stable directory name for a decomposition variant (hash of its source key). */
        internal fun versionName(sourceKey: String): String {
            val d = MessageDigest.getInstance("SHA-256").digest(sourceKey.toByteArray(Charsets.UTF_8))
            return "v_" + d.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Import guards (pure, JVM-testable): decompression bombs and XML entity tricks are rejected
 * before anything is fully decoded or parsed.
 */
internal object ImportLimits {
    const val MAX_RASTER_SIDE = 10_000
    const val MAX_RASTER_PIXELS = 40_000_000L
    /** Stored raster frames are sampled down to about print size (SVG raster size). */
    const val TARGET_LONG_SIDE = 4800
    const val MAX_SVG_BYTES = 2 * 1024 * 1024

    fun rejectRaster(w: Int, h: Int): String? = when {
        w <= 0 || h <= 0 -> "undecodable"
        w > MAX_RASTER_SIDE || h > MAX_RASTER_SIDE -> "side > $MAX_RASTER_SIDE px"
        w.toLong() * h.toLong() > MAX_RASTER_PIXELS -> "more than ${MAX_RASTER_PIXELS / 1_000_000} MP"
        else -> null
    }

    /** Power-of-two sample size so the long side is at most ~[TARGET_LONG_SIDE] (1 = keep). */
    fun sampleSize(w: Int, h: Int): Int {
        var s = 1
        while (maxOf(w, h) / s > TARGET_LONG_SIDE * 5 / 4) s *= 2
        return s
    }

    fun rejectSvg(byteCount: Int, text: String): String? {
        if (byteCount > MAX_SVG_BYTES) return "larger than ${MAX_SVG_BYTES / (1024 * 1024)} MB"
        val lower = text.lowercase()
        if ("<!doctype" in lower) return "DOCTYPE not allowed"
        if ("<!entity" in lower) return "ENTITY not allowed"
        return null
    }
}

/** Manifest of the frames shipped in `assets/frames/` (pure, JVM-testable). */
internal object BundledFrames {
    const val DIR = "frames"
    const val MANIFEST = "$DIR/bundled.json"

    /** Present once a set was copied. Its name is on every install: never change it. */
    fun marker(set: Int) = "frames_bundled_v$set"

    /**
     * @param labels display name per language code; English is mandatory.
     * @param set give new frames the next number: existing installs get them without the return of deleted ones.
     * @param inRandom false: for one kind of event. "Random" takes it only if it is in the frame mix.
     */
    data class Entry(val file: String, val labels: Map<String, String>, val set: Int = 1, val inRandom: Boolean = true) {
        fun label(locale: Locale): String = labels[locale.language] ?: labels.getValue(DEFAULT_LANGUAGE)
    }

    const val DEFAULT_LANGUAGE = "en"

    fun parse(json: String): List<Entry> {
        val arr = org.json.JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val labels = o.getJSONObject("labels")
            Entry(
                file = o.getString("file"),
                labels = labels.keys().asSequence().associateWith(labels::getString),
                set = o.optInt("set", 1),
                inRandom = o.optBoolean("inRandom", true)
            )
        }
    }
}
