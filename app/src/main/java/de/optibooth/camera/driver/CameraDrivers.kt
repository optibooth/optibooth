package de.optibooth.camera.driver

import de.optibooth.core.Log
import androidx.annotation.StringRes
import de.optibooth.camera.CameraSupport
import de.optibooth.camera.driver.generic.GenericPtpDriver
import de.optibooth.camera.driver.sony.SonyVendor
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpResponseException
import de.optibooth.ptp.PtpSession

/** The body answers PTP but offers no way to release the shutter (phone, card reader, MTP mode). */
class CameraNotControllableException(message: String) : IllegalStateException(message)

/** Finds the driver for a connected body: model profile → vendor defaults → standard PTP. */
class CameraDrivers(
    private val vendors: List<CameraVendor<*>> = VENDORS,
    private val memory: BodyMemory = BodyMemory.InMemory()
) {

    companion object {
        private const val TAG = LogTags.APP

        /** All vendor plugins. */
        val VENDORS: List<CameraVendor<*>> = listOf(SonyVendor)
    }

    /** An opened driver and how it was found. */
    class Active(val driver: CameraDriver, val name: String, val support: CameraSupport)

    val usbVendorIds: Set<Int> = vendors.flatMapTo(HashSet()) { it.usbVendorIds }

    @StringRes
    fun usbModeHintRes(usbVendorId: Int?): Int? = vendorOf(usbVendorId)?.usbModeHintRes

    private fun vendorOf(usbVendorId: Int?) = vendors.firstOrNull { usbVendorId in it.usbVendorIds }

    /** Drivers to try, best match first. */
    internal fun candidates(usbVendorId: Int, info: PtpSession.DeviceInfo): List<DriverCandidate> = listOfNotNull(
        vendorOf(usbVendorId)?.candidate(info, memory),
        DriverCandidate("generic", CameraSupport.GENERIC) { ptp -> GenericPtpDriver(ptp, info) }
    )

    /**
     * Opens the best driver the body accepts. Falls through to the next one only if the body does
     * not know the vendor's operations at all; any other failure (busy, still starting) is
     * temporary and must not downgrade a good camera.
     */
    fun open(usbVendorId: Int, info: PtpSession.DeviceInfo, ptp: PtpSession): Active {
        val candidates = candidates(usbVendorId, info)
        for ((index, candidate) in candidates.withIndex()) {
            val driver = candidate.create(ptp)
            try {
                driver.open()
                return Active(driver, candidate.name, candidate.support)
            } catch (e: PtpResponseException) {
                if (e.code != PtpSession.RC_OPERATION_NOT_SUPPORTED || index == candidates.lastIndex) throw e
                Log.w(TAG, "CAM_DRIVER_FALLBACK from=${candidate.name}: ${e.message}")
            }
        }
        error("no driver candidate") // the generic driver is always last
    }
}
