package de.optibooth.camera

import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import de.optibooth.camera.driver.sony.SonyPtp
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import de.optibooth.ptp.PtpTransport
import de.optibooth.settings.LiveViewQuality
import de.optibooth.usb.UsbConnectException
import de.optibooth.usb.UsbLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Sony session loop against a fake USB link + PTP responder (real threads, short timings). */
class UsbCameraSessionTest {

    private companion object {
        const val LIVE_VIEW_EMPTY_MS = 3_000L
        const val RC_ACCESS_DENIED = 0x200F
    }

    private class Handle(val camera: FakePtpCamera, override val vendorId: Int) : UsbLink.Handle {
        override val productId = 0x0DA7
    }

    private inner class FakeLink : UsbLink {
        var vendorId = 0x054C
        @Volatile var present = true
        @Volatile var withoutPtp = false
        @Volatile var active: Handle? = null
        @Volatile private var onDetached: (() -> Unit)? = null
        val handles = CopyOnWriteArrayList<Handle>()
        val connects = CopyOnWriteArrayList<Boolean>() // userInitiated per call
        val closedByLoop = CopyOnWriteArrayList<Handle>()
        @Volatile var forceClosed = 0

        override fun connect(onResult: (Result<UsbLink.Handle>) -> Unit, onDetached: () -> Unit, userInitiated: Boolean) {
            this.onDetached = onDetached
            connects += userInitiated
            if (withoutPtp) {
                onResult(Result.failure(UsbConnectException.NoPtpInterface("camera")))
                return
            }
            if (!present) {
                onResult(Result.failure(UsbConnectException.NotFound()))
                return
            }
            val h = synchronized(this) { active ?: Handle(newCamera(), vendorId).also { active = it; handles += it } }
            onResult(Result.success(h))
        }

        override fun close() {
            forceClosed++
            synchronized(this) { active?.camera?.broken = true; active = null }
        }

        override fun closeIfActive(handle: UsbLink.Handle): Boolean = synchronized(this) {
            if (active !== handle) return false
            closedByLoop += handle
            handle.camera.broken = true
            active = null
            true
        }

        val rejected = CopyOnWriteArrayList<UsbLink.Handle>()
        override fun reject(handle: UsbLink.Handle) { rejected += handle }

        override fun unregister() = Unit
        override fun isPhysicallyConnected() = present
        override fun pluggedVendorId() = vendorId.takeIf { present }
        override fun openTransport(handle: UsbLink.Handle): PtpTransport = (handle as Handle).camera

        /** Cable pulled: the receiver force-closes, then notifies. */
        fun detach() {
            present = false
            synchronized(this) { active?.camera?.broken = true; active = null }
            onDetached?.invoke()
        }
    }

