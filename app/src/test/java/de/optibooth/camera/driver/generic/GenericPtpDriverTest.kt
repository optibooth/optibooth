package de.optibooth.camera.driver.generic

import de.optibooth.R
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.core.LocalizedException
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class GenericPtpDriverTest {

    private companion object {
        const val FORMAT_RAW = 0x3800
        const val RC_DEVICE_BUSY = 0x2019
    }

    /** Card content: handle to (format, bytes). */
    private val card = linkedMapOf(1 to (PtpSession.FORMAT_EXIF_JPEG to "old".toByteArray()))
    private var onRelease: () -> Unit = {}
    private var releaseRc = PtpSession.RC_OK
    private var shutterFired = 0

    /** Requests the body refuses after the release because it still writes to its card. */
    private var busyAnswers = 0
    private var busyBeforeRelease = 0

    private val camera = FakePtpCamera().apply {
        responseCodeFor = {
            when {
                it.opcode == PtpSession.OP_INITIATE_CAPTURE -> releaseRc
                it.opcode == PtpSession.OP_GET_OBJECT_HANDLES && busyBeforeRelease > 0 -> RC_DEVICE_BUSY.also { busyBeforeRelease-- }
                shutterFired > 0 && busyAnswers > 0 -> RC_DEVICE_BUSY.also { busyAnswers-- }
                else -> PtpSession.RC_OK
            }
        }
        dataFor = { cmd ->
            when (cmd.opcode) {
                PtpSession.OP_GET_DEVICE_INFO -> FakePtpCamera.deviceInfo("X1", "Acme", listOf(PtpSession.OP_INITIATE_CAPTURE))
                PtpSession.OP_GET_OBJECT_HANDLES -> buffer(4 + card.size * 4) { putInt(card.size); card.keys.forEach { putInt(it) } }
                PtpSession.OP_GET_OBJECT_INFO -> card.getValue(cmd.params.first()).let { (format, bytes) ->
                    buffer(53) { putInt(1).putShort(format.toShort()).putShort(0).putInt(bytes.size) }
                }
                PtpSession.OP_GET_OBJECT -> card.getValue(cmd.params.first()).second
                PtpSession.OP_INITIATE_CAPTURE -> { onRelease(); null }
                else -> null
            }
        }
    }

    private fun buffer(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private fun openDriver(): GenericPtpDriver {
        val ptp = PtpSession(camera)
        return GenericPtpDriver(ptp, ptp.getDeviceInfo(), GenericPtpDriver.Timings(photoWaitMs = 400, handlePollMs = 50, idleMs = 5, eventDrainMs = 100)).also { it.open() }
    }

    private fun capture(driver: GenericPtpDriver = openDriver()): ByteArray =
        driver.capture(ShotRequest(useAf = true, focusPoint = null, onAfState = {}, onShutterFired = { shutterFired++ }, photoWaitMs = 0))

    @Test
    fun theReportedPhotoIsDownloaded() {
        onRelease = {
            card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray()
            camera.events += PtpSession.EVENT_OBJECT_ADDED to 2
        }
        assertArrayEquals("new".toByteArray(), capture())
        assertEquals(1, shutterFired)
    }

    @Test
    fun aBodyThatReportsWithoutPauseStillFires() {
        val chatter = thread(isDaemon = true) {
            while (!Thread.currentThread().isInterrupted) if (camera.events.size < 50) camera.events += 0x4006 to 0x5007
        }
        onRelease = { card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray() }
        try {
            assertArrayEquals("new".toByteArray(), capture())
        } finally {
            chatter.interrupt()
        }
    }

    @Test
    fun aBodyBusyWithTheLastPhotoIsAskedAgainBeforeTheRelease() {
        busyBeforeRelease = 3
        onRelease = { card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray() }
        assertArrayEquals("new".toByteArray(), capture())
        assertEquals(1, shutterFired)
    }

    @Test
    fun aBodyThatNeverSendsEventsIsPolled() {
        onRelease = { card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray() }
        assertArrayEquals("new".toByteArray(), capture())
    }

    @Test
    fun theRawOfARawPlusJpegShotIsSkipped() {
        onRelease = {
            card[2] = FORMAT_RAW to "raw".toByteArray()
            card[3] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray()
            camera.events += PtpSession.EVENT_OBJECT_ADDED to 2
            camera.events += PtpSession.EVENT_OBJECT_ADDED to 3
        }
        assertArrayEquals("new".toByteArray(), capture())
    }

    @Test
    fun aPhotoTakenOnTheBodyBeforehandNeverReachesTheGuest() {
        camera.events += PtpSession.EVENT_OBJECT_ADDED to 1 // stale event of an older photo
        val error = assertThrows(LocalizedException::class.java) { capture() }
        assertEquals(R.string.capture_error_no_jpeg, error.textRes)
    }

    @Test
    fun aPhotoTakenOnTheBodyDoesNotOpenTheRestOfTheCard() {
        card[2] = PtpSession.FORMAT_EXIF_JPEG to "taken on the body".toByteArray()
        camera.events += PtpSession.EVENT_OBJECT_ADDED to 2
        val error = assertThrows("an old photo of the card reached the guest", LocalizedException::class.java) { capture() }
        assertEquals(R.string.capture_error_no_jpeg, error.textRes)
    }

    @Test
    fun aPhotoWhoseDownloadFailedNeverReachesTheNextGuest() {
        val driver = openDriver()
        onRelease = {
            card[2] = PtpSession.FORMAT_EXIF_JPEG to "previous guest".toByteArray()
            camera.events += PtpSession.EVENT_OBJECT_ADDED to 2
            busyAnswers = Int.MAX_VALUE
        }
        val failed = assertThrows(LocalizedException::class.java) { capture(driver) }
        assertEquals(R.string.capture_error_download, failed.textRes)

        busyAnswers = 0
        onRelease = {} // the next photo is late
        val error = assertThrows("the previous guest's photo reached the next guest", LocalizedException::class.java) { capture(driver) }
        assertEquals(R.string.capture_error_no_jpeg, error.textRes)
    }

    @Test
    fun aBodyThatReportsItsPhotosIsListedOnlyOnce() {
        val driver = openDriver()
        var next = 2
        onRelease = {
            card[next] = PtpSession.FORMAT_EXIF_JPEG to "photo $next".toByteArray()
            camera.events += PtpSession.EVENT_OBJECT_ADDED to next++
        }
        assertArrayEquals("photo 2".toByteArray(), capture(driver))
        assertArrayEquals("photo 3".toByteArray(), capture(driver))
        assertEquals("listing a full card before every shot delays the shutter", 1, camera.commands.count { it.opcode == PtpSession.OP_GET_OBJECT_HANDLES })
    }

    @Test
    fun aBodyThatIsBusyWritingLosesNoPhoto() {
        busyAnswers = 3
        onRelease = {
            card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray()
            camera.events += PtpSession.EVENT_OBJECT_ADDED to 2
        }
        assertArrayEquals("new".toByteArray(), capture())
    }

    @Test
    fun aBusyBodyWithoutEventsLosesNoPhoto() {
        busyAnswers = 2
        onRelease = { card[2] = PtpSession.FORMAT_EXIF_JPEG to "new".toByteArray() }
        assertArrayEquals("new".toByteArray(), capture())
    }

    @Test
    fun aRefusedReleaseIsReportedAtOnce() {
        releaseRc = RC_DEVICE_BUSY
        val error = assertThrows(LocalizedException::class.java) { capture() }
        assertEquals(R.string.capture_error_not_fired, error.textRes)
    }
}
