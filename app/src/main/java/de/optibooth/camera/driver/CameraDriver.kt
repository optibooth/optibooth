package de.optibooth.camera.driver

import de.optibooth.camera.AfUpdate
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraLooks
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState
import de.optibooth.camera.FocusArea
import de.optibooth.camera.FocusProblem
import de.optibooth.settings.CameraLook
import de.optibooth.settings.SkinSmoothing

/**
 * Speaks one camera protocol over an open PTP session. Lives as long as the session and is called
 * from the session thread only, so implementations need no locking and may block.
 *
 * [de.optibooth.ptp.PtpTransportException] must pass through: it tells the session loop that the
 * USB stream is broken and the connection has to be renewed.
 */
interface CameraDriver {
    val hasLiveView: Boolean

    /** False: the body focuses on its own, a tap in the viewfinder has no effect. */
    val hasRemoteFocus: Boolean

    /**
     * [showFrame] fetches and shows one live-view frame. A driver that waits for the body (focus)
     * calls it meanwhile, or the viewfinder stands still.
     */
    fun onWaiting(showFrame: () -> Unit) {}

    /** Vendor handshake, right after OpenSession. */
    fun open()

    /** @param original full resolution, or the smallest transfer the body offers. */
    fun setDownloadQuality(original: Boolean) {}

    /** Next live-view JPEG, or null if the body has none right now. */
    fun liveViewFrame(): ByteArray? = null

    /** Faces the body follows in the last [liveViewFrame]; empty if it sees none or does not tell. */
    val faces: List<FocusArea> get() = emptyList()

    /** Why [liveViewFrame] returned null, for the log. */
    val liveViewStatus: String get() = ""

    /** @return true once the focus is confirmed. */
    fun focus(point: FocusPoint?): Boolean = false

    /**
     * Keeps the focus on the [faces] until switched off again, so that they report whether they are
     * sharp. Called with every live-view frame; must be cheap when nothing changes.
     *
     * @return the body is being kept focusing now
     */
    fun followFocus(active: Boolean): Boolean = false

    /**
     * Corrects settings on the body that keep it from focusing on faces. Called regularly, because
     * they can be changed there at any time.
     *
     * @param pointWanted the tapped point is in use; otherwise the body must let go of any point
     * @return what the operator has to change
     */
    fun checkFocusSettings(pointWanted: Boolean): Set<FocusProblem> = emptySet()

    /** Hands the choice of the focus point back to the body after [focus] or a shot with a point. */
    fun clearFocusPoint() {}

    /** Takes one photo and returns its JPEG; throws if there is none. */
    fun capture(request: ShotRequest): ByteArray

    /** [burst] works on this body. Known after [open]. */
    val canBurst: Boolean get() = false

    /** Several photos a second for [durationMs], small enough to arrive while it runs; none stays on the card. */
    fun burst(request: ShotRequest, durationMs: Long, onPhoto: (ByteArray) -> Unit) {
        throw UnsupportedOperationException("no burst")
    }

    /** Housekeeping after a photo was handed over; the next guest is not waiting yet. */
    fun afterCapture() {}

    /** Current exposure and the values the body accepts; null if it cannot be read. */
    fun readExposure(): ExposureState? = null

    fun setExposure(param: ExposureParam, value: Long) {}

    /** Looks the body can develop itself. Known after [open]. */
    val looks: CameraLooks get() = CameraLooks.NONE

    /** null = leave it as it is set on the body. */
    fun setLook(look: CameraLook?, skin: SkinSmoothing?) {}

    /** Battery, temperature and memory card. Called every few seconds, right after [readExposure]. */
    fun readHealth(): CameraHealth = CameraHealth.UNKNOWN

    /** Protocol details for the operator's diagnostics panel. */
    fun diagnostics(): String = ""
}

/** Normalized position in the viewfinder (0..1, origin top left). */
data class FocusPoint(val x: Float, val y: Float)

class ShotRequest(
    /** False: release at once, without waiting for the focus. */
    val useAf: Boolean,
    val focusPoint: FocusPoint?,
    /** Start and result of the focusing, the result before the release. Not called without [useAf] or remote focus. */
    val onAfState: (AfUpdate) -> Unit,
    /** Called right when the shutter is released (flash and sound of the booth). */
    val onShutterFired: () -> Unit,
    /** How long to wait for the photo after the release. */
    val photoWaitMs: Long
)
