package de.optibooth.camera

import androidx.camera.core.CameraState as CameraXState

/** How the live view of a built-in camera is made; the last plan works on every device. */
internal data class BindPlan(val onGpu: Boolean, val ultraHdr: Boolean)

/** What a problem reported by CameraX asks for. */
internal enum class CameraTrouble { NONE, IN_USE, SESSION_BROKEN }

/**
 * Some devices accept a plan and then deliver nothing, or give the camera to another app. Neither
 * shows when binding: the camera counts as ready only with its first picture.
 */
internal object BindRecovery {
    fun troubleOf(error: Int?): CameraTrouble = when (error) {
        CameraXState.ERROR_CAMERA_IN_USE, CameraXState.ERROR_MAX_CAMERAS_IN_USE, CameraXState.ERROR_CAMERA_DISABLED -> CameraTrouble.IN_USE
        CameraXState.ERROR_STREAM_CONFIG, CameraXState.ERROR_CAMERA_FATAL_ERROR -> CameraTrouble.SESSION_BROKEN
        // null: no problem. The others pass by themselves, CameraX opens the camera again.
        else -> CameraTrouble.NONE
    }

    /** [offered] by the device, best first, without those that [failed] since the app started. */
    fun plansToTry(offered: List<BindPlan>, failed: Set<BindPlan>): List<BindPlan> =
        offered.filter { it !in failed || it == offered.last() }

    /** Simplest plan without a picture: nothing left to try but waiting. */
    fun isLastResort(plan: BindPlan): Boolean = !plan.onGpu && !plan.ultraHdr
}
