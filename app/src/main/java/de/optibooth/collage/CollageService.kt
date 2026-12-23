package de.optibooth.collage

import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.CollageSlotData
import java.io.File

/** Backend of the collage editor: clean sources, saved sessions, previews and saving. */
interface CollageService {
    fun loadCollageSession(photoFile: File): CollageEditorSnapshot?
    fun resolveCleanSource(galleryFile: File): ResolvedSource
    fun listSourcePhotos(): List<File>

    /** [slotFrames]: fixed frame per slot (same order as [slots]). */
    fun buildCollageEditorPreview(
        slots: List<CollageSlotData?>,
        slotFrames: List<String>,
        config: CollageEditorConfig,
        maxW: Int = 960,
        maxH: Int = 720
    ): CollagePreviewResult

    fun saveEditedCollage(
        slots: List<CollageSlotData?>,
        slotStates: List<CollageSlotState>,
        config: CollageEditorConfig,
        overwriteFile: File? = null
    ): Result<File>
}
