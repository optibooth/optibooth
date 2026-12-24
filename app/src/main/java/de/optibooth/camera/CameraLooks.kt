package de.optibooth.camera

import de.optibooth.settings.CameraLook
import de.optibooth.settings.SkinSmoothing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the camera itself can do to the picture, in UI order; empty if it offers nothing. */
data class CameraLooks(val looks: List<CameraLook> = emptyList(), val skin: List<SkinSmoothing> = emptyList()) {
    companion object {
        val NONE = CameraLooks()
    }
}

internal val NO_CAMERA_LOOKS: StateFlow<CameraLooks> = MutableStateFlow(CameraLooks.NONE)
