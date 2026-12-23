package de.optibooth.camera.driver.sony

import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import de.optibooth.ptp.PtpTransportException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SonyPtpTest {

    private fun sony(camera: FakePtpCamera) = SonyPtp(PtpSession(camera, readBufferSize = 64))

    private fun transportError(block: () -> Unit): PtpTransportException =
        runCatching(block).exceptionOrNull() as? PtpTransportException ?: throw AssertionError("expected PtpTransportException")

    @Test
    fun parseSonyExtInfoHandlesShortAndTruncatedPayloads() {
        assertArrayEquals(intArrayOf(), SonyPtp.parseSonyExtInfo(null))
        assertArrayEquals(intArrayOf(), SonyPtp.parseSonyExtInfo(ByteArray(4)))
        assertArrayEquals(intArrayOf(), SonyPtp.parseSonyExtInfo(ByteArray(5)))

        val buf = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(300)
            .putInt(10) // claims 10 items, only 2 present
            .putShort(0x9201.toShort())
            .putShort(0x9202.toShort())
            .array()
        assertArrayEquals(intArrayOf(0x9201, 0x9202), SonyPtp.parseSonyExtInfo(buf))
    }

    @Test
    fun findExtPropertyLocatesPropertyAndIgnoresMissing() {
        val data = ByteArray(48)
        // Property 0xD213, dataType 0x0002 at offset 10, value 6 at offset 17
        data[10] = 0x13.toByte()
        data[11] = 0xD2.toByte()
        data[12] = 0x02.toByte()
        data[13] = 0x00.toByte()
        data[17] = 0x06.toByte()

        val found = SonyPtp.findExtProperty(data, SonyPtp.PROP_FOCUS_FOUND)
        assertNotNull(found)
        assertEquals(6, found!![7].toInt() and 0xFF)
        assertNull(SonyPtp.findExtProperty(data, 0x500A))
    }

    @Test
    fun jpegDetectionChecksSoiMarker() {
        assertTrue(SonyDriver.isJpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())))
        assertFalse(SonyDriver.isJpeg(byteArrayOf(0x49, 0x49, 0x2A, 0x00))) // TIFF/ARW
        assertFalse(SonyDriver.isJpeg(byteArrayOf()))
    }

    @Test
    fun liveViewHeaderWithOverflowingSizeFallsBackToMarkerScan() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val raw = ByteBuffer.allocate(16 + jpeg.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(16).putInt(Int.MAX_VALUE - 4) // offset + size overflows Int
            .putLong(0).put(jpeg).array()
        val camera = FakePtpCamera().apply {
            dataFor = { if (it.opcode == PtpSession.OP_GET_OBJECT) raw else null }
        }

        val frame = sony(camera).getLiveViewJpeg()

        assertArrayEquals(jpeg, frame)
    }

    // --- buttons are always released --------------------------------------------------------

    @Test
    fun shutterIsReleasedWhenPressingItFails() {
        val camera = FakePtpCamera()
        var s2Calls = 0
        camera.failCommand = { cmd ->
            cmd.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && cmd.params.first() == SonyPtp.CTRL_SHUTTER_S2 && s2Calls++ == 0
        }
        val body = sony(camera)

        transportError { body.triggerAfAndShutter(afTimeoutMs = 10, shutterHoldMs = 0) }

        assertEquals(listOf<Int?>(SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2))
        assertEquals(listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_AF_ON))
        assertEquals(listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_AF_S1))
    }

    @Test
    fun halfPressIsReleasedWhenAfOnFails() {
        val camera = FakePtpCamera()
        var afOnCalls = 0
        camera.failCommand = { cmd ->
            cmd.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && cmd.params.first() == SonyPtp.CTRL_AF_ON && afOnCalls++ == 0
        }
        val body = sony(camera)

        transportError { body.triggerAfOnly(timeoutMs = 10) }

        assertEquals(listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_AF_S1))
        assertEquals(listOf<Int?>(SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_AF_ON))
    }

    @Test
    fun shutterOnlyIsReleasedWhenPressingFails() {
        val camera = FakePtpCamera()
        var calls = 0
        camera.failCommand = { cmd -> cmd.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && calls++ == 0 }
        val body = sony(camera)

        transportError { body.triggerShutterOnly(shutterHoldMs = 0) }

        assertEquals(listOf<Int?>(SonyPtp.CTRL_UP), camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2))
    }

    @Test
    fun releaseFailuresDoNotMaskTheOriginalError() {
        val camera = FakePtpCamera().apply { failCommand = { it.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE } }
        val body = sony(camera)

        val err = transportError { body.triggerAfAndShutter(afTimeoutMs = 10, shutterHoldMs = 0) }

        assertTrue(err.message!!.contains("OUT"))
        assertNull(camera.commands.firstOrNull { it.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE })
    }

    // --- touch focus -------------------------------------------------------------------------

    /** Property set with the one-byte property 0xD285 (touch focus can be cancelled) = [value]. */
    private fun touchCancelEnabled(value: Int): ByteArray = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        .putLong(1)
        .putShort(SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED.toShort()).putShort(2) // UINT8
        .put(0).put(1).put(0).put(value.toByte()).put(0)
        .let { it.array().copyOf(it.position()) }

    private fun cancelTouch(value: Int): List<Int?> {
        val camera = FakePtpCamera().apply {
            dataFor = { if (it.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS) touchCancelEnabled(value) else null }
        }
        sony(camera).cancelRemoteTouch()
        return camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL)
    }

    @Test
    fun touchFocusIsCancelledOnlyWhileTheBodyHoldsOne() {
        assertEquals(listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), cancelTouch(1))
        assertEquals(emptyList<Int?>(), cancelTouch(0))
    }
}
