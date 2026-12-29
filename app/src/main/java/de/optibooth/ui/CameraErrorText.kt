package de.optibooth.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState

/** Known causes in the device language; anything else shows the technical message. */
@Composable
internal fun CameraState.Error.text(): String = when (reason) {
    CameraErrorReason.USB_PERMISSION_DENIED -> stringResource(R.string.camera_error_usb_denied)
    CameraErrorReason.USB_WRONG_MODE -> stringResource(R.string.camera_error_wrong_mode)
    CameraErrorReason.CAMERA_PERMISSION -> stringResource(R.string.devices_help_camera_permission)
    CameraErrorReason.NOT_FOUND -> stringResource(R.string.camera_error_not_found)
    CameraErrorReason.CAMERA_IN_USE -> stringResource(R.string.camera_error_in_use)
    CameraErrorReason.START_FAILED -> stringResource(R.string.camera_error_start_failed)
    CameraErrorReason.GENERIC -> message
}
