package de.optibooth.camera.driver.sony

import de.optibooth.camera.CameraHealth

/** Reads [CameraHealth] from the device properties (pure). Value meanings: SonyCodes.tsv. */
internal object SonyHealth {
    const val PROP_BATTERY_PERCENT = 0xD218 // -1 = unknown
    const val PROP_OVERHEATING = 0xD251 // 0 = no, 1 = soon, 2 = the body is about to switch off
    const val PROP_SAVE_DESTINATION = 0xD222
    const val PROP_SLOT1_STATUS = 0xD248
    const val PROP_SLOT1_PHOTOS_LEFT = 0xD249
    const val PROP_SLOT2_STATUS = 0xD256
    const val PROP_SLOT2_PHOTOS_LEFT = 0xD257

    /** Low word of the mode dial: 0x8050-0x8054 = movie, 0x8059-0x805D = slow and quick motion. */
    private val MOVIE_MODES = 0x8050L..0x805FL
    private const val SAVE_TO_HOST = 1L
    private const val SAVE_TO_CARD = 16L
    private const val SAVE_TO_BOTH = 17L

    private class Slot(val card: CameraHealth.Card?, val photosLeft: Int?)

    fun toHealth(props: Map<Int, SonyDeviceProp>): CameraHealth {
        val destination = props[PROP_SAVE_DESTINATION]?.current
        val slot = listOfNotNull(
            slot(props, PROP_SLOT1_STATUS, PROP_SLOT1_PHOTOS_LEFT),
            slot(props, PROP_SLOT2_STATUS, PROP_SLOT2_PHOTOS_LEFT)
        ).let { slots -> slots.firstOrNull { it.card == CameraHealth.Card.READY && it.photosLeft != 0 } ?: slots.firstOrNull() }
        return CameraHealth(
            batteryPercent = props[PROP_BATTERY_PERCENT]?.current?.toInt()?.takeIf { it in 0..100 },
            overheating = (props[PROP_OVERHEATING]?.current ?: 0) > 0,
            savesToCard = destination == SAVE_TO_CARD || destination == SAVE_TO_BOTH,
            sendsPhotos = destination == null || destination == SAVE_TO_HOST || destination == SAVE_TO_BOTH,
            movieMode = (props[SonyExposure.PROP_EXPOSURE_MODE]?.current ?: 0) and 0xFFFF in MOVIE_MODES,
            card = slot?.card,
            photosLeftOnCard = slot?.photosLeft
        )
    }

    /** A slot marked "not available" still sends a value (1 = OK), which means nothing. */
    private fun slot(props: Map<Int, SonyDeviceProp>, statusCode: Int, leftCode: Int): Slot? {
        val status = props[statusCode]?.takeIf { it.isEnabled != 0 } ?: return null
        val card = when (status.current) {
            1L -> CameraHealth.Card.READY
            2L -> CameraHealth.Card.MISSING
            3L, 5L, 7L, 8L, 9L -> CameraHealth.Card.ERROR
            else -> null // 4, 6: being read right now
        }
        return Slot(card, props[leftCode]?.takeIf { it.isEnabled != 0 }?.current?.toInt())
    }
}
