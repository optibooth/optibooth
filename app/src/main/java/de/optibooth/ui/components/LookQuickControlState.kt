package de.optibooth.ui.components

import androidx.annotation.StringRes
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.OptiboothSettings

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
        randomLabel: String
    ): PillSummary {
        val lookLabel = settings.photoLook.takeIf { it != PhotoLook.NONE }?.labelRes
        val frameLabel = when (settings.selectedFrameId) {
            NO_FRAME_ID, "" -> null
            RANDOM_FRAME_ID -> randomLabel
            else -> availableFrames.firstOrNull { it.id == settings.selectedFrameId }?.label
        }
        val frameSelected = settings.selectedFrameId.isNotEmpty() &&
            settings.selectedFrameId != NO_FRAME_ID
        val hasActive = lookLabel != null || frameSelected
        return PillSummary(
            lookLabel = lookLabel,
            frameLabel = frameLabel,
            hasActiveCustomisation = hasActive
        )
    }

    /**
     * Frames that should appear inside the quick-control (preserve input order). [noneLabel] and
     * [randomLabel] name the pseudo options when the frame list doesn't provide them.
     */
    fun quickControlFrames(
        available: List<FrameOption>,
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
                if (seen.add(it.id)) add(it)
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

    fun resetSettings(settings: OptiboothSettings): OptiboothSettings = settings.copy(
        photoLook = PhotoLook.NONE,
        selectedFrameId = NO_FRAME_ID
    )
}
