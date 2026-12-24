package de.optibooth.camera.driver.sony

import de.optibooth.camera.driver.ShotRequest
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Protocol 300 bodies queue every photo in their buffer, including those taken on the body itself. */
class SonyStaleObjectsTest {

    private fun jpeg(id: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), id.toByte(), 0xFF.toByte(), 0xD9.toByte())

    private val buffer = ArrayDeque((1..6).map(::jpeg))

    private val camera = FakePtpCamera().apply {
        dataFor = { cmd ->
            when (cmd.opcode) {
                SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo(300)
                PtpSession.OP_GET_OBJECT_INFO -> ByteBuffer.allocate(53).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(1).putShort(PtpSession.FORMAT_EXIF_JPEG.toShort()).putShort(0).putInt(buffer.firstOrNull()?.size ?: 0).array()
                PtpSession.OP_GET_OBJECT -> buffer.removeFirst()
                SonyPtp.OP_SDIO_CONTROL_DEVICE -> {
                    if (cmd.params.first() == SonyPtp.CTRL_SHUTTER_S2 && cmd.controlValue == SonyPtp.CTRL_DOWN && buffer.none { it.contentEquals(jpeg(99)) }) buffer += jpeg(99)
                    null
                }
                else -> null
            }
        }
    }

    @Test
    fun photosTakenOnTheBodyNeverReachTheNextGuest() {
        val driver = SonyDriver(PtpSession(camera), SonyProfile(afTimeoutMs = 60, shutterHoldMs = 0)).apply { open() }
        val photo = driver.capture(ShotRequest(useAf = false, focusPoint = null, {}, {}, photoWaitMs = 2_000))
        assertArrayEquals("the guest got a photo that was in the buffer before", jpeg(99), photo)
    }
}
