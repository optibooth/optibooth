package de.optibooth.camera.driver.sony

import de.optibooth.camera.ExposureParam
import de.optibooth.camera.driver.FocusPoint
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Protocol 200 bodies, with the property set recorded from an ILCE-6000 (firmware 3.0). */
class SonyLegacyBodyTest {

    private val properties: ByteArray = javaClass.getResource("/sony_ilce6000_properties.hex")!!.readText().trim()
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte())
    private var photoReady = false
    private var emptyAnswers = 2

    private val camera = FakePtpCamera().apply {
        dataFor = { cmd ->
            when (cmd.opcode) {
                SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO ->
                    if (emptyAnswers-- > 0) byteArrayOf() else FakePtpCamera.sonyExtInfo(200, listOf(0x5007, 0xD213, 0xD215, 0xD220))
                SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS -> propertiesNow()
                PtpSession.OP_GET_OBJECT_INFO -> {
                    check(cmd.params.first() == SonyPtp.HANDLE_PHOTO_IN_RAM && photoReady) { "the real body stalls both USB pipes here" }
                    ByteBuffer.allocate(53).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(1).putShort(PtpSession.FORMAT_EXIF_JPEG.toShort()).putShort(0).putInt(jpeg.size).array()
                }
                PtpSession.OP_GET_OBJECT -> jpeg.also { photoReady = false }
                else -> null
            }
        }
    }

    /** The recorded set. The body needs a while to focus and releases only if the button is still held then. */
    private fun propertiesNow(): ByteArray {
        val held = camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).lastOrNull() == SonyPtp.CTRL_DOWN
        if (held && !taken && ++readsWhileHeld > 5) { photoReady = true; taken = true }
        if (listsNothing) return ByteArray(8)
        val data = properties.copyOf()
        if (photoReady) {
            val at = (0 until data.size - 1).first { data[it] == 0x15.toByte() && data[it + 1] == 0xD2.toByte() }
            data[at + 8] = 0x01 // current value 0x8001
            data[at + 9] = 0x80.toByte()
        }
        return data
    }

    private var taken = false
    private var listsNothing = false
    private var readsWhileHeld = 0

    private fun driver() = SonyDriver(PtpSession(camera), SonyProfile(afTimeoutMs = 60, shutterHoldMs = 0)).apply { open() }

    @Test
    fun theRecordedPropertySetIsReadCompletely() {
        val props = SonyDeviceProps.parse(properties, twoEnumLists = false)
        assertEquals("protocol 200 sends one enum list per property", 34, props.size)
        assertEquals(180L, props.getValue(0x5007).current)
        assertEquals("f/1.8 • 1/80 • ISO Auto", SonyExposure.toState(props)!!.summary())
        assertFalse("aperture is read-only on this body", SonyExposure.toState(props)!![ExposureParam.APERTURE]!!.writable)
    }

    @Test
    fun theHandshakeWaitsUntilTheBodyIsInRemoteMode() {
        val driver = driver()
        assertEquals(3, camera.commands.count { it.opcode == SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO })
        assertFalse("asking this body for live view stalls its USB pipes", driver.hasLiveView)
    }

    @Test
    fun aPhotoIsFetchedOnlyOnceTheBodyReportsIt() {
        val photo = driver().capture(ShotRequest(useAf = true, FocusPoint(0.5f, 0.5f), {}, {}, photoWaitMs = 2_000))
        assertArrayEquals(jpeg, photo)
        assertTrue(taken)
    }

    @Test
    fun waitingForTheFocusAsksForNoLiveView() {
        val driver = driver()
        driver.onWaiting { driver.liveViewFrame() } // as the session loop does
        val photo = driver.capture(ShotRequest(useAf = true, FocusPoint(0.5f, 0.5f), {}, {}, photoWaitMs = 2_000))
        assertArrayEquals("a request for a frame stalls this body in the middle of the shot", jpeg, photo)
    }

    @Test
    fun aPressedButtonIsLetGoEvenIfTheBodyStopsListingIt() {
        val sony = SonyPtp(PtpSession(camera)).apply { handshake() }
        sony.controlDevice(SonyPtp.CTRL_SHUTTER_S2, SonyPtp.CTRL_DOWN)
        listsNothing = true
        sony.readAllExtProps()
        sony.controlDevice(SonyPtp.CTRL_SHUTTER_S2, SonyPtp.CTRL_UP)
        assertEquals("a held button blocks every following photo", SonyPtp.CTRL_UP, camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).last())
    }

    @Test
    fun onlyListedButtonsAndPropertiesAreUsed() {
        driver().apply {
            setDownloadQuality(original = false)
            capture(ShotRequest(useAf = true, FocusPoint(0.5f, 0.5f), {}, {}, photoWaitMs = 2_000))
        }
        val listed = SonyDeviceProps.parse(properties, twoEnumLists = false).keys
        val used = camera.commands.filter { it.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE || it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP }
            .map { it.params.first() }.toSet()
        assertTrue("sent to a body that does not list them: ${(used - listed).map { it.toString(16) }}", listed.containsAll(used))
    }

    @Test
    fun buttonsLeftPressedByACrashAreReleasedOnConnect() {
        driver()
        for (button in listOf(SonyPtp.CTRL_SHUTTER_S2, SonyPtp.CTRL_AF_S1)) {
            assertEquals("a held button blocks every following photo", listOf<Int?>(SonyPtp.CTRL_UP), camera.controlCommands(button))
        }
    }
}
