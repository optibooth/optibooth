package de.optibooth.camera.driver

import androidx.annotation.StringRes
import de.optibooth.camera.CameraSupport
import de.optibooth.ptp.PtpSession

/**
 * Plugin for the cameras of one manufacturer: the protocol lives in a [CameraDriver], the
 * differences between models are plain data in [P]. Supporting another model of a known vendor is
 * one more [Model] entry, and only if its body deviates from [defaults].
 *
 * To add a vendor: subclass this in `camera/driver/<vendor>/` and list it in [CameraDrivers.VENDORS].
 */
abstract class CameraVendor<P : Any>(
    /** Stable short name for logs and diagnostics. */
    val name: String,
    /** USB vendor ids (`lsusb`) of this manufacturer. */
    val usbVendorIds: Set<Int>,
    private val defaults: P,
    private val models: List<Model<P>> = emptyList(),
    /** Menu path that switches the body to USB remote control. */
    @param:StringRes val usbModeHintRes: Int? = null
) {
    /**
     * @param name model as the body reports it in GetDeviceInfo, e.g. "ILCE-7M4".
     * @param tested checked on real hardware (`scripts/pad-camera-check.py`).
     */
    class Model<P>(val name: String, val profile: P, val tested: Boolean)

    protected abstract fun createDriver(ptp: PtpSession, profile: P, model: String, memory: BodyMemory): CameraDriver

    internal fun candidate(info: PtpSession.DeviceInfo, memory: BodyMemory): DriverCandidate {
        val model = models.firstOrNull { it.name.equals(info.model.trim(), ignoreCase = true) }
        return DriverCandidate(
            name = if (model != null) "$name/${model.name}" else name,
            support = if (model?.tested == true) CameraSupport.TESTED else CameraSupport.VENDOR,
            create = { ptp -> createDriver(ptp, model?.profile ?: defaults, info.model.trim(), memory) }
        )
    }
}

/** One step of the lookup model → vendor → generic. */
class DriverCandidate(
    val name: String,
    val support: CameraSupport,
    val create: (PtpSession) -> CameraDriver
)
