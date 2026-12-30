package de.optibooth.collage

import de.optibooth.settings.isSingleFrame

import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.render.MOSAIC_COLUMNS
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import de.optibooth.render.CollageConfig
import de.optibooth.render.FrameAssignment
import de.optibooth.render.OverlayRenderer
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.OptiboothSettings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDate

data class CollageSlotState(
    val index: Int,
    val file: File? = null,
    val mirrored: Boolean = false,
    /** Fixed frame of this slot ("none" = no frame); travels with the photo on swap/shuffle. */
    val frameId: String = "none"
)

data class CollageEditorConfig(
    val mode: CaptureMode = CaptureMode.POLAROID_FAN_3,
    /** Frame for slots that get added later (template change); each slot owns its own frame. */
    val frameId: String = "none",
    val frameText: String = OverlayRenderer.DEFAULT_FRAME_TEXT,
    val showFooter: Boolean = true,
    val framesOnCollages: Boolean = true,
    val look: CollageLook = CollageLook(),
    val photoLook: PhotoLook = PhotoLook.NONE,
    val smartCropEnabled: Boolean = false,
    val quality: PhotoQuality = PhotoQuality.MEDIUM,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val maxFileSizeBytes: Int = 0,
    /** Tiles across a mosaic; other templates ignore it. */
    val mosaicColumns: Int = MOSAIC_COLUMNS,
    /** Day of the photos, printed under the title; null = today. */
    val date: LocalDate? = null
) {
    val photoCount: Int get() = mode.photoCount

    /** Renderer config; [slotFrames] = fixed frame per slot (no random assignment in the editor). */
    fun toCollageConfig(slotFrames: List<String>): CollageConfig = CollageConfig(
        showFooter = showFooter,
        framesOnCollages = framesOnCollages,
        look = look,
        footerText = frameText,
        outputFormat = outputFormat,
        maxFileSizeBytes = maxFileSizeBytes,
        smartCropEnabled = smartCropEnabled,
        photoLook = photoLook,
        shotFrames = slotFrames,
        date = date,
        mosaicColumns = mosaicColumns
    )

    companion object {
        fun fromSettings(settings: OptiboothSettings, forceMultiMode: Boolean = true): CollageEditorConfig {
            val initialMode = if (forceMultiMode && settings.captureMode.isSingleFrame) {
                CaptureMode.POLAROID_FAN_3
            } else {
                settings.captureMode
            }
            return CollageEditorConfig(
                mode = initialMode,
                // random picks happen only while capturing; the editor starts from a fixed frame
                frameId = FrameAssignment.fixed(settings.selectedFrameId),
                frameText = settings.frameText,
                showFooter = settings.collageShowFooter,
                framesOnCollages = settings.framesOnCollages,
                look = settings.collageLook,
                photoLook = settings.photoLook,
                smartCropEnabled = settings.smartCropEnabled,
                quality = settings.photoQuality,
                outputFormat = settings.outputFormat,
                maxFileSizeBytes = settings.maxFileSizePreset.maxBytes
            )
        }
    }
}

@Serializable
data class PhotoRecipeSlot(
    val sourceId: String,
    val mirrored: Boolean = false,
    /** Slot position in the template; null in legacy recipes (= list position, no gaps). */
    val index: Int? = null
)

@Serializable
data class PhotoRecipe(
    val mode: CaptureMode,
    val frameId: String,
    val frameText: String,
    val showFooter: Boolean = true,
    val framesOnCollages: Boolean = true,
    /** Tiles across a mosaic. */
    val mosaicGrid: Int = MOSAIC_COLUMNS,
    val photoLook: PhotoLook = PhotoLook.NONE,
    /** On for recipes without the field: their collages were made with it. */
    val smartCropEnabled: Boolean = true,
    /** Legacy: random frame pool (only read for recipes without [slotFrames]). */
    val framePool: List<String> = emptyList(),
    val quality: PhotoQuality = PhotoQuality.MEDIUM,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val slots: List<PhotoRecipeSlot> = emptyList(),
    /** Number of template slots incl. empty ones (null in legacy recipes). */
    val slotCount: Int? = null,
    /** Legacy: frame-pool assignment seed (recipes without [slotFrames]; null → derived from the first photo). */
    val frameSeed: Long? = null,
    /** Unused, see [captureDate]; the name is persisted. */
    val captureYear: Int? = null,
    /** Fixed frame per template slot incl. empty ones (null in legacy recipes → derived from pool + seed). */
    val slotFrames: List<String>? = null,
    val collageStyle: CollageStyle = CollageStyle.MAGAZINE,
    val occasion: Occasion = Occasion.PARTY,
    /** ISO day of the photos; null in recipes of older versions. */
    val captureDate: String? = null,
    val collageColor: CollageColor? = null
)

data class ResolvedSource(
    val file: File,
    val mirrored: Boolean = false
)

data class CollageEditorSnapshot(
    val config: CollageEditorConfig,
    val slots: ImmutableList<CollageSlotState> = persistentListOf()
)
