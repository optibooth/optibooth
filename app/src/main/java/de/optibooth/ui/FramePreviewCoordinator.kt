package de.optibooth.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.settings.PhotoLook
import android.graphics.Bitmap
import android.net.Uri
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.CollageTemplates
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.render.frame.FramePlan
import de.optibooth.render.frame.FrameStore
import de.optibooth.render.frame.TemplateFrames
import de.optibooth.settings.EventDate
import de.optibooth.settings.OptiboothSettings
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

import javax.inject.Inject

/**
 * Coordinates frame listing, custom overlay import/deletion, and off-main-thread preview rendering.
 */
class FramePreviewCoordinator @Inject constructor(
    private val store: FramePreviewStore,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider
) {
    data class ResolvedOverlay(
        val frames: List<FrameOption>,
        val validFrameId: String
    )

    suspend fun resolveLiveOverlay(settings: OptiboothSettings): ResolvedOverlay =
        withContext(dispatchers.io) {
            val frames = store.listFrames()
            val validId = if (frames.any { it.id == settings.selectedFrameId }) {
                settings.selectedFrameId
            } else {
                "none"
            }
            ResolvedOverlay(frames = frames, validFrameId = validId)
        }

    suspend fun listFrames(): List<FrameOption> = withContext(dispatchers.io) {
        store.listFrames()
    }

    suspend fun importCustomOverlay(uri: Uri): FrameOption? = withContext(dispatchers.io) {
        store.importCustomOverlay(uri)
    }

    suspend fun deleteCustomOverlay(frameId: String) = withContext(dispatchers.io) {
        store.deleteCustomOverlay(frameId)
        invalidateFrame(frameId)
    }

    suspend fun loadFramePreview(frameId: String, frameText: String): Bitmap? =
        withContext(dispatchers.io) {
            store.getFrameBitmap(frameId = frameId, maxDim = 240, frameText = frameText)
        }

    /** Immersive capture base (CPU-bound render, off the main thread). */
    suspend fun loadCollageBase(
        shots: List<ByteArray>,
        mode: CaptureMode,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig,
        maxPx: Int
    ): CollagePreviewResult? = withContext(dispatchers.default) {
        store.buildCollageBase(shots, mode, maxPx, maxPx, mirror, frameId, frameText, config)
    }

    /** Templates print the day in the language of the device. */
    private fun templateKey(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames) =
        "$mode|${look.on(mode)}|$title|${EventDate.today()}|${Locale.getDefault()}|" +
            frames.takeIf { CollageTemplates.framesApply(mode, it.onCollages) }

    private val templateMutex = Mutex()
    private val templateCache = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean = size > 64
    }

    /** Thumbnail of a template with the sample photos. Rendered sequentially off the main thread and cached. */
    suspend fun loadTemplatePreview(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames = TemplateFrames.NONE): Bitmap? =
        withContext(dispatchers.default) {
            val key = templateKey(mode, look, title, frames)
            templateMutex.withLock {
                templateCache[key]?.takeIf { !it.isRecycled }?.let { return@withLock it }
                runCatching { store.buildTemplatePreview(mode, look, title, TEMPLATE_THUMB_W, TEMPLATE_THUMB_H, null, frames) }
                    .getOrNull()
                    ?.also { templateCache[key] = it }
            }
        }

    /** A template large enough to be looked at, with the sample photos. Not cached. */
    suspend fun renderTemplatePrint(
        mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames = TemplateFrames.NONE
    ): Bitmap? = withContext(dispatchers.default) {
        runCatching { store.buildTemplatePreview(mode, look, title, TEMPLATE_PRINT_PX, TEMPLATE_PRINT_PX, null, frames) }.getOrNull()
    }

    private val stageMutex = Mutex()
    private val stageCache = object : LinkedHashMap<String, CollagePreviewResult>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CollagePreviewResult>): Boolean = size > 8
    }

    /** A template with holes for the live image, for the choice of the guests. */
    suspend fun loadTemplateStage(
        mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames = TemplateFrames.NONE
    ): CollagePreviewResult? = withContext(dispatchers.default) {
        val key = templateKey(mode, look, title, frames)
        stageMutex.withLock {
            stageCache[key] ?: runCatching {
                store.buildCollageBase(
                    emptyList(), mode, TEMPLATE_PRINT_PX, TEMPLATE_PRINT_PX, false, frames.frameId, frames.text,
                    CollageConfig(
                        footerText = title, showFooter = title.isNotBlank(), look = look, framesOnCollages = frames.onCollages,
                        framePool = if (frames.frameId == FrameStore.RANDOM_FRAME_ID) frames.pool else emptySet(), frameSeed = frames.seed
                    )
                )
            }.getOrNull()?.also { stageCache[key] = it }
        }
    }

    /** Newest live picture for the thumbnails and what was rendered with it. */
    private val liveMutex = Mutex()
    private var livePhoto: Bitmap? = null
    private val liveCache = HashMap<String, Bitmap>()

    /** [frame] fills the template thumbnails from now on, seen through [look]; null: the sample photos again. */
    suspend fun setTemplatePhoto(frame: Bitmap?, look: PhotoLook) = withContext(dispatchers.default) {
        val photo = frame?.let { runCatching { stillOf(it, look) }.getOrNull() }
        liveMutex.withLock {
            liveCache.clear() // may still be on screen: dropped, not recycled
            livePhoto = photo
        }
    }

    /** The provider reuses its bitmaps: a small copy, as the photos will look. */
    private fun stillOf(frame: Bitmap, look: PhotoLook): Bitmap? {
        if (frame.isRecycled) return null
        val scale = minOf(1f, LIVE_PHOTO_MAX / maxOf(frame.width, frame.height).toFloat())
        val small = Bitmap.createBitmap((frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(frame, null, Rect(0, 0, small.width, small.height), Paint(Paint.FILTER_BITMAP_FLAG))
        return GpuEffectsRenderer.applyPhotoLook(small, look)
    }

    /** Like [loadTemplatePreview], with the people in front of the camera. */
    suspend fun loadLiveTemplatePreview(mode: CaptureMode, look: CollageLook, title: String, frames: TemplateFrames = TemplateFrames.NONE): Bitmap? {
        val live = withContext(dispatchers.default) {
            liveMutex.withLock {
                val photo = livePhoto ?: return@withLock null
                val key = templateKey(mode, look, title, frames)
                liveCache[key] ?: runCatching { store.buildTemplatePreview(mode, look, title, TEMPLATE_THUMB_W, TEMPLATE_THUMB_H, photo, frames) }
                    .getOrNull()
                    ?.also { liveCache[key] = it }
            }
        }
        return live ?: loadTemplatePreview(mode, look, title, frames)
    }

    // ------------------------------------------------------------------ adaptive frames

    private val overlayMutex = Mutex()

    /** Composed viewfinder overlays, bounded by bytes (full-screen ARGB overlays are ~10–35 MB each). */
    private val overlayCache = ByteBoundedLru<Bitmap>(OVERLAY_CACHE_BYTES) { it.allocationByteCount.toLong() }

    /** Pictures of their own format around the photo, see [FramePlan]. */
    suspend fun framePlan(frameId: String, photoAspect: Float, frameText: String): FramePlan =
        withContext(dispatchers.io) { store.framePlan(frameId, photoAspect, frameText) }

    /** Live-viewfinder overlay composed for exactly [width]x[height] (same layout as the result). */
    suspend fun renderFrameOverlay(frameId: String, width: Int, height: Int, frameText: String): Bitmap? =
        withContext(dispatchers.io) {
            val key = "$frameId|$frameText|${width}x$height|${EventDate.today()}|${Locale.getDefault()}"
            overlayMutex.withLock {
                overlayCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withLock it }
                runCatching { store.renderFrameOverlay(frameId, width, height, frameText) }.getOrNull()
                    ?.also { overlayCache.put(key, it) }
            }
        }

    /** Builds (decomposes) all user frames once in the background so first use is instant. */
    suspend fun warmUpAdaptiveFrames(frames: List<FrameOption>, frameText: String) = withContext(dispatchers.io) {
        frames.filter { it.file != null }.forEach { runCatching { store.loadAdaptiveFrame(it.id, frameText) } }
    }

    suspend fun loadAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? =
        withContext(dispatchers.io) { store.loadAdaptiveFrame(frameId, frameText) }

    suspend fun saveAdaptiveFrame(frameId: String, frame: AdaptiveFrame) = withContext(dispatchers.io) {
        store.saveAdaptiveFrame(frameId, frame)
        invalidateFrame(frameId)
    }

    suspend fun redetectAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? =
        withContext(dispatchers.io) {
            store.redetectAdaptiveFrame(frameId, frameText).also { invalidateFrame(frameId) }
        }

    /** Import preview: the frame over a placeholder in all reference ratios. */
    suspend fun renderFormatPreviews(frameId: String, frameText: String, highlightPartId: String?): List<Pair<String, Bitmap>> =
        withContext(dispatchers.io) {
            PREVIEW_RATIOS.mapNotNull { (label, aspect) ->
                store.renderFramePreview(frameId, aspect, PREVIEW_DIM, frameText, highlightPartId)?.let { label to it }
            }
        }

    suspend fun renderPartThumbnails(frameId: String, frameText: String, frame: AdaptiveFrame): Map<String, Bitmap> =
        withContext(dispatchers.io) {
            frame.parts.mapNotNull { p -> store.framePartThumbnail(frameId, p.id, frameText, 160)?.let { p.id to it } }.toMap()
        }

    private fun invalidateFrame(frameId: String) {
        overlayCache.removeIf { it.startsWith("$frameId|") }
    }

    private companion object {
        const val PREVIEW_DIM = 420
        val PREVIEW_RATIOS = listOf("3:2" to 1.5f, "1:1" to 1f, "3:4" to 0.75f, "9:16" to 9f / 16f)

        const val LIVE_PHOTO_MAX = 480
        const val TEMPLATE_PRINT_PX = 1000
        const val TEMPLATE_THUMB_W = 360
        const val TEMPLATE_THUMB_H = 270

        const val OVERLAY_CACHE_BYTES = 48L * 1024 * 1024
    }
}

/**
 * Thread-safe LRU bounded by the summed [sizeOf] of its values. Evicted values are only dropped
 * (they may still be on screen), never recycled. The newest entry is always kept.
 */
internal class ByteBoundedLru<V : Any>(private val maxBytes: Long, private val sizeOf: (V) -> Long) {
    private val map = LinkedHashMap<String, V>(8, 0.75f, true)
    private var total = 0L

    @Synchronized
    fun get(key: String): V? = map[key]

    @Synchronized
    fun put(key: String, value: V) {
        map.put(key, value)?.let { total -= sizeOf(it) }
        total += sizeOf(value)
        val it = map.entries.iterator()
        while (total > maxBytes && map.size > 1 && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            total -= sizeOf(e.value)
            it.remove()
        }
    }

    @Synchronized
    fun removeIf(predicate: (String) -> Boolean) {
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (predicate(e.key)) {
                total -= sizeOf(e.value)
                it.remove()
            }
        }
    }

    @get:Synchronized
    val size: Int get() = map.size

    @get:Synchronized
    val bytes: Long get() = total
}
