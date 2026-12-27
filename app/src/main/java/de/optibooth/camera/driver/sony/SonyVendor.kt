package de.optibooth.camera.driver.sony

import de.optibooth.R
import de.optibooth.camera.driver.BodyMemory
import de.optibooth.camera.driver.CameraDriver
import de.optibooth.camera.driver.CameraVendor
import de.optibooth.ptp.PtpSession

/** Sony Alpha in "PC Remote" mode. A model that deviates from [SonyProfiles.ALL] gets its own list of profiles. */
object SonyVendor : CameraVendor<List<SonyProfile>>(
    name = "sony",
    usbVendorIds = setOf(0x054C),
    defaults = SonyProfiles.ALL,
    models = listOf(
        Model("ILCE-7M4", SonyProfiles.ALL, tested = true),
        Model("ILCE-6000", SonyProfiles.ALL, tested = true) // no live view over USB
    ),
    usbModeHintRes = R.string.booth_usb_wrong_mode_hint
) {
    override fun createDriver(ptp: PtpSession, profile: List<SonyProfile>, model: String, memory: BodyMemory): CameraDriver =
        SonyDriver(ptp, profile, memory, model)
}
