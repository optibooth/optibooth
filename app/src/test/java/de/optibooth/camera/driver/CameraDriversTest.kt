package de.optibooth.camera.driver

import de.optibooth.camera.CameraSupport
import de.optibooth.camera.driver.generic.GenericPtpDriver
import de.optibooth.camera.driver.sony.SonyDriver
import de.optibooth.camera.driver.sony.SonyPtp
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpResponseException
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lookup model → vendor → generic. */
class CameraDriversTest {

    private companion object {
        const val SONY = 0x054C
        const val UNKNOWN = 0x1234
        const val RC_DEVICE_BUSY = 0x2019
        val RELEASE = listOf(PtpSession.OP_INITIATE_CAPTURE)
    }

    private fun open(
        vendorId: Int,
        model: String,
        operations: List<Int> = emptyList(),
        vendorOperationsRc: Int = PtpSession.RC_OK,
        drivers: CameraDrivers = CameraDrivers()
    ): CameraDrivers.Active {
        val camera = FakePtpCamera().apply {
            responseCodeFor = { if (it.opcode >= 0x9000) vendorOperationsRc else PtpSession.RC_OK }
            dataFor = {
                when (it.opcode) {
                    PtpSession.OP_GET_DEVICE_INFO -> FakePtpCamera.deviceInfo(model, operations = operations)
                    SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo()
                    else -> null
                }
            }
        }
        val ptp = PtpSession(camera)
        return drivers.open(vendorId, ptp.getDeviceInfo(), ptp)
    }

    @Test
    fun aListedModelUsesItsProfile() {
        val active = open(SONY, "ILCE-7M4")
        assertEquals("sony/ILCE-7M4", active.name)
        assertEquals(CameraSupport.TESTED, active.support)
    }

    @Test
    fun anUnlistedModelFallsBackToItsVendor() {
        val active = open(SONY, "ILCE-9M9")
        assertTrue(active.driver is SonyDriver)
        assertEquals("an unchecked model must be marked as such", CameraSupport.VENDOR, active.support)
    }

    @Test
    fun anUnknownVendorFallsBackToStandardPtp() {
        val active = open(UNKNOWN, "X1", RELEASE)
        assertTrue(active.driver is GenericPtpDriver)
        assertEquals(CameraSupport.GENERIC, active.support)
    }

    @Test
    fun aBodyWithoutTheVendorProtocolFallsBackToStandardPtp() {
        val active = open(SONY, "DSC-OLD", RELEASE, vendorOperationsRc = PtpSession.RC_OPERATION_NOT_SUPPORTED)
        assertEquals(CameraSupport.GENERIC, active.support)
    }

    @Test
    fun aBusyBodyIsRetriedInsteadOfDowngraded() {
        // Still starting up: falling back would lose live view and AF for the whole session.
        assertThrows(PtpResponseException::class.java) {
            open(SONY, "ILCE-7M4", RELEASE, vendorOperationsRc = RC_DEVICE_BUSY)
        }
    }

    @Test
    fun aDeviceWithoutRemoteReleaseIsRejected() {
        assertThrows(CameraNotControllableException::class.java) { open(UNKNOWN, "Phone") }
    }

    @Test
    fun aNewModelIsOneDataEntry() {
        data class Profile(val delay: Int)

        class FakeDriver(val profile: Profile) : CameraDriver {
            override val hasLiveView = true
            override val hasRemoteFocus = true
            override fun open() = Unit
            override fun capture(request: ShotRequest) = byteArrayOf()
        }

        val vendor = object : CameraVendor<Profile>(
            "acme", setOf(UNKNOWN), Profile(1), listOf(Model("X1", Profile(2), tested = true), Model("X2", Profile(3), tested = false))
        ) {
            override fun createDriver(ptp: PtpSession, profile: Profile, model: String, memory: BodyMemory) = FakeDriver(profile)
        }
        val drivers = CameraDrivers(listOf(vendor))
        fun profileOf(model: String) = open(UNKNOWN, model, drivers = drivers).let { (it.driver as FakeDriver).profile.delay to it.support }

        assertEquals(2 to CameraSupport.TESTED, profileOf("X1"))
        assertEquals("a profile alone is no hardware check", 3 to CameraSupport.VENDOR, profileOf("X2"))
        assertEquals(1 to CameraSupport.VENDOR, profileOf("X3"))
    }

    @Test
    fun vendorsDoNotClaimTheSameUsbIdOrName() {
        val ids = CameraDrivers.VENDORS.flatMap { it.usbVendorIds }
        assertEquals("two plugins claim one USB vendor id: only the first would ever be used", ids.size, ids.toSet().size)
        val names = CameraDrivers.VENDORS.map { it.name }
        assertEquals("plugin names must be unique (logs, diagnostics)", names.size, names.toSet().size)
    }
}
