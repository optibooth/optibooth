package de.optibooth.camera.driver.sony

import androidx.annotation.StringRes
import de.optibooth.R
import de.optibooth.camera.CameraWarning
import de.optibooth.core.LocalizedException

/**
 * Why a body takes no photo. It accepts the shutter button in any case and just does nothing; its
 * own answer (0x920B) is refused by the ILCE-7M4, so the reason is read from its state.
 */
internal object SonyTrouble {
    const val PROP_OPERATING_MODE = 0xD0BC
    private const val MODE_PLAYBACK = 2L
    const val PROP_CAMERA_ERROR = 0xD1BB
    const val PROP_SYSTEM_ERROR = 0xD1BC
    private const val ERROR = 2L

    private class Reason(@param:StringRes val textRes: Int, val log: String)

    /** Certain before the release: waiting for a photo would be in vain. */
    fun blocking(props: Map<Int, SonyDeviceProp>): LocalizedException? =
        SonyHealth.toHealth(props).warnings.firstNotNullOfOrNull { warning ->
            when (warning) {
                CameraWarning.MOVIE_MODE -> Reason(R.string.capture_error_movie_mode, "movie mode")
                CameraWarning.NOT_SENT -> Reason(R.string.capture_error_card_only, "saves to the card only")
                else -> null
            }
        }?.toException()

    /** The likely reason after a photo did not come; null if the state shows none. */
    fun explain(props: Map<Int, SonyDeviceProp>, focused: Boolean?): LocalizedException? {
        blocking(props)?.let { return it }
        val warnings = SonyHealth.toHealth(props).warnings
        return when {
            props[PROP_OPERATING_MODE]?.current == MODE_PLAYBACK -> Reason(R.string.capture_error_playback, "playback mode")
            CameraWarning.NO_CARD in warnings -> Reason(R.string.capture_error_no_card, "no card")
            CameraWarning.CARD_ERROR in warnings -> Reason(R.string.capture_error_card, "card error")
            CameraWarning.CARD_FULL in warnings -> Reason(R.string.capture_error_card_full, "card full")
            CameraWarning.OVERHEATING in warnings -> Reason(R.string.capture_error_hot, "overheating")
            props[PROP_CAMERA_ERROR]?.current == ERROR || props[PROP_SYSTEM_ERROR]?.current == ERROR ->
                Reason(R.string.capture_error_camera_message, "camera reports an error")
            focused == false -> Reason(R.string.capture_error_no_focus, "no focus")
            else -> null
        }?.toException()
    }

    private fun Reason.toException() = LocalizedException(textRes, "camera refused the photo: $log")
}
