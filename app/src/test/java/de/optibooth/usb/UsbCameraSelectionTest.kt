package de.optibooth.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsbCameraSelectionTest {
    private data class Device(val name: String, val vendorId: Int, val hasPtp: Boolean, val rejected: Boolean = false)

    private val sony = Device("sony", 0x054C, hasPtp = true)
    private val sonyStorage = Device("sony in mass-storage mode", 0x054C, hasPtp = false)
    private val other = Device("unknown PTP camera", 0x1234, hasPtp = true)
    private val hub = Device("hub", 0x343C, hasPtp = false)
    private val webcam = Device("webcam", 0x6820, hasPtp = false)

    private fun pick(vararg devices: Device) =
        UsbCameraSelection(setOf(0x054C)).pick(devices.toList()) { UsbCameraSelection.Candidate(it.vendorId, it.hasPtp, it.rejected) }

    @Test
    fun hubsAndWebcamsAreNotCameras() = assertNull(pick(hub, webcam))

    @Test
    fun anUnknownPtpCameraIsAccepted() = assertEquals(other, pick(hub, other))

    @Test
    fun aKnownVendorWinsOverAnUnknownPtpDevice() = assertEquals(sony, pick(hub, other, sonyStorage, sony))

    @Test
    fun aWorkingCameraWinsOverAKnownVendorInTheWrongMode() = assertEquals(other, pick(sonyStorage, other))

    @Test
    fun aKnownVendorInTheWrongModeIsStillReported() = assertEquals(sonyStorage, pick(hub, sonyStorage))

    @Test
    fun aRejectedPhoneMakesRoomForTheRealCamera() {
        val phone = Device("phone", 0x18D1, hasPtp = true, rejected = true)
        assertEquals(other, pick(phone, other))
        assertNull("a phone alone is no camera", pick(phone))
    }

    @Test
    fun aRejectedCameraOfAKnownVendorKeepsItsUsbModeHint() =
        assertEquals(sony.copy(rejected = true), pick(hub, sony.copy(rejected = true)))
}
