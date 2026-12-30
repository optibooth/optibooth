package de.optibooth.render.frame

import android.graphics.Bitmap
import android.net.Uri
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollagePreviewResult
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.Occasion
import java.io.File

data class FrameOption(
    val id: String,
    val label: String,
    /** Of an uploaded frame; designs of the app have none. */
    val file: File?,
    /** Events it was made for; empty: suits every event. */
    val occasions: List<Occasion> = emptyList()
) {
    /** Neither "none" nor "random". */
    val isFrame: Boolean get() = id != "none" && id != FrameStore.RANDOM_FRAME_ID
    val isDesign: Boolean get() = id.startsWith(FrameDesigns.PREFIX)

    fun suits(occasion: Occasion): Boolean = occasions.isEmpty() || occasion in occasions
}

/** What "random" picks from: the marked frames, or with none marked all that suit the event. */
fun List<FrameOption>.randomPool(mix: Set<String>, occasion: Occasion): List<FrameOption> {
    val frames = filter { it.isFrame }
    return frames.filter { it.id in mix }.ifEmpty { frames.filter { it.suits(occasion) } }
}

/**
 * Abstraction for frame/overlay listing and custom overlay management,
 * decoupling LocalPhotoServer from Android Context / Bitmap internals.
 */
interface FrameOverlayStore {
    fun listFrames(): List<FrameOption>
    fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption?
    fun deleteCustomOverlay(frameId: String)

    /** PNG of a frame that ships with the app, on a sample photo; uploads are their own preview. */
    fun designPreview(frameId: String): ByteArray? = null
}

interface FramePreviewStore : FrameOverlayStore {
    fun getFrameBitmap(frameId: String, maxDim: Int = 1280, frameText: String): Bitmap?

    /** A collage from the real renderer with [photo] in every slot, or with the sample photos. */
    fun buildTemplatePreview(mode: CaptureMode, look: CollageLook, footerText: String, maxW: Int, maxH: Int, photo: Bitmap? = null): Bitmap
    fun importCustomOverlay(uri: Uri): FrameOption?

    /** How a photo of [photoAspect] and this frame become one picture. */
    fun framePlan(frameId: String, photoAspect: Float, frameText: String): FramePlan = FramePlan.over(photoAspect)

    /** Transparent overlay of the frame composed for exactly [width]x[height] (shared FrameLayout). */
    fun renderFrameOverlay(frameId: String, width: Int, height: Int, frameText: String): Bitmap? = null

    /** Frame over a neutral placeholder at [aspect]; optionally outlines one part (import preview). */
    fun renderFramePreview(frameId: String, aspect: Float, maxDim: Int, frameText: String, highlightPartId: String?): Bitmap? = null

    fun framePartThumbnail(frameId: String, partId: String, frameText: String, maxDim: Int): Bitmap? = null

    fun loadAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? = null

    fun saveAdaptiveFrame(frameId: String, frame: AdaptiveFrame) {}

    fun redetectAdaptiveFrame(frameId: String, frameText: String): AdaptiveFrame? = null

    /** Immersive capture base with holes for the missing photos (see `CollageRenderer.buildCollageBase`). */
    fun buildCollageBase(
        shots: List<ByteArray>,
        mode: CaptureMode,
        maxW: Int,
        maxH: Int,
        mirror: Boolean,
        frameId: String,
        frameText: String,
        config: CollageConfig
    ): CollagePreviewResult? = null
}
