package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusProblem

/**
 * All that differs between Sony bodies, as plain data. The other files of this package are the
 * building blocks; they never ask for a model or a protocol version, only for what is set here.
 * A body that behaves like none of the profiles gets a `copy(...)` with other values. Only behaviour
 * no block has yet is new code: a further case of [PhotoSignal] or [ShutterHold], or a new block.
 */
data class SonyProfile(
    /** The profile is for bodies that report this protocol version or a later one. */
    val fromProtocol: Int,
    /** Choices of a property are sent twice: selectable right now, then all the body knows. */
    val twoEnumLists: Boolean,
    /** The body must not be sent buttons and properties it does not list. */
    val onlyListed: Boolean,
    /** Live view exists only if the body announces this property; null = it always does. */
    val liveViewIfAnnounced: Int?,
    /** Live-view images carry the faces and focus areas. */
    val reportsFaces: Boolean,
    val photoSignal: PhotoSignal,
    val shutterHold: ShutterHold,
    val afTimeoutMs: Long,
    /** What the body needs to focus on faces by itself; empty = the driver leaves its focus settings alone. */
    val focusSettings: List<FocusSetting>,
    /** Drive mode for single photos, set before each one; null = leave it as it is. */
    val singleShot: PropertyValue?,
    /** The RAW next to the photo delays the next release: drop it right after the shot. */
    val dropsRawAfterShot: Boolean,
    /** null = no burst with this body. */
    val burst: BurstSettings?
) {
    init {
        require(shutterHold !is ShutterHold.UntilPhoto || photoSignal is PhotoSignal.Counter) {
            "UntilPhoto needs a body that signals its photos (PhotoSignal.Counter)"
        }
    }

    data class PropertyValue(val code: Int, val value: Long)

    /** [problem] is shown to the operator while the body stays on another value. */
    data class FocusSetting(val property: PropertyValue, val problem: FocusProblem)

    /** [driveModes]: fastest first, the first one the body offers is used. All of [settings] are required. */
    data class BurstSettings(val settings: List<PropertyValue>, val driveProperty: Int, val driveModes: List<Long>)

    /** How the driver learns that a photo waits in the body's buffer. */
    sealed interface PhotoSignal {
        /** Asking for a photo that is not there yet is harmless. */
        data object JustAsk : PhotoSignal

        /** The body stalls when asked too early: [property] has the bits of [readyMask] set once a photo waits. */
        data class Counter(val property: Int, val readyMask: Long) : PhotoSignal
    }

    /** How long the shutter button stays pressed. */
    sealed interface ShutterHold {
        data class Fixed(val ms: Long) : ShutterHold

        /** The body releases only once it has focused, and not at all if the button is let go before. */
        data class UntilPhoto(val maxMs: Long) : ShutterHold
    }
}

object SonyProfiles {
    /** ILCE-7M4 generation. */
    val PROTOCOL_300 = SonyProfile(
        fromProtocol = 300,
        twoEnumLists = true,
        onlyListed = false,
        liveViewIfAnnounced = null,
        reportsFaces = true,
        photoSignal = SonyProfile.PhotoSignal.JustAsk,
        shutterHold = SonyProfile.ShutterHold.Fixed(ms = 120),
        afTimeoutMs = 1_500,
        focusSettings = listOf(
            focusSetting(SonyPtp.PROP_FOCUS_MODE, SonyPtp.FOCUS_MODE_AF_C, FocusProblem.NOT_CONTINUOUS),
            focusSetting(SonyPtp.PROP_FOCUS_AREA, SonyPtp.FOCUS_AREA_WIDE, FocusProblem.FOCUS_AREA),
            // Left on "animal" the body ignores people; without the frame display it reports faces only once focused.
            focusSetting(SonyPtp.PROP_SUBJECT_RECOGNITION, 2, FocusProblem.FACE_RECOGNITION),
            focusSetting(SonyPtp.PROP_RECOGNITION_TARGET, 1, FocusProblem.FACE_RECOGNITION),
            focusSetting(SonyPtp.PROP_FACE_FRAME_DISPLAY, 2, FocusProblem.FACE_RECOGNITION)
        ),
        singleShot = SonyProfile.PropertyValue(SonyPtp.PROP_DRIVE_MODE, SonyPtp.DRIVE_SINGLE),
        dropsRawAfterShot = false,
        burst = SonyProfile.BurstSettings(
            settings = listOf(
                SonyProfile.PropertyValue(SonyBurst.PROP_FILE_FORMAT, 3), // JPEG only
                SonyProfile.PropertyValue(SonyBurst.PROP_IMAGE_SIZE, 3), // S
                SonyProfile.PropertyValue(SonyHealth.PROP_SAVE_DESTINATION, 1) // to this device only
            ),
            driveProperty = SonyPtp.PROP_DRIVE_MODE,
            driveModes = listOf(0x18010L, 0x10002L) // "Hi+", "Hi"
        )
    )

    /** ILCE-6000 generation. */
    val PROTOCOL_200 = PROTOCOL_300.copy(
        fromProtocol = 200,
        twoEnumLists = false,
        onlyListed = true,
        liveViewIfAnnounced = SonyPtp.PROP_LIVE_VIEW_STATUS, // the ILCE-6000 stalls both pipes when asked for a frame
        reportsFaces = false,
        photoSignal = SonyProfile.PhotoSignal.Counter(SonyPtp.PROP_PHOTOS_IN_RAM, readyMask = 0x8000),
        shutterHold = SonyProfile.ShutterHold.UntilPhoto(maxMs = 3_000),
        focusSettings = emptyList(),
        singleShot = null,
        dropsRawAfterShot = true,
        burst = null
    )

    /** Oldest first; the body's protocol version selects one, so unlisted models are covered too. */
    val ALL = listOf(PROTOCOL_200, PROTOCOL_300)

    private fun focusSetting(code: Int, value: Long, problem: FocusProblem) =
        SonyProfile.FocusSetting(SonyProfile.PropertyValue(code, value), problem)
}

/** Profile for a body that reports [version]; one older than all of them gets the oldest. */
internal fun List<SonyProfile>.forProtocol(version: Int): SonyProfile = lastOrNull { it.fromProtocol <= version } ?: first()
