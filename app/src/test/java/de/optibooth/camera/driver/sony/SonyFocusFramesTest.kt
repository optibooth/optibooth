package de.optibooth.camera.driver.sony

import de.optibooth.camera.AfUpdate
import de.optibooth.camera.FocusArea
import de.optibooth.camera.driver.FocusPoint
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SonyFocusFramesTest {

    private class Frame(val state: Int, val x: Int, val y: Int)

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte())

    /** Live-view object: header, focus data (coordinates out of 640x480, frames 64x48), image. */
    private fun liveView(frames: List<Frame>, reserved: Int = 0, count: Int = frames.size): ByteArray {
        val focusBytes = 56 + reserved * 24 + 16 + frames.size * 24
        val buf = ByteBuffer.allocate(16 + focusBytes + jpeg.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(16 + focusBytes).putInt(jpeg.size).putInt(16).putInt(focusBytes)
        buf.putShort(101).position(16 + 48)
        buf.putShort(reserved.toShort()).position(16 + 56 + reserved * 24)
        buf.putInt(640).putInt(480).putShort(count.toShort()).put(ByteArray(6))
        for (f in frames) {
            buf.putShort(3).putShort(f.state.toShort()).putInt(1).putInt(f.x).putInt(f.y).putInt(64).putInt(48)
        }
        return buf.put(jpeg).array()
    }

    @Test
    fun onlyFramesInFocusAreReported() {
        val data = liveView(listOf(Frame(1, 100, 100), Frame(2, 160, 120), Frame(3, 5, 5)), reserved = 2)
        assertEquals(listOf(FocusArea(0.25f, 0.25f, 0.1f, 0.1f)), SonyFocusFrames.focused(data))
    }

    @Test
    fun unreadableFocusDataMarksNothingInsteadOfBreakingTheShot() {
        val good = liveView(listOf(Frame(2, 160, 120)))
        assertTrue("no focus data", SonyFocusFrames.focused(ByteArray(16) + jpeg).isEmpty())
        assertTrue("more frames than sent", SonyFocusFrames.focused(liveView(listOf(Frame(2, 1, 1)), count = 60_000)).isEmpty())
        assertTrue("outside the picture", SonyFocusFrames.focused(liveView(listOf(Frame(2, 9_000, 1)))).isEmpty())
        for (n in good.indices) SonyFocusFrames.focused(good.copyOf(n)) // must not throw
    }

    private val photoInfo = ByteBuffer.allocate(53).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(1).putShort(PtpSession.FORMAT_EXIF_JPEG.toShort()).putShort(0).putInt(jpeg.size).array()

    /** AF locks at once; the live view shows [frames]. */
    private fun capture(frames: List<Frame>, tapped: FocusPoint?): Pair<List<String>, List<AfUpdate>> {
        val log = mutableListOf<String>()
        val updates = mutableListOf<AfUpdate>()
        val focusFound = ByteArray(48).apply { this[10] = 0x13; this[11] = 0xD2.toByte(); this[12] = 2; this[17] = 2 }
        val camera = FakePtpCamera()
        camera.dataFor = { cmd ->
            val shutterPressed = camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).isNotEmpty()
            when (cmd.opcode) {
                SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo()
                SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS -> focusFound
                PtpSession.OP_GET_OBJECT_INFO -> photoInfo.takeIf { shutterPressed || cmd.params.first() == SonyPtp.HANDLE_LIVE_VIEW }
                PtpSession.OP_GET_OBJECT -> if (cmd.params.first() == SonyPtp.HANDLE_LIVE_VIEW) liveView(frames) else jpeg
                else -> null
            }
        }
        val driver = SonyDriver(PtpSession(camera), SonyProfile(afTimeoutMs = 500, shutterHoldMs = 0)).apply { open() }
        driver.capture(
            ShotRequest(
                useAf = true,
                focusPoint = tapped,
                onAfState = { updates += it; log += "af=${it.locked}" },
                onShutterFired = { log += "shutter" },
                photoWaitMs = 2_000
            )
        )
        return log to updates
    }

    @Test
    fun theFocusIsReportedBeforeTheRelease() {
        val (log, updates) = capture(listOf(Frame(2, 160, 120)), tapped = null)
        assertEquals("guests must see the focus before the photo is taken", listOf("af=null", "af=true", "shutter"), log)
        assertEquals(listOf(FocusArea(0.25f, 0.25f, 0.1f, 0.1f)), updates.last().areas)
    }

    @Test
    fun aTappedPointStandsInForABodyThatDoesNotTell() {
        val (_, updates) = capture(emptyList(), tapped = FocusPoint(0.3f, 0.7f))
        assertEquals(List(2) { listOf(FocusArea.at(0.3f, 0.7f)) }, updates.map { it.areas })
        assertTrue("an unknown position must not be made up", capture(emptyList(), tapped = null).second.all { it.areas.isEmpty() })
    }
}
