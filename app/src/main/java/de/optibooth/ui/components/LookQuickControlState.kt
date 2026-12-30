package de.optibooth.ui.components

import androidx.annotation.StringRes
import de.optibooth.camera.CameraLooks
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CameraLook
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.SkinSmoothing

/**
 * Pure logic for the "Look" quick-control (look and frame; the template has its own pill above the shutter). Keeps the Compose layer free of
 * conditionals so the behaviour can be unit tested without Android.
 */
internal object LookQuickControlState {

    const val RANDOM_FRAME_ID = "random"
    const val NO_FRAME_ID = "none"

    data class PillSummary(
        @param:StringRes val lookLabel: Int?,
        val frameLabel: String?,
        val hasActiveCustomisation: Boolean
    )

    /** [randomLabel]: display name of the "random frame" pseudo option (string resource). */
    fun pillSummary(
        settings: OptiboothSettings,
        availableFrames: List<FrameOption>,
        randomLabel: String,
        cameraLooks: CameraLooks = CameraLooks.NONE
    ): PillSummary {
        val lookLabel = settings.photoLook.takeIf { it != PhotoLook.NONE }?.labelRes ?: activeCameraLook(settings, cameraLooks)?.labelRes
        val skinActive = cameraLooks.skin.isNotEmpty() && (settings.skinSmoothing ?: SkinSmoothing.OFF) != SkinSmoothing.OFF
        val shownFrame = FrameChoice.shown(settings)
        val frameLabel = when (shownFrame) {
            NO_FRAME_ID, "" -> null
            RANDOM_FRAME_ID -> randomLabel
            else -> availableFrames.firstOrNull { it.id == shownFrame }?.label
        }
        val frameSelected = shownFrame.isNotEmpty() && shownFrame != NO_FRAME_ID
        val hasActive = lookLabel != null || skinActive || frameSelected
        return PillSummary(
            lookLabel = lookLabel,
            frameLabel = frameLabel,
            hasActiveCustomisation = hasActive
        )
    }

    /**
     * Frames that should appear inside the quick-control (preserve input order): those that suit the
     * event, and the chosen one. [noneLabel] and
     * [randomLabel] name the pseudo options when the frame list doesn't provide them.
     */
    fun quickControlFrames(
        available: List<FrameOption>,
        settings: OptiboothSettings,
        noneLabel: String,
        randomLabel: String
    ): List<FrameOption> {
        if (available.isEmpty()) {
            return listOf(
                FrameOption(NO_FRAME_ID, noneLabel, null),
                FrameOption(RANDOM_FRAME_ID, randomLabel, null)
            )
        }
        val seen = mutableSetOf<String>()
        val ordered = buildList {
            available.firstOrNull { it.id == NO_FRAME_ID }?.let {
                add(it); seen += NO_FRAME_ID
            } ?: add(FrameOption(NO_FRAME_ID, noneLabel, null)).also { seen += NO_FRAME_ID }
            available.firstOrNull { it.id == RANDOM_FRAME_ID }?.let {
                add(it); seen += RANDOM_FRAME_ID
            } ?: add(FrameOption(RANDOM_FRAME_ID, randomLabel, null)).also { seen += RANDOM_FRAME_ID }
            available.forEach {
                if ((it.suits(settings.occasion) || it.id == settings.selectedFrameId) && seen.add(it.id)) add(it)
            }
        }
        return ordered
    }

    /**
     * Widest pill that still ends left of the shutter, which is centered on the screen.
     * [available]: width right of the pill's own start edge, [start]: distance of that edge from the
     * screen, [clearance]: half the shutter plus gap. All in pixels.
     */
    fun pillMaxWidth(available: Int, start: Int, clearance: Int): Int =
        ((available + start) / 2 - start - clearance).coerceIn(0, available)

    /** The look the connected camera develops; null for its standard. */
    fun activeCameraLook(settings: OptiboothSettings, cameraLooks: CameraLooks): CameraLook? =
        settings.cameraLook?.takeIf { it != CameraLook.STANDARD && it in cameraLooks.looks }

    /** Looks of the camera next to those of the app; its standard is the app's "none". */
    fun cameraLookChoices(cameraLooks: CameraLooks): List<CameraLook> = cameraLooks.looks - CameraLook.STANDARD

    /** There is one look at a time: one of the app ends the one of the camera, and the other way round. */
    fun withPhotoLook(settings: OptiboothSettings, look: PhotoLook): OptiboothSettings =
        settings.copy(photoLook = look, cameraLook = settings.cameraLook?.let { CameraLook.STANDARD })

    fun withCameraLook(settings: OptiboothSettings, look: CameraLook): OptiboothSettings =
        settings.copy(photoLook = PhotoLook.NONE, cameraLook = look)

    fun resetSettings(settings: OptiboothSettings): OptiboothSettings = withPhotoLook(settings, PhotoLook.NONE).copy(
        skinSmoothing = settings.skinSmoothing?.let { SkinSmoothing.OFF },
        selectedFrameId = NO_FRAME_ID,
        frameColor = null
    )
}
