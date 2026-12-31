package de.optibooth.collage

import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.CollageShot
import de.optibooth.render.CollageSlotData
import android.graphics.Bitmap
import de.optibooth.settings.CollageLook
import java.io.File

/** Backend of the collage editor: clean sources, saved sessions, previews and saving. */
interface CollageService {
    fun loadCollageSession(photoFile: File): CollageEditorSnapshot?
    fun resolveCleanSource(galleryFile: File): ResolvedSource
    fun listSourcePhotos(): List<File>

    /** The photos in the collage [photoFile] and where they are on it; empty for a single photo or if they are not known. */
    fun shotsOf(photoFile: File): List<CollageShot> = emptyList()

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

    /** The saved collage [photoFile] in another [look], for the screen. Null if its photos are gone. */
    fun previewInLook(photoFile: File, look: CollageLook, maxPx: Int): Bitmap?

    /** Renders [photoFile] again from its photos in another [look] and replaces it. */
    fun saveInLook(photoFile: File, look: CollageLook): Result<File>
}