    @Volatile
    private var liveFrame: ByteArray = run {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(12) { 7 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        java.nio.ByteBuffer.allocate(8 + jpeg.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(8).putInt(jpeg.size).put(jpeg).array()
    }

    /** Hook to customize each new camera (e.g. to inject faults). */
    @Volatile
    private var onCommand: (FakePtpCamera.Command) -> Unit = {}

    /** The body answers but has no live view (menu, playback, mode switch, still starting up). */
    @Volatile
    private var liveViewBusy = false

    @Volatile
    private var haltNewCameras = false

    /** Focus mode the body reports; 0 = no properties at all. */
    @Volatile
    private var focusMode = 0

    /** A touched focus point left over from an earlier session. */
    private var holdsTouchFocus = false

    /** A point touched on the body during the session. */
    @Volatile
    private var bodyPoint = false

    @Volatile
    private var cancelsBeforePoint = 0

    private var deviceInfo = FakePtpCamera.deviceInfo("ILCE-7M4")

    /** The body does not know Sony's operations (other vendor, or a Sony in MTP mode). */
    private var plainPtp = false

    private fun newCamera() = FakePtpCamera().apply {
        halted = haltNewCameras
        responseCodeFor = { cmd ->
            val liveView = cmd.opcode == PtpSession.OP_GET_OBJECT_INFO && cmd.params.first() == SonyPtp.HANDLE_LIVE_VIEW
            when {
                liveView && liveViewBusy -> RC_ACCESS_DENIED
                plainPtp && cmd.opcode >= 0x9000 -> PtpSession.RC_OPERATION_NOT_SUPPORTED
                else -> PtpSession.RC_OK
            }
        }
        dataFor = { cmd ->
            onCommand(cmd)
            when {
                cmd.opcode == PtpSession.OP_GET_DEVICE_INFO -> deviceInfo
                cmd.opcode == SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo()
                cmd.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS && focusMode != 0 -> {
                    val held = controlCommands(SonyPtp.CTRL_AF_S1).lastOrNull() == SonyPtp.CTRL_DOWN
                    if (controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL).size > cancelsBeforePoint) bodyPoint = false
                    FakePtpCamera.sonyChoices(
                        mapOf(
                            SonyPtp.PROP_FOCUS_MODE to (focusMode to listOf(focusMode)),
                            SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED to ((if (bodyPoint && !held) 1 else 0) to emptyList())
                        )
                    )
                }
                cmd.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS && holdsTouchFocus -> FakePtpCamera.sonyTouchFocus(holds = true)
                cmd.opcode == PtpSession.OP_GET_OBJECT && cmd.params.first() == SonyPtp.HANDLE_LIVE_VIEW -> liveFrame
                else -> null
            }
        }
    }

    private lateinit var link: FakeLink
    private lateinit var provider: UsbCameraProvider
    private val states = CopyOnWriteArrayList<CameraState>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun setUp() {
        link = FakeLink()
        provider = UsbCameraProvider(
            link,
            displayName = "USB camera",
            timings = UsbCameraProvider.Timings(
                notFoundRetryMs = 40, errorRetryMs = 20, exposurePollMs = 60_000, usbModeGraceMs = 300, liveViewEmptyMs = LIVE_VIEW_EMPTY_MS
            )
        )
        provider.setLiveViewQuality(LiveViewQuality.LOW) // 10 ms frame delay: no busy spin
        scope.launch { provider.cameraState.collect { states += it } }
    }

    @After
    fun tearDown() {
        provider.stop()
        scope.cancel()
    }

    private fun awaitState(timeoutMs: Long = 5_000, what: String, pred: (CameraState) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!pred(provider.cameraState.value)) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("timeout waiting for $what, state=${provider.cameraState.value} history=$states")
            Thread.sleep(5)
        }
    }

    private fun awaitReady() = awaitState(what = "Ready") { it is CameraState.Ready }

    @Test
    fun handshakeReachesReady() {
        provider.start()
        awaitReady()
        assertEquals(CameraState.Ready("ILCE-7M4"), provider.cameraState.value)
    }

    @Test
    fun unknownCameraIsReadyWithoutLiveViewAndStaysConnected() {
        link.vendorId = 0x1234
        plainPtp = true
        deviceInfo = FakePtpCamera.deviceInfo("X1", "Acme", listOf(PtpSession.OP_INITIATE_CAPTURE))
        provider.start()
        awaitReady()

        assertEquals(CameraState.Ready("X1", CameraTraits(hasLiveView = false, support = CameraSupport.GENERIC)), provider.cameraState.value)
        Thread.sleep(LIVE_VIEW_EMPTY_MS * 5 / 4)
        assertEquals("missing live view must not count as an outage: $states", 1, link.handles.size)
        val focus = AtomicReference<FocusResult?>(null)
        val answered = CountDownLatch(1)
        provider.triggerFocus(0.5f, 0.5f) { focus.set(it); answered.countDown() }
        assertTrue(answered.await(2, TimeUnit.SECONDS))
        assertEquals(FocusResult.FIXED_FOCUS, focus.get())
    }

    @Test
    fun aKnownCameraInTheWrongUsbModeShowsItsVendorsMenuPath() {
        plainPtp = true // Sony in MTP mode: PTP answers, but nothing can release the shutter
        provider.start()

        var seen: CameraState.Error? = null
        awaitState(what = "wrong mode") { state -> (state as? CameraState.Error)?.also { seen = it } != null }
        val error = seen!!
        assertEquals(CameraErrorReason.USB_WRONG_MODE, error.reason)
        assertEquals(de.optibooth.R.string.booth_usb_wrong_mode_hint, error.hintRes)
        assertEquals("must not be picked before a real camera again", link.handles.first(), link.rejected.firstOrNull())
    }

    @Test
    fun aCameraThatSwitchesItsUsbModeByItselfShowsNoHint() {
        link.withoutPtp = true // ILCE-7M4 right after plugging in
        provider.start()
        Thread.sleep(150)
        assertEquals(CameraState.Connecting, provider.cameraState.value)
        link.withoutPtp = false

        awaitReady()
        assertTrue("the hint would flash up with every plug-in: $states", states.none { it is CameraState.Error })
    }

    @Test
    fun aCameraThatStaysInTheWrongUsbModeGetsTheHint() {
        link.withoutPtp = true
        provider.start()

        awaitState(what = "wrong mode hint") { it is CameraState.Error }
        assertEquals(CameraErrorReason.USB_WRONG_MODE, (provider.cameraState.value as CameraState.Error).reason)
    }

    @Test
    fun transportErrorEndsInReconnectWithAFreshConnection() {
        provider.start()
        awaitReady()
        val first = link.active!!

        first.camera.broken = true

        awaitState(what = "second session Ready") { it is CameraState.Ready && link.handles.size == 2 }
        assertTrue("loop released its own handle", first in link.closedByLoop)
        assertTrue(states.contains(CameraState.Disconnected))
    }

    @Test
    fun stalledEndpointsAreClearedInsteadOfFailingEveryReconnect() {
        haltNewCameras = true // left behind by a transfer that was cut off
        provider.start()
        awaitReady()

        assertEquals("must recover on the first connection, without replugging: $states", 1, link.handles.size)
        assertEquals(1, link.handles.first().camera.resets)
    }

    @Test
    fun aBodyThatBrieflyHasNoLiveViewKeepsItsSession() {
        liveViewBusy = true // right after the handshake, and longer than the old 40-frame limit
        provider.start()
        awaitReady()
        Thread.sleep(LIVE_VIEW_EMPTY_MS / 2)
        liveViewBusy = false
        val framesBefore = liveFramesServed()
        awaitState(what = "live view back") { liveFramesServed() > framesBefore + 2 }

        assertEquals("a busy body must not cost the connection: $states", 1, link.handles.size)
        assertFalse(states.dropWhile { it !is CameraState.Ready }.contains(CameraState.Disconnected))
    }

    @Test
    fun aLiveViewThatStaysAwayRenewsTheSession() {
        provider.start()
        awaitReady()
        liveViewBusy = true

        awaitState(timeoutMs = LIVE_VIEW_EMPTY_MS * 3, what = "second session") { link.handles.size >= 2 }
    }

    @Test
    fun aPauseDoesNotCountAsMissingLiveView() {
        provider.start()
        awaitReady()
        liveViewBusy = true
        Thread.sleep(LIVE_VIEW_EMPTY_MS / 4)
        provider.setLiveViewPaused(true)
        Thread.sleep(LIVE_VIEW_EMPTY_MS * 5 / 4)
        provider.setLiveViewPaused(false)
        Thread.sleep(LIVE_VIEW_EMPTY_MS / 4)
        liveViewBusy = false

        assertEquals("paused time was counted as an outage: $states", 1, link.handles.size)
    }

    private fun liveFramesServed(): Int =
        link.handles.sumOf { h -> h.camera.commands.count { it.opcode == PtpSession.OP_GET_OBJECT } }

    @Test
    fun anyThrowableIncludingOomRoutesToReconnectInsteadOfKillingTheProcess() {
        provider.start()
        awaitReady()
        val thrown = AtomicBoolean(false)
        onCommand = { cmd ->
            if (cmd.opcode == PtpSession.OP_GET_OBJECT && thrown.compareAndSet(false, true)) throw OutOfMemoryError("test")
        }

        awaitState(what = "Ready after OOM") { it is CameraState.Ready && link.handles.size == 2 }
        assertTrue(thrown.get())
    }

    @Test
    fun detachDuringHandshakeNeverPublishesReady() {
        onCommand = { cmd ->
            if (cmd.opcode == SonyPtp.OP_SDIO_CONNECT && cmd.params.first() == 3) link.detach()
        }
        provider.start()

        awaitState(what = "Disconnected after detach") { it == CameraState.Disconnected && link.connects.size >= 2 }
        Thread.sleep(100)
        assertFalse("stale loop published Ready: $states", states.any { it is CameraState.Ready })
        assertEquals(CameraState.Disconnected, provider.cameraState.value)
    }

    @Test
    fun forceReconnectLetsTheInFlightTransferFinishAndTheLoopCloseItsOwnHandle() {
        provider.start()
        awaitReady()
        val first = link.active!!
        val connectsBefore = link.connects.size
        first.camera.stallIn = true // e.g. a photo download in progress
        Thread.sleep(50)

        provider.forceReconnect()

        Thread.sleep(100)
        assertEquals(CameraState.Connecting, provider.cameraState.value)
        assertFalse("connection must not be pulled from under the transfer", first.camera.broken)
        assertEquals(0, link.forceClosed)

        first.camera.stallIn = false

        awaitState(what = "Ready on a fresh connection") { it is CameraState.Ready && link.handles.size == 2 }
        assertTrue(first in link.closedByLoop)
        assertEquals("explicit user action", true, link.connects.drop(connectsBefore).first())
    }

    @Test
    fun stopLetsTheInFlightTransferFinishAndClosesTheSession() {
        provider.start()
        awaitReady()
        val first = link.active!!
        first.camera.stallIn = true // live view frame on its way while the app goes to the background
        Thread.sleep(50)

        provider.stop()

        assertEquals("the UI must not wait for the transfer", CameraState.Disconnected, provider.cameraState.value)
        Thread.sleep(100)
        assertFalse("stop() cut the transfer off: stale bytes stay in the pipe", first.camera.broken)

        first.camera.stallIn = false

        awaitState(what = "loop closed its handle") { first in link.closedByLoop }
        assertEquals("session must end with CloseSession", PtpSession.OP_CLOSE_SESSION, first.camera.commands.last().opcode)
        assertEquals("stopped provider must stay disconnected", CameraState.Disconnected, provider.cameraState.value)
        assertEquals(1, link.handles.size)
    }

    @Test
    fun restartWhileThePreviousLoopIsStillClosingReachesReady() {
        provider.start()
        awaitReady()
        val first = link.active!!
        first.camera.stallIn = true
        Thread.sleep(50)

        provider.stop()
        provider.start() // quick return to the app
        Thread.sleep(50)
        assertEquals(CameraState.Connecting, provider.cameraState.value)
        first.camera.stallIn = false

        awaitState(what = "Ready on a fresh connection") { it is CameraState.Ready && link.handles.size == 2 }
        assertTrue(first in link.closedByLoop)
    }

    @Test
    fun stopAndStartRacingWithADyingSessionAlwaysReachReady() {
        // Stress test, no proof: the critical window (loop ends inside stop()) is too short to hit
        // reliably. Correctness rests on stop() and endSession() changing their state under one lock.
        repeat(60) { round ->
            provider.start()
            awaitState(what = "Ready in round $round") { it is CameraState.Ready }
            val camera = link.active?.camera
            val killer = Thread { camera?.broken = true }
            killer.start()
            if (round % 3 == 0) Thread.sleep(0, (round * 7_000) % 900_000)
            provider.stop()
            killer.join()
        }
    }

    @Test
    fun watchdogRecoveryIsNotAUserAction() {
        provider.start()
        awaitReady()
        val connectsBefore = link.connects.size

        provider.recoverStalled()

        awaitState(what = "Ready again") { it is CameraState.Ready && link.handles.size == 2 }
        assertEquals(false, link.connects.drop(connectsBefore).first())
    }

    @Test
    fun recoveryWithoutARunningLoopConnectsRightAway() {
        link.present = false
        provider.start()
        awaitState(what = "Disconnected") { it == CameraState.Disconnected }
        link.present = true

        provider.recoverStalled()

        awaitReady()
    }

    @Test
    fun pendingFocusAndDiagnosticsAreAnsweredWhenTheSessionDies() {
        provider.start()
        awaitReady()
        val camera = link.active!!.camera
        camera.stallIn = true
        Thread.sleep(50)
        val focus = AtomicReference<FocusResult?>(null)
        val diag = AtomicReference<String?>(null)
        val answered = CountDownLatch(2)
        provider.triggerFocus(0.5f, 0.5f) { focus.set(it); answered.countDown() }
        provider.requestDiagnostics { diag.set(it); answered.countDown() }

        camera.broken = true
        camera.stallIn = false

        assertTrue("callbacks orphaned", answered.await(5, TimeUnit.SECONDS))
        assertEquals(FocusResult.FAILED, focus.get())
        assertTrue(diag.get()!!.contains("disconnected", ignoreCase = true))
    }

    @Test
    fun supersededFocusRequestIsAnsweredWithFailed() {
        provider.start()
        awaitReady()
        val camera = link.active!!.camera
        camera.stallIn = true
        Thread.sleep(50)
        val first = AtomicReference<FocusResult?>(null)

        provider.triggerFocus(0.1f, 0.1f) { first.set(it) }
        provider.triggerFocus(0.9f, 0.9f) { }

        assertEquals(FocusResult.FAILED, first.get())
        camera.stallIn = false
    }

    /** Live-view object with a face as recorded from an ILCE-7M4. */
    private fun frameWithFace(): ByteArray {
        val data = javaClass.getResource("/sony_ilce7m4_focus_frames.hex")!!.readText().lines().first()
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray().copyOf(512)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(12) { 7 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        return java.nio.ByteBuffer.allocate(16 + data.size + jpeg.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(16 + data.size).putInt(jpeg.size).putInt(16).putInt(data.size).put(data).put(jpeg).array()
    }

    @Test
    fun aFaceFromTheLiveViewIsPublishedAndEndsWithTheSession() {
        liveFrame = frameWithFace()
        provider.start()
        awaitReady()
        awaitState(what = "face") { provider.faces.value.size == 1 }

        link.detach()
        awaitState(what = "face gone with the camera") { provider.faces.value.isEmpty() }
    }

    private fun halfPress() = link.active!!.camera.controlCommands(SonyPtp.CTRL_AF_S1).lastOrNull()

    @Test
    fun theFocusFollowsAFaceAndIsReleasedWithTheLiveView() {
        focusMode = SonyPtp.FOCUS_MODE_AF_C.toInt()
        liveFrame = frameWithFace()
        provider.start()
        awaitReady()
        awaitState(what = "half-pressed for the face") { halfPress() == SonyPtp.CTRL_DOWN }

        provider.setLiveViewPaused(true)
        awaitState(what = "released: nobody watches") { halfPress() == SonyPtp.CTRL_UP }
        provider.setLiveViewPaused(false)
        awaitState(what = "half-pressed again") { halfPress() == SonyPtp.CTRL_DOWN }

        val camera = link.active!!.camera
        provider.stop()
        awaitState(what = "released before the session ends, or the body keeps focusing") {
            camera.controlCommands(SonyPtp.CTRL_AF_S1).last() == SonyPtp.CTRL_UP
        }
    }

    @Test
    fun withoutContinuousAfTheFocusIsNotHeld() {
        focusMode = 2 // AF-S would keep the distance of the first moment
        liveFrame = frameWithFace()
        provider.start()
        awaitReady()
        awaitState(what = "face") { provider.faces.value.size == 1 }
        Thread.sleep(200)
        assertFalse(link.active!!.camera.controlCommands(SonyPtp.CTRL_AF_S1).contains(SonyPtp.CTRL_DOWN))
    }

    @Test
    fun aPointSetOnTheBodyGivesWayToTheFacesAndTheMarkStaysMeanwhile() {
        focusMode = SonyPtp.FOCUS_MODE_AF_C.toInt()
        val noFace = liveFrame
        val face = frameWithFace()
        liveFrame = face
        provider.start()
        awaitReady()
        awaitState(what = "half-pressed for the face") { halfPress() == SonyPtp.CTRL_DOWN }
        // As the ILCE-7M4 with a touched point: no faces while half-pressed, and it tells of the point only when released.
        cancelsBeforePoint = link.active!!.camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL).size
        bodyPoint = true
        liveFrame = noFace
        var gone = 0
        val watch = scope.launch(Dispatchers.Unconfined) { provider.faces.collect { if (it.isEmpty()) gone++ } }
        awaitState(what = "released after a futile search") { halfPress() == SonyPtp.CTRL_UP }
        liveFrame = face
        awaitState(what = "point cancelled") {
            link.active!!.camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL).size >= cancelsBeforePoint + 2
        }
        awaitState(what = "focus on the face again") { halfPress() == SonyPtp.CTRL_DOWN }
        watch.cancel()
        assertEquals("the mark blinked while the body searched", 0, gone)
    }

    @Test
    fun aTappedPointDecidesAloneUntilItIsCleared() {
        focusMode = SonyPtp.FOCUS_MODE_AF_C.toInt()
        provider.start()
        awaitReady()
        val focused = CountDownLatch(1)
        provider.triggerFocus(0.1f, 0.1f) { focused.countDown() }
        assertTrue(focused.await(5, TimeUnit.SECONDS))
        liveFrame = frameWithFace()
        awaitState(what = "face") { provider.faces.value.size == 1 }
        Thread.sleep(200)
        assertEquals("held on a point, the body hides the faces", SonyPtp.CTRL_UP, halfPress())
        provider.triggerFocus(null, null) {} // without a point
        awaitState(what = "faces decide again") { halfPress() == SonyPtp.CTRL_DOWN }
    }

    @Test
    fun aFocusPointLeftOnTheBodyIsDroppedOnConnect() {
        holdsTouchFocus = true
        provider.start()
        awaitReady()
        val camera = link.active!!.camera
        fun cancels() = camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL)
        awaitState(what = "touch focus cancelled") { cancels().size >= 2 }
        assertEquals("an old tap would decide where every photo is sharp", listOf<Int?>(SonyPtp.CTRL_DOWN, SonyPtp.CTRL_UP), cancels())
    }

    @Test
    fun aClearedFocusPointIsNotUsedForTheNextGuests() {
        provider.start()
        awaitReady()
        val camera = link.active!!.camera
        fun touches() = camera.commands.count { it.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && it.params.first() == SonyPtp.CTRL_REMOTE_TOUCH }
        fun shoot() = scope.launch(Dispatchers.IO) { runCatching { provider.captureRawShot(useAf = true, onAfState = {}, onShutterFired = {}) } }
        fun shutters() = camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).count { it == SonyPtp.CTRL_DOWN }
        fun awaitShutters(n: Int) {
            val deadline = System.currentTimeMillis() + 10_000
            while (shutters() < n) {
                assertTrue("shutter $n not released", System.currentTimeMillis() < deadline)
                Thread.sleep(5)
            }
        }
        val focused = CountDownLatch(1)
        provider.triggerFocus(0.1f, 0.1f) { focused.countDown() }
        assertTrue(focused.await(5, TimeUnit.SECONDS))
        assertEquals(1, touches())

        provider.clearFocusPoint()
        val shot = shoot()
        awaitShutters(1)
        shot.cancel()

        assertEquals("the camera must choose the focus again", 1, touches())
    }

    @Test
    fun theLiveViewKeepsRunningWhileTheBodySearchesTheFocus() {
        provider.start()
        awaitReady()
        val before = AtomicReference(0)
        val answered = CountDownLatch(1)
        val focusing = AtomicBoolean(false)
        onCommand = { cmd ->
            if (cmd.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && cmd.params.first() == SonyPtp.CTRL_AF_S1 && focusing.compareAndSet(false, true)) before.set(liveFramesServed())
        }
        provider.triggerFocus(0.5f, 0.5f) { answered.countDown() } // this body never confirms: full timeout
        assertTrue(answered.await(5, TimeUnit.SECONDS))
        val served = liveFramesServed() - before.get()
        assertTrue("the picture froze during the focus: only $served frames in 1.5 s", served > 15)
    }

    @Test
    fun aPhotoAskedForWithoutACameraFailsAtOnceAndIsNotTakenLater() {
        provider.start()
        awaitReady()
        link.detach()
        val failure = runBlocking { runCatching { withTimeout(1_000) { provider.captureRawShot(useAf = false, onAfState = {}, onShutterFired = {}) } }.exceptionOrNull() }
        assertTrue("got $failure", failure is de.optibooth.core.LocalizedException)
        link.present = true
        awaitReady()
        Thread.sleep(200)
        assertEquals("nobody is posing any more", 0, link.active!!.camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).count { it == SonyPtp.CTRL_DOWN })
    }
}
