package de.optibooth.camera.driver.sony

import de.optibooth.R
import de.optibooth.camera.driver.BodyMemory
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.core.Log
import de.optibooth.core.LocalizedException
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpSession

/**
 * A burst of small JPEGs straight to this device, nothing stays on the card. Measured on the
 * ILCE-7M4: 10 photos/s with 8 MP and 2 MB each, downloaded while the next ones are taken. With RAW
 * or the card involved the body needs several seconds per second of burst.
 */
internal class SonyBurst(private val ptp: PtpSession, private val sony: SonyPtp, private val memory: BodyMemory, private val model: String) {
    internal companion object {
        private const val TAG = LogTags.APP
        const val PROP_FILE_FORMAT = 0xD253
        const val PROP_IMAGE_SIZE = 0xD203

        private const val SETTLE_MS = 1_500L
        private const val RESTORE_MS = 4_000L
        private const val STEP_MS = 80L
        private const val DRAIN_MS = 8_000L

        /** Bounds the memory of the photos (~2 MB each). */
        const val MAX_PHOTOS = 30
    }

    /** Checked once: half-pressed the body lists no choices. */
    val available: Boolean by lazy { settings() != null }

    private fun settings(): Map<Int, Long>? {
        val burst = sony.profile.burst ?: return null
        fun offers(code: Int, value: Long) = value in sony.props[code]?.values.orEmpty()
        val drive = burst.driveModes.firstOrNull { offers(burst.driveProperty, it) } ?: return null
        return (burst.settings.associate { it.code to it.value } + (burst.driveProperty to drive))
            .takeIf { all -> all.all { (code, value) -> offers(code, value) } }
    }

    fun shoot(request: ShotRequest, durationMs: Long, onPhoto: (ByteArray) -> Unit) {
        sony.holdFocus(false)
        sony.readAllExtProps()
        val wanted = settings() ?: throw LocalizedException(R.string.capture_error_not_ready, "the body offers no burst right now")
        memory.save(model, wanted.keys.associateWith { sony.props.getValue(it).current })
        try {
            if (!bring(wanted, SETTLE_MS)) throw LocalizedException(R.string.capture_error_not_ready, "the body did not switch to burst")
            var photos = 0
            fun fetch(): Boolean {
                val jpeg = nextPhoto() ?: return false
                photos++
                onPhoto(jpeg)
                return true
            }
            sony.holdShutter(request.useAf) {
                request.onShutterFired()
                val end = System.nanoTime() + durationMs * 1_000_000
                while (System.nanoTime() < end && photos < MAX_PHOTOS) if (!fetch()) Thread.sleep(5)
            }
            val deadline = System.nanoTime() + DRAIN_MS * 1_000_000
            while (!isDone() && System.nanoTime() < deadline) if (!fetch()) Thread.sleep(10)
            Log.i(TAG, "PTP_BURST photos=$photos")
        } finally {
            restore(RESTORE_MS)
        }
    }

    private fun counter() = sony.readAllExtProps()?.get(SonyPtp.PROP_PHOTOS_IN_RAM)?.current ?: 0

    /** No photo waiting and none being processed, also a moment later. */
    private fun isDone(): Boolean {
        if (counter() and 0x7FFF != 0L) return false
        Thread.sleep(STEP_MS)
        return counter() and 0x7FFF == 0L
    }

    private fun nextPhoto(): ByteArray? {
        val counter = counter()
        if (counter and 0x8000 == 0L || counter and 0x7FFF == 0L) return null
        val info = ptp.getObjectInfo(SonyPtp.HANDLE_PHOTO_IN_RAM)?.takeIf { it.compressedSize > 0 } ?: return null
        if (info.objectFormat != PtpSession.FORMAT_EXIF_JPEG) {
            ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { _, _, _ -> })
            return null
        }
        return ptp.getObject(SonyPtp.HANDLE_PHOTO_IN_RAM)?.takeIf(SonyDriver::isJpeg)
    }

    val isRestored: Boolean get() = memory.load(model).isEmpty()

    /**
     * Puts back what [shoot] changed, also after a crash or a lost connection.
     * @return false if the body did not take it (yet): it accepts changes while it is busy, but ignores them.
     */
    fun restore(timeoutMs: Long): Boolean {
        val before = memory.load(model)
        if (before.isEmpty()) return true
        sony.holdFocus(false)
        val done = bring(before, timeoutMs)
        if (done) memory.save(model, emptyMap()) else Log.w(TAG, "BURST_RESTORE pending")
        return done
    }

    /**
     * After a [restore] that ran out of time: forgets what the body no longer offers (the mode dial
     * was turned, the card is gone). Waiting for it would block every further photo.
     * @return true if nothing is left to put back
     */
    fun forgetRefused(): Boolean {
        val (possible, refused) = memory.load(model).entries.partition { (code, value) ->
            val offered = sony.props[code]?.values.orEmpty()
            offered.isEmpty() || value in offered
        }
        if (refused.isEmpty()) return isRestored
        Log.w(TAG, "BURST_RESTORE refused=${refused.joinToString { "0x${it.key.toString(16)}=${it.value}" }}")
        memory.save(model, possible.associate { it.toPair() })
        return isRestored
    }

    /** Sets [target] and waits until the body shows it; asks at least once, however short the time. */
    private fun bring(target: Map<Int, Long>, timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        var asked = false
        while (true) {
            val props = sony.readAllExtProps().orEmpty()
            val open = target.filter { (code, value) -> props[code]?.let { it.current != value } == true }
            if (props.isNotEmpty() && open.isEmpty()) return true
            if (asked && System.nanoTime() > deadline) return false
            asked = true
            for ((code, value) in open) sony.setExtProperty(code, props.getValue(code).dataType, value)
            Thread.sleep(STEP_MS)
        }
    }
}
