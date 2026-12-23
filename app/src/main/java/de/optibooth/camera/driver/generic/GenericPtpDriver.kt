package de.optibooth.camera.driver.generic

import de.optibooth.core.Log
import de.optibooth.R
import de.optibooth.camera.driver.CameraDriver
import de.optibooth.camera.driver.CameraNotControllableException
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.core.LocalizedException
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpResponseException
import de.optibooth.ptp.PtpSession

/**
 * Any camera with standard PTP remote release (InitiateCapture). The standard has no live view and
 * no focus control: the body focuses by itself and the photo is read back from its card, where it
 * also stays.
 */
class GenericPtpDriver(
    private val ptp: PtpSession,
    private val info: PtpSession.DeviceInfo,
    private val timings: Timings = Timings()
) : CameraDriver {

    /** @param photoWaitMs unknown bodies focus and write to the card first: allow more than the default. */
    data class Timings(
        val photoWaitMs: Long = 15_000,
        val handlePollMs: Long = 1_000,
        val idleMs: Long = 50,
        val eventDrainMs: Long = 1_000,
        val listingWaitMs: Long = 5_000
    )

    private companion object {
        const val TAG = LogTags.APP
    }

    override val hasLiveView = false
    override val hasRemoteFocus = false

    /** Everything on the card that is not the current guest's photo. */
    private val seen = HashSet<Int>()

    /** The body reports new objects by itself. */
    private var reportsObjects = false

    /**
     * [seen] covers the whole card, so the next shot can skip the slow listing. Only after a delivered
     * photo: a failed shot may still leave its photo on the card.
     */
    private var seenIsComplete = false

    override fun open() {
        if (PtpSession.OP_INITIATE_CAPTURE !in info.operationsSupported) {
            throw CameraNotControllableException("${info.manufacturer} ${info.model} has no remote release over PTP")
        }
    }

    override fun capture(request: ShotRequest): ByteArray {
        // Photos taken on the body itself since the last shot must not become this guest's photo.
        // Bounded: some bodies report property changes without a pause.
        val drainUntil = System.currentTimeMillis() + timings.eventDrainMs
        var event = ptp.readEvent(timings.idleMs.toInt())
        while (event != null) {
            newObject(event)?.let(seen::add)
            if (System.currentTimeMillis() >= drainUntil) {
                seenIsComplete = false // more events may be waiting
                break
            }
            event = ptp.readEvent(timings.idleMs.toInt())
        }
        if (!seenIsComplete) seen += listCard()
        seenIsComplete = false

        request.onShutterFired()
        val released = ptp.transceive(PtpSession.OP_INITIATE_CAPTURE, intArrayOf(0, 0))
        if (!released.isOk) {
            Log.w(TAG, "PTP_CAPTURE_REFUSED rc=0x${released.code.toString(16)}")
            throw LocalizedException(R.string.capture_error_not_fired, "camera did not fire (rc=0x${released.code.toString(16)})")
        }
        return awaitJpeg(maxOf(timings.photoWaitMs, request.photoWaitMs)).also { seenIsComplete = reportsObjects }
    }

    /** A body still writing the previous photo refuses the listing for a moment. */
    private fun listCard(): Set<Int> {
        val deadline = System.currentTimeMillis() + timings.listingWaitMs
        while (true) {
            try {
                return ptp.getObjectHandles().toSet()
            } catch (e: PtpResponseException) {
                Log.i(TAG, "PTP_LISTING_RETRY ${e.message}")
                if (System.currentTimeMillis() >= deadline) {
                    throw LocalizedException(R.string.capture_error_not_ready, "card listing refused: ${e.message}")
                }
                Thread.sleep(timings.idleMs)
            }
        }
    }

    private fun newObject(event: PtpSession.Event): Int? =
        event.param?.takeIf { event.code == PtpSession.EVENT_OBJECT_ADDED }?.also { reportsObjects = true }

    /** While the body still writes to its card it may refuse any request: retried until [waitMs] is over. */
    private fun awaitJpeg(waitMs: Long): ByteArray {
        val deadline = System.currentTimeMillis() + waitMs
        var nextListing = System.currentTimeMillis() + timings.handlePollMs
        val pending = LinkedHashSet<Int>()
        while (System.currentTimeMillis() < deadline) {
            val event = ptp.readEvent(timings.idleMs.toInt())
            event?.let(::newObject)?.let { if (it !in seen) pending += it }
            if (pending.isEmpty() && System.currentTimeMillis() >= nextListing) { // no event, or lost
                try {
                    pending += ptp.getObjectHandles() - seen
                } catch (e: PtpResponseException) {
                    Log.i(TAG, "PTP_LISTING_RETRY ${e.message}")
                }
                nextListing = System.currentTimeMillis() + timings.handlePollMs
            }
            for (handle in pending.toList()) {
                val obj = ptp.getObjectInfo(handle) ?: continue
                if (obj.objectFormat == PtpSession.FORMAT_EXIF_JPEG) {
                    val bytes = ptp.getObject(handle) ?: continue
                    seen += pending // the RAW next to it
                    Log.i(TAG, "PTP_PHOTO_DOWNLOAD ${obj.width}x${obj.height} comp=${obj.compressedSize} actual=${bytes.size}")
                    return bytes
                }
                Log.i(TAG, "PTP_SKIP_NON_JPEG fmt=0x${obj.objectFormat.toString(16)} size=${obj.compressedSize}")
                pending -= handle
                seen += handle
            }
            if (event == null) Thread.sleep(timings.idleMs)
        }
        if (pending.isNotEmpty()) throw LocalizedException(R.string.capture_error_download, "photo download failed")
        throw LocalizedException(R.string.capture_error_no_jpeg, "no JPEG received from the camera")
    }
}
