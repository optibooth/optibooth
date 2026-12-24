package de.optibooth.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What may end the event if the operator does not act. [wire] is the name in the web remote. */
enum class CameraWarning(val wire: String) {
    BATTERY_LOW("battery_low"),
    OVERHEATING("overheating"),

    /** The camera keeps its photos to itself, so none arrives here. */
    NOT_SENT("not_sent"),
    MOVIE_MODE("movie_mode"),
    NO_CARD("no_card"),
    CARD_FULL("card_full"),
    CARD_ERROR("card_error")
}

/** State of the camera body as far as it tells; null = it does not. */
data class CameraHealth(
    val batteryPercent: Int? = null,
    val overheating: Boolean = false,
    /** Photos also (or only) go to the memory card. */
    val savesToCard: Boolean = false,
    /** Photos reach this device. */
    val sendsPhotos: Boolean = true,
    /** The mode dial is on movie: the shutter does nothing. */
    val movieMode: Boolean = false,
    /** Only of interest with [savesToCard]. */
    val card: Card? = null,
    val photosLeftOnCard: Int? = null
) {
    enum class Card { READY, MISSING, ERROR }

    /** Most urgent first. */
    val warnings: List<CameraWarning> get() = buildList {
        if (movieMode) add(CameraWarning.MOVIE_MODE)
        if (!sendsPhotos) add(CameraWarning.NOT_SENT)
        if (overheating) add(CameraWarning.OVERHEATING)
        if (batteryPercent != null && batteryPercent <= LOW_BATTERY_PERCENT) add(CameraWarning.BATTERY_LOW)
        if (savesToCard) {
            when {
                card == Card.MISSING -> add(CameraWarning.NO_CARD)
                card == Card.ERROR -> add(CameraWarning.CARD_ERROR)
                card == Card.READY && photosLeftOnCard == 0 -> add(CameraWarning.CARD_FULL)
            }
        }
    }

    companion object {
        const val LOW_BATTERY_PERCENT = 20

        /** Of a camera that does not tell, or of none. */
        val UNKNOWN = CameraHealth()
    }
}

internal val NO_CAMERA_HEALTH: StateFlow<CameraHealth> = MutableStateFlow(CameraHealth.UNKNOWN)
