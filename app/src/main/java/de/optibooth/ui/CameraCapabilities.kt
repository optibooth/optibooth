package de.optibooth.ui

import de.optibooth.settings.PhotoQuality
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
 * single photo, the quality one that is [offered][photoQualities]. The stored choice stays and is
 * back with the next camera that can serve it.
 */
internal fun OptiboothSettings.servedBy(traits: CameraTraits): OptiboothSettings {
    val mode = captureMode.takeIf { it.isAvailable(traits.hasLiveView) } ?: CaptureMode.SINGLE
    val quality = photoQuality.takeIf { it in traits.photoQualities } ?: PhotoQuality.MEDIUM
    return if (mode == captureMode && quality == photoQuality) this else copy(captureMode = mode, photoQuality = quality)
}

/** Low quality saves the time a photo takes over USB; with a built-in camera it would only cost sharpness. */
internal val CameraTraits.photoQualities: List<PhotoQuality>
    get() = if (isBuiltIn) PhotoQuality.entries - PhotoQuality.LOW else PhotoQuality.entries

/** What to change on the camera; null = nothing the operator could do there. */
@StringRes
internal fun CameraState.Error.operatorHint(): Int? =
    hintRes ?: R.string.booth_usb_mode_hint.takeIf { reason == CameraErrorReason.USB_WRONG_MODE }
