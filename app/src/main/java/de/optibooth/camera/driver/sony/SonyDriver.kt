package de.optibooth.camera.driver.sony

import de.optibooth.core.Log
import de.optibooth.R
import de.optibooth.camera.AfUpdate
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraLooks
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState
import de.optibooth.camera.FocusArea
import de.optibooth.camera.FocusProblem
import de.optibooth.camera.driver.BodyMemory
import de.optibooth.camera.driver.CameraDriver
import de.optibooth.camera.driver.FocusPoint
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.core.LocalizedException
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpSession
import de.optibooth.settings.CameraLook
import de.optibooth.settings.SkinSmoothing
import java.time.ZonedDateTime

/** Sony Alpha: live view, AF and shutter buttons, photo straight from the body's buffer. */
class SonyDriver(
    private val ptp: PtpSession,
    profiles: List<SonyProfile> = SonyProfiles.ALL,
    memory: BodyMemory = BodyMemory.InMemory(),
    model: String = "",
    private val now: () -> ZonedDateTime = ZonedDateTime::now
) : CameraDriver {

    internal companion object {
        private const val TAG = LogTags.APP
        private const val DRAIN_BUDGET_MS = 10_000L
        private const val RESTORE_ON_CONNECT_MS = 1_500L
        private const val RESTORE_BEFORE_PHOTO_MS = 3_000L

        fun isJpeg(bytes: ByteArray): Boolean =
            bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    }

    private val sony = SonyPtp(ptp, profiles)
    private val focusSetup = SonyFocusSetup(sony)
    private val look = SonyLook(sony)
    private val burst = SonyBurst(ptp, sony, memory, model)
    private var originalSize = true

    /** Last decoded property set (data types for writes). */
    private var lastProps: Map<Int, SonyDeviceProp> = emptyMap()

    override val hasLiveView: Boolean get() = sony.offersLiveView
    override val hasRemoteFocus = true

    override fun onWaiting(showFrame: () -> Unit) {
        sony.whileWaiting = showFrame
    }

    override fun open() {
        sony.handshake()
        sony.releaseLeftoverButtons()
        focusSetup.check(pointWanted = true) // a leftover point is up to clearFocusPoint
        SonyClock.set(sony, now())
        restoreBurst(RESTORE_ON_CONNECT_MS)
    }

    override fun setDownloadQuality(original: Boolean) {
        originalSize = original
        sony.holdFocus(false)
        sony.setPcSaveImageSize(original)
    }

    /** A body without live view stalls both USB pipes when asked for a frame, also while it focuses. */
    override fun liveViewFrame(): ByteArray? = if (hasLiveView) sony.getLiveViewJpeg() else null

    override val faces: List<FocusArea> get() = sony.faces

    override val liveViewStatus: String get() = "rc=0x${sony.lastLiveViewRc.toString(16)}"

    /** Only in continuous AF: any other mode would keep the distance of the first moment. */
    override fun followFocus(active: Boolean): Boolean {
        sony.holdFocus(active && focusSetup.isContinuous)
        return sony.holdsFocus
    }

    override fun checkFocusSettings(pointWanted: Boolean): Set<FocusProblem> = focusSetup.check(pointWanted)

    override fun focus(point: FocusPoint?): Boolean {
        sony.holdFocus(false)
        point?.let { sony.setRemoteTouchFocus(it.x, it.y) }
        return sony.triggerAfOnly()
    }

    override fun clearFocusPoint() {
        sony.holdFocus(false)
        sony.cancelRemoteTouch()
    }

    override fun readExposure(): ExposureState? {
        // Half-pressed, the body locks its settings and shows what it measured instead of "auto".
        if (sony.holdsFocus) return null
        val props = sony.readAllExtProps() ?: return null
        lastProps = props
        return SonyExposure.toState(props)
    }

    override val looks: CameraLooks get() = SonyLook.offered(sony.props)

    override fun setLook(look: CameraLook?, skin: SkinSmoothing?) = this.look.want(look, skin)

    override fun setExposure(param: ExposureParam, value: Long) {
        sony.holdFocus(false)
        val code = SonyExposure.codes[param] ?: return
        val prop = lastProps[code] ?: return
        if (!prop.writable) {
            Log.w(TAG, "EXPOSURE_SET_SKIPPED param=$param (not writable on body)")
            return
        }
        val rc = sony.setExtProperty(code, prop.dataType, value)
        if (rc != PtpSession.RC_OK) Log.w(TAG, "EXPOSURE_SET_FAILED param=$param value=$value rc=0x${rc.toString(16)}")
    }

    /** From the properties just read for the exposure and focus settings: no transfer of its own. */
    override fun readHealth(): CameraHealth {
        look.apply()
        restoreBurst(timeoutMs = 0) // in case the body was still busy after the burst
        return SonyHealth.toHealth(sony.props)
    }

    override fun diagnostics(): String = "SDIO version ${sony.protocolVersion} liveView=$hasLiveView\n${sony.buildPtpDiagnostics()}"

    /**
     * Objects still queued in the camera buffer (e.g. the RAW of a RAW+JPEG shot, or a photo whose
     * download was aborted, or several photos taken on the body) would otherwise be returned as the
     * *next* guest's photo.
     *
     * @return false if the buffer still held objects when the time was up
     */
    private fun drainStaleObjects(): Boolean {
        val deadline = System.nanoTime() + DRAIN_BUDGET_MS * 1_000_000
        while (sony.mayHavePhoto()) {
            val info = ptp.getObjectInfo(SonyPtp.HANDLE_PHOTO_IN_RAM) ?: return true
            if (info.compressedSize <= 0) return true
            if (System.nanoTime() > deadline) return false
            Log.w(TAG, "PTP_STALE_OBJECT_DRAIN fmt=0x${info.objectFormat.toString(16)} size=${info.compressedSize}")
            ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { _, _, _ -> })
        }
        return true
    }

    /** With photos of a broken burst in its buffer the body ignores the change. */
    private fun restoreBurst(timeoutMs: Long): Boolean {
        if (burst.isRestored) return true
        drainStaleObjects()
        // The body forgets the size of the transfer while it saves to the host only.
        return burst.restore(timeoutMs).also { done -> if (done) sony.setPcSaveImageSize(originalSize) }
    }

    override val canBurst: Boolean get() = burst.available

    override fun burst(request: ShotRequest, durationMs: Long, onPhoto: (ByteArray) -> Unit) {
        if (!drainStaleObjects()) throw LocalizedException(R.string.capture_error_busy, "older photos still in the camera buffer")
        sony.readAllExtProps()
        SonyTrouble.blocking(sony.props)?.let { throw it }
        // Otherwise the settings of the last burst would be remembered as those of the operator.
        if (!restoreBurst(RESTORE_BEFORE_PHOTO_MS)) throw LocalizedException(R.string.capture_error_busy, "the body is still in burst mode")
        try {
            burst.shoot(request, durationMs, onPhoto)
        } finally {
            sony.setPcSaveImageSize(originalSize) // the body forgets it while it saves to the host only
        }
    }

    /** A self-timer or burst set on the body would delay or multiply every photo. */
    private fun ensureSingleShot() {
        val single = sony.profile.singleShot ?: return
        val drive = sony.props[single.code] ?: return
        if (drive.current == single.value) return
        sony.holdFocus(false)
        sony.setExtProperty(single.code, drive.dataType, single.value)
    }

    /** The RAW of a RAW+JPEG shot: dropped now, or it would delay the next release by seconds. */
    override fun afterCapture() {
        if (sony.profile.dropsRawAfterShot) drainStaleObjects()
    }

    override fun capture(request: ShotRequest): ByteArray {
        // Better no photo than somebody else's: the next attempt goes on emptying the buffer.
        if (!drainStaleObjects()) throw LocalizedException(R.string.capture_error_busy, "older photos still in the camera buffer")
        sony.readAllExtProps()
        SonyTrouble.blocking(sony.props)?.let { throw it }
        if (!restoreBurst(RESTORE_BEFORE_PHOTO_MS) && !burst.forgetRefused()) {
            throw LocalizedException(R.string.capture_error_busy, "the body is still in burst mode")
        }
        ensureSingleShot()
        var focused: Boolean? = null
        val fired = if (request.useAf) {
            val requested = listOfNotNull(request.focusPoint?.let { FocusArea.at(it.x, it.y) })
            request.onAfState(AfUpdate(null, requested))
            request.focusPoint?.let {
                sony.holdFocus(false)
                sony.setRemoteTouchFocus(it.x, it.y)
            }
            sony.triggerAfAndShutter(
                fireWithoutLock = true,
                onAfResult = { locked ->
                    focused = locked
                    val areas = if (locked) sony.readFocusAreas().ifEmpty { requested } else requested
                    request.onAfState(AfUpdate(locked, areas))
                },
                onShutterDown = request.onShutterFired
            ).fired
        } else {
            sony.holdFocus(false)
            request.onShutterFired()
            sony.triggerShutterOnly()
        }
        if (!fired) throw LocalizedException(R.string.capture_error_not_fired, "camera did not fire")

        val deadline = System.currentTimeMillis() + request.photoWaitMs
        while (System.currentTimeMillis() < deadline) {
            ptp.readInterruptEvent(20)
            val info = if (sony.mayHavePhoto()) ptp.getObjectInfo(SonyPtp.HANDLE_PHOTO_IN_RAM) else null
            if (info == null || info.compressedSize <= 0) {
                Thread.sleep(40)
                continue
            }
            if (info.objectFormat != PtpSession.FORMAT_EXIF_JPEG && info.objectFormat != 0) {
                // RAW (ARW) or other sidecar: pop it from the buffer without holding it in memory.
                Log.i(TAG, "PTP_SKIP_NON_JPEG fmt=0x${info.objectFormat.toString(16)} size=${info.compressedSize}")
                ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { _, _, _ -> })
                continue
            }
            val bytes = ptp.getObject(SonyPtp.HANDLE_PHOTO_IN_RAM, timeoutMs = 15000)
                ?: throw LocalizedException(R.string.capture_error_download, "photo download failed")
            if (!isJpeg(bytes)) {
                Log.w(TAG, "PTP_NOT_JPEG fmt=0x${info.objectFormat.toString(16)} size=${bytes.size}")
                continue
            }
            Log.i(TAG, "PTP_PHOTO_DOWNLOAD ${info.width}x${info.height} comp=${info.compressedSize} actual=${bytes.size}")
            return bytes
        }
        SonyTrouble.explain(sony.readAllExtProps() ?: sony.props, focused)?.let { throw it }
        throw LocalizedException(R.string.capture_error_no_jpeg, "no JPEG received from the camera")
    }
}
