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

    private fun cancelTouch(held: Boolean): List<Int?> {
        val camera = FakePtpCamera().apply {
            dataFor = { if (it.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS) FakePtpCamera.sonyTouchFocus(held) else null }
        }
        sony(camera).cancelRemoteTouch()
        return camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL)
    }

    @Test
    fun touchFocusIsCancelledOnlyWhileTheBodyHoldsOne() {
        assertEquals(listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), cancelTouch(held = true))
        assertEquals(emptyList<Int?>(), cancelTouch(held = false))
    }

    // --- faces ---------------------------------------------------------------------------------

    private fun settingsSentFor(choices: Map<Int, Pair<Int, List<Int>>>): Map<Int, Int> {
        val camera = FakePtpCamera().apply {
            dataFor = { if (it.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS) FakePtpCamera.sonyChoices(choices) else null }
        }
        sony(camera).followFaces()
        return camera.commands.filter { it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP }.associate { it.params.first() to it.controlValue!! }
    }

    @Test
    fun aCameraLeftOnAnimalsFollowsPeopleInTheBooth() {
        val sent = settingsSentFor(
            mapOf(
                SonyPtp.PROP_SUBJECT_RECOGNITION to (2 to listOf(2, 1)),
                SonyPtp.PROP_RECOGNITION_TARGET to (3 to listOf(1, 3, 4)),
                SonyPtp.PROP_FACE_FRAME_DISPLAY to (1 to listOf(2, 1))
            )
        )
        assertEquals("only what differs is set", mapOf(SonyPtp.PROP_RECOGNITION_TARGET to 1, SonyPtp.PROP_FACE_FRAME_DISPLAY to 2), sent)
    }

    @Test
    fun aBodyWithoutTheseChoicesIsLeftAlone() {
        assertEquals(emptyMap<Int, Int>(), settingsSentFor(mapOf(SonyPtp.PROP_RECOGNITION_TARGET to (3 to listOf(3, 4)))))
    }

    @Test
    fun aHeldFocusIsGoneBeforeTheNextOneIsAwaited() {
        var staleReads = 3 // the ILCE-7M4 reports the old lock a little longer
        val camera = FakePtpCamera()
        camera.dataFor = { cmd ->
            if (cmd.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS) {
                val held = camera.controlCommands(SonyPtp.CTRL_AF_S1).lastOrNull() == SonyPtp.CTRL_DOWN
                val locked = held || staleReads-- > 0
                ByteArray(48).apply { this[10] = 0x13; this[11] = 0xD2.toByte(); this[12] = 2; this[17] = if (locked) 6 else 1 }
            } else null
        }
        val body = sony(camera)
        body.holdFocus(true)
        body.holdFocus(false)
        assertEquals("an old lock taken for a new one costs the photo", 1, body.readFocusFound())
    }
}
