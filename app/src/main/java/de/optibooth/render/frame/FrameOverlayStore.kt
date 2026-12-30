package de.optibooth.render.frame

import android.graphics.Bitmap
import android.net.Uri
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollagePreviewResult
import de.optibooth.settings.CaptureMode
import java.io.File

data class FrameOption(
    val id: String,
    val label: String,
    val file: File?,
    /** False: made for one kind of event, see [BundledFrames.Entry]. */
    val inRandom: Boolean = true
)

/**
 * Abstraction for frame/overlay listing and custom overlay management,
 * decoupling LocalPhotoServer from Android Context / Bitmap internals.
 */
interface FrameOverlayStore {
    fun listFrames(): List<FrameOption>
    fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption?
    fun deleteCustomOverlay(frameId: String)
}

interface FramePreviewStore : FrameOverlayStore {
    fun getFrameBitmap(frameId: String, maxDim: Int = 1280, frameText: String): Bitmap?
    /** Mini thumbnail of a collage template rendered with placeholder photos (real renderer). */
    fun buildTemplatePreview(mode: CaptureMode, footerText: String, maxW: Int = 360, maxH: Int = 270, mosaicGrid: Int = 3): Bitmap

    /** The same with [photo] in every slot. */
    fun buildTemplatePreview(mode: CaptureMode, footerText: String, maxW: Int, maxH: Int, mosaicGrid: Int, photo: Bitmap): Bitmap =
        buildTemplatePreview(mode, footerText, maxW, maxH, mosaicGrid)
    fun importCustomOverlay(uri: Uri): FrameOption?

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
