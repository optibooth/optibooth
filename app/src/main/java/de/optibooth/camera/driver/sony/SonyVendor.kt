package de.optibooth.camera.driver.sony

import de.optibooth.R
import de.optibooth.camera.driver.BodyMemory
import de.optibooth.camera.driver.CameraDriver
import de.optibooth.camera.driver.CameraVendor
import de.optibooth.ptp.PtpSession

/** What differs between Sony bodies beyond what they report themselves (see [SonyPtp.protocolVersion]). */
data class SonyProfile(
    val afTimeoutMs: Long = 1_500,
    val shutterHoldMs: Long = 120
)

/** Sony Alpha in "PC Remote" mode. */
object SonyVendor : CameraVendor<SonyProfile>(
    name = "sony",
    usbVendorIds = setOf(0x054C),
    defaults = SonyProfile(),
    models = listOf(
        Model("ILCE-7M4", SonyProfile(), tested = true),
        Model("ILCE-6000", SonyProfile(), tested = true) // no live view over USB
    ),
    usbModeHintRes = R.string.booth_usb_wrong_mode_hint
) {
    override fun createDriver(ptp: PtpSession, profile: SonyProfile, model: String, memory: BodyMemory): CameraDriver =
        SonyDriver(ptp, profile, memory, model)
}
