package de.optibooth.ui

import androidx.annotation.StringRes
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.camera.CameraSupport
import de.optibooth.camera.CameraTraits
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.needsLiveView

/** [CameraState.Capturing] carries no traits, so the last known ones stay; without a camera nothing is restricted. */
internal fun CameraTraits.after(state: CameraState): CameraTraits = when (state) {
    is CameraState.Ready -> state.traits
    CameraState.Capturing -> this
    CameraState.Disconnected, CameraState.Connecting, is CameraState.Error -> CameraTraits()
}

internal val CameraTraits.isUntested: Boolean get() = support != CameraSupport.TESTED

internal fun CaptureMode.isAvailable(hasLiveView: Boolean): Boolean = hasLiveView || !needsLiveView

/**
 * Settings as the connected camera can serve them: a template that needs a live view becomes a
 * single photo. The stored choice stays and is back with the next camera that has a live view.
 */
internal fun OptiboothSettings.servedBy(traits: CameraTraits): OptiboothSettings =
    if (captureMode.isAvailable(traits.hasLiveView)) this else copy(captureMode = CaptureMode.SINGLE)

/** What to change on the camera; null = nothing the operator could do there. */
@StringRes
internal fun CameraState.Error.operatorHint(): Int? =
    hintRes ?: R.string.booth_usb_mode_hint.takeIf { reason == CameraErrorReason.USB_WRONG_MODE }
