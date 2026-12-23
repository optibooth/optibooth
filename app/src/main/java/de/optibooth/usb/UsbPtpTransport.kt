package de.optibooth.usb

import android.hardware.usb.UsbEndpoint
import de.optibooth.ptp.PtpTransport

/** [PtpTransport] over the claimed USB interface of a real camera. */
class UsbPtpTransport(private val endpoints: UsbCameraConnection.Endpoints) : PtpTransport {
    override fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int =
        endpoints.connection.bulkTransfer(endpoints.bulkIn, buffer, length, timeoutMs)

    override fun bulkOut(buffer: ByteArray, length: Int, timeoutMs: Int): Int =
        endpoints.connection.bulkTransfer(endpoints.bulkOut, buffer, length, timeoutMs)

    override fun interruptIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
        val ep = endpoints.interruptIn ?: return -1
        return endpoints.connection.bulkTransfer(ep, buffer, length, timeoutMs)
    }

    override val interruptPacketSize: Int
        get() = endpoints.interruptIn?.maxPacketSize ?: 0

    override fun deviceReset(): Int = endpoints.connection.controlTransfer(
        0x21, // Class | Interface | Host-to-Device
        0x66, // PTP Device Reset
        0,
        endpoints.usbInterface.id,
        null,
        0,
        CONTROL_TIMEOUT_MS
    )

    override fun clearHalt(): Boolean {
        val cleared = listOfNotNull(endpoints.bulkOut, endpoints.bulkIn, endpoints.interruptIn).map { ep ->
            endpoints.connection.controlTransfer(
                0x02, // Standard | Endpoint | Host-to-Device
                0x01, // CLEAR_FEATURE
                0, // ENDPOINT_HALT
                ep.address,
                null,
                0,
                CONTROL_TIMEOUT_MS
            ) >= 0
        }
        // SET_INTERFACE makes the host controller forget its side of the halt and the old toggles.
        val hostReset = endpoints.connection.setInterface(endpoints.usbInterface)
        return hostReset && cleared.all { it }
    }

    override fun deviceStatus(): Int {
        val buf = ByteArray(32)
        val n = endpoints.connection.controlTransfer(
            0xA1, // Class | Interface | Device-to-Host
            0x67, // PTP Get Device Status: uint16 length, uint16 code, parameters
            0,
            endpoints.usbInterface.id,
            buf,
            buf.size,
            CONTROL_TIMEOUT_MS
        )
        if (n < 4) return -1
        return (buf[2].toInt() and 0xFF) or ((buf[3].toInt() and 0xFF) shl 8)
    }

    override fun describePipes(): String = "haltedOut=${isHalted(endpoints.bulkOut)} haltedIn=${isHalted(endpoints.bulkIn)}"

    /** Standard GET_STATUS of an endpoint; null if the device does not answer. */
    private fun isHalted(ep: UsbEndpoint): Boolean? {
        val buf = ByteArray(2)
        val n = endpoints.connection.controlTransfer(0x82, 0x00, 0, ep.address, buf, buf.size, CONTROL_TIMEOUT_MS)
        return if (n < 1) null else buf[0].toInt() and 1 == 1
    }

    private companion object {
        const val CONTROL_TIMEOUT_MS = 1000
    }
}
