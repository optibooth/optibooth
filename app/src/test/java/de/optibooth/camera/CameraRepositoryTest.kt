package de.optibooth.camera

import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import android.content.BroadcastReceiver
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoQuality
import de.optibooth.storage.PhotoStorage
import de.optibooth.storage.PublicGallery
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import de.optibooth.render.CollageConfig
import de.optibooth.render.OverlayRenderer

@OptIn(ExperimentalCoroutinesApi::class)
class CameraRepositoryTest {

    private lateinit var tempDir: File
    private lateinit var testContext: ContextWrapper
    private lateinit var primaryProvider: FakeCameraProvider
    private lateinit var secondaryProvider: FakeCameraProvider

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("repo_test").toFile()
        testContext = object : ContextWrapper(null) {
            override fun getFilesDir(): File = tempDir
            override fun getApplicationContext(): android.content.Context = this
            override fun getPackageName(): String = "de.optibooth"
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? = null
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, flags: Int): Intent? = null
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: android.os.Handler?): Intent? = null
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: android.os.Handler?, flags: Int): Intent? = null
            override fun unregisterReceiver(receiver: BroadcastReceiver?) {}
            override fun getSystemService(name: String): Any? = null
        }
        primaryProvider = FakeCameraProvider(
            CameraProviderInfo("sony_ptp", "Sony", requiresUsb = true, requiresCameraPermission = false, kind = CameraKind.USB_PTP, priority = 0)
        )
        secondaryProvider = FakeCameraProvider(
            CameraProviderInfo("onboard_front", "Front", requiresUsb = false, requiresCameraPermission = true, kind = CameraKind.FRONT, priority = 10)
        )
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createRepo(dispatcher: kotlinx.coroutines.CoroutineDispatcher): CameraRepository {
        val dispatchers = object : DispatcherProvider {
            override val main = dispatcher
            override val mainImmediate = dispatcher
            override val io = dispatcher
            override val default = dispatcher
        }
        return CameraRepository(
            context = testContext,
            providers = listOf(primaryProvider, secondaryProvider),
            storage = PhotoStorage(tempDir, NoGallery),
            overlayRenderer = OverlayRenderer(testContext),
            dispatchers = dispatchers
        )
    }

    @Test
    fun setProviderSwitchesActiveProviderAndForwardsQuality() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.setDownloadQuality(false)
        repo.setLiveViewQuality(LiveViewQuality.FULL)
        repo.start("sony_ptp")
        advanceUntilIdle()

        assertTrue(primaryProvider.started)
        assertEquals("sony_ptp", repo.activeProviderInfo.value.id)

        repo.setProvider("onboard_front")
        advanceUntilIdle()

        assertFalse(primaryProvider.started)
        assertTrue(secondaryProvider.started)
        assertEquals("onboard_front", repo.activeProviderInfo.value.id)
        assertEquals(false, secondaryProvider.lastOriginalQuality)
        assertEquals(LiveViewQuality.FULL, secondaryProvider.lastLiveViewQuality)

        repo.stop()
    }

    @Test
    fun capturePhotoFailsWhenCameraDisconnected() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()

        val events = repo.capturePhoto(frameId = "none").toList()
        assertEquals(1, events.size)
        val completed = events.single() as CaptureEvent.Completed
        assertTrue(completed.result.isFailure)

        repo.stop()
    }

    @Test
    fun capturePhotoSingleShotEmitsAfShutterAndSavesFile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()

        val events = repo.capturePhoto(
            frameId = "none",
            mirrorPhoto = false,
            mode = CaptureMode.SINGLE,
            quality = PhotoQuality.FULL,
            outputFormat = OutputFormat.JPEG
        ).toList()

        assertTrue(events.any { it is CaptureEvent.AfState })
        assertTrue(events.any { it is CaptureEvent.ShutterFired })
        val completed = events.last() as CaptureEvent.Completed
        assertTrue(completed.result.isSuccess)
        val savedFile = completed.result.getOrThrow()
        assertTrue(savedFile.exists())
        assertEquals(1, repo.savedPhotoCount.value)

        repo.stop()
    }

    @Test
    fun capturePhotoMultiShotEmitsShotProgressAndInterShotCountdown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()

        val events = repo.capturePhoto(
            frameId = "none",
            mirrorPhoto = false,
            mode = CaptureMode.COLLAGE_3,
            quality = PhotoQuality.LOW,
            interShotSec = 1
        ).toList()

        val progresses = events.filterIsInstance<CaptureEvent.ShotProgress>()
        assertEquals(listOf(1, 2, 3), progresses.map { it.index })
        assertEquals("every photo of a collage must focus anew", listOf(true, true, true), primaryProvider.afRequested)
        assertEquals("a tapped focus point must last for the whole collage and end with it", listOf(3), primaryProvider.clearedAfterShots)
        assertTrue(events.any { it is CaptureEvent.InterShotCountdown && it.seconds == 1 })
        assertTrue(events.any { it is CaptureEvent.InterShotCountdown && it.seconds == null })
        assertTrue(events.last() is CaptureEvent.Completed)

        // Verify captureBusy is released after multi-shot completion/failure on JVM
        val followUp = repo.capturePhoto(
            frameId = "none",
            mirrorPhoto = false,
            mode = CaptureMode.SINGLE,
            quality = PhotoQuality.FULL
        ).toList()
        assertTrue((followUp.last() as CaptureEvent.Completed).result.isSuccess)

        repo.stop()
    }

    @Test
    fun aFailedPhotoOfACollageIsRepeatedAndTheEarlierOnesAreKept() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.failAttempts[2] = IllegalStateException("no focus")
        repo.start("sony_ptp")
        advanceUntilIdle()

        val events = repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).toList()

        assertEquals("only the failed photo is taken again", listOf(1, 2, 2, 3), events.filterIsInstance<CaptureEvent.ShotProgress>().map { it.index })
        assertEquals(listOf(CaptureEvent.ShotFailed(2)), events.filterIsInstance<CaptureEvent.ShotFailed>())
        val failedAt = events.indexOf(CaptureEvent.ShotFailed(2))
        assertEquals("guests need time to pose again", CaptureEvent.InterShotCountdown(3), events.drop(failedAt).first { it is CaptureEvent.InterShotCountdown })
        repo.stop()
    }

    @Test
    fun aCollageEndsWhenTheSamePhotoKeepsFailingOrTheFirstOneFails() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        val broken = IllegalStateException("card only")
        (2..10).forEach { primaryProvider.failAttempts[it] = broken }
        repo.start("sony_ptp")
        advanceUntilIdle()

        suspend fun collage() = repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).toList()
        val keepsFailing = collage()
        assertEquals("two more tries", listOf(1, 2, 2, 2), keepsFailing.filterIsInstance<CaptureEvent.ShotProgress>().map { it.index })
        assertEquals(broken, (keepsFailing.last() as CaptureEvent.Completed).result.exceptionOrNull())

        assertEquals("the photo that worked is not lost", listOf(CaptureEvent.ShotsKept(1)), keepsFailing.filterIsInstance<CaptureEvent.ShotsKept>())
        assertEquals(1, repo.listPhotos().size)

        val first = collage()
        assertEquals("nothing to lose yet: the reason is told right away", listOf(1), first.filterIsInstance<CaptureEvent.ShotProgress>().map { it.index })
        assertEquals(broken, (first.last() as CaptureEvent.Completed).result.exceptionOrNull())
        repo.stop()
    }

    @Test
    fun aCollageBrokenOffKeepsItsPhotosOnlyIfNobodyCancelledIt() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        suspend fun breakOffAtTheSecondPhoto(keep: Boolean) {
            val job = launch {
                repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).collect {
                    if (it is CaptureEvent.InterShotCountdown && it.seconds != null) {
                        if (keep) repo.keepShotsWhenCancelled()
                        throw kotlinx.coroutines.CancellationException("left")
                    }
                }
            }
            job.join()
            advanceUntilIdle()
        }
        breakOffAtTheSecondPhoto(keep = false)
        assertEquals("a guest who cancels does not want the photos", 0, repo.listPhotos().size)
        breakOffAtTheSecondPhoto(keep = true)
        assertEquals("the guests were only interrupted", 1, repo.listPhotos().size)
        repo.stop()
    }

    @Test
    fun aCollageEndsWhenAnotherCameraTakesOverWhileItWaits() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        secondaryProvider.cameraState.value = CameraState.Ready("Front")
        val lost = IllegalStateException("cable")
        primaryProvider.failAttempts[2] = lost
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        val events = mutableListOf<CaptureEvent>()
        repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).collect {
            events += it
            if (it is CaptureEvent.ShotFailed) repo.setProvider(secondaryProvider.info.id)
        }
        assertEquals("no further try on the stopped camera", listOf(1, 2), events.filterIsInstance<CaptureEvent.ShotProgress>().map { it.index })
        assertEquals(lost, (events.last() as CaptureEvent.Completed).result.exceptionOrNull())

        // Changed during the countdown of the retry: it must not stay on the screen.
        primaryProvider.failAttempts[4] = lost
        repo.setProvider(primaryProvider.info.id)
        events.clear()
        repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).collect {
            events += it
            if (it is CaptureEvent.InterShotCountdown && it.seconds == 2) repo.setProvider(secondaryProvider.info.id)
        }
        assertEquals(CaptureEvent.InterShotCountdown(null), events.last { it is CaptureEvent.InterShotCountdown })
        assertEquals(lost, (events.last() as CaptureEvent.Completed).result.exceptionOrNull())
        repo.stop()
    }

    @Test
    fun mosaicWithGridOneCapturesOneShotThroughTheCollagePath() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()

        for (mode in listOf(CaptureMode.SHAPE_HEART, CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR)) {
            val events = repo.capturePhoto(
                frameId = "none",
                mirrorPhoto = false,
                mode = mode,
                quality = PhotoQuality.LOW,
                collageConfig = CollageConfig(footerText = "", mosaicGrid = 1),
                interShotSec = 1
            ).toList()

            // The single-photo path emits no ShotProgress; the collage path reports exactly one shot.
            val progresses = events.filterIsInstance<CaptureEvent.ShotProgress>()
            assertEquals("$mode", listOf(1 to 1), progresses.map { it.index to it.total })
            assertFalse("$mode", events.any { it is CaptureEvent.InterShotCountdown })
            assertTrue("$mode", events.last() is CaptureEvent.Completed)
        }

        repo.stop()
    }

    @Test
    fun theCameraHearsBeforeEveryFurtherCollagePhoto() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 2).toList()
        assertEquals("once per photo, in the last second only", listOf(1, 2), primaryProvider.announcedAfterShots)
        repo.stop()
    }

    @Test
    fun interShotCountdownResetsToFullDurationOnPauseAndResume() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.capturePhoto(
            frameId = "none",
            mirrorPhoto = false,
            mode = CaptureMode.COLLAGE_3,
            quality = PhotoQuality.LOW,
            interShotSec = 3
        ).test {
            // Wait for first inter-shot countdown at the full duration (3)
            var firstFullSeen = false
            while (!firstFullSeen) {
                val ev = awaitItem()
                if (ev is CaptureEvent.InterShotCountdown && ev.seconds == 3) firstFullSeen = true
                if (ev is CaptureEvent.Completed) fail("Completed before inter-shot countdown")
            }

            // Wait for countdown to progress past 3 (e.g. 2)
            var sawTwo = false
            while (!sawTwo) {
                val ev = awaitItem()
                if (ev is CaptureEvent.InterShotCountdown && ev.seconds == 2) sawTwo = true
            }

            // Pause - next relevant InterShotCountdown should be the full duration (3)
            repo.setCapturePaused(true)
            var sawResetToFull = false
            while (!sawResetToFull) {
                val ev = awaitItem()
                if (ev is CaptureEvent.InterShotCountdown && ev.seconds == 3) sawResetToFull = true
            }
            assertTrue(sawResetToFull)

            // Resume - countdown restarts from 3
            repo.setCapturePaused(false)
            var sawRestartAtFull = false
            while (!sawRestartAtFull) {
                val ev = awaitItem()
                if (ev is CaptureEvent.InterShotCountdown && ev.seconds == 3) sawRestartAtFull = true
            }
            assertTrue(sawRestartAtFull)
            cancelAndIgnoreRemainingEvents()
        }

        repo.stop()
    }

    @Test
    fun aPauseInTheLastMomentOfTheCountdownIsKept() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.capturePhoto(frameId = "none", mirrorPhoto = false, mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 1).test {
            while (true) { val ev = awaitItem(); if (ev is CaptureEvent.InterShotCountdown && ev.seconds == 1) break }
            testScheduler.advanceTimeBy(850) // a countdown second lasts 900 ms
            repo.setCapturePaused(true)
            testScheduler.advanceTimeBy(5_000)
            assertEquals("stays on the countdown with its resume button", CaptureEvent.InterShotCountdown(1), awaitItem())
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
        repo.stop()
    }

    @Test
    fun requestRetakeLastShotDropsCapturedShotAndRepeatsSameIndex() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.capturePhoto(
            frameId = "none",
            mirrorPhoto = false,
            mode = CaptureMode.COLLAGE_3,
            quality = PhotoQuality.LOW,
            interShotSec = 3
        ).test {
            // Wait for the first ShotProgress(1,3)
            var progressCountForOne = 0
            var sawInterShot = false
            var retakeRequested = false
            var sawShotRetaken = false
            var sawSecondProgressForOne = false

            while (!sawSecondProgressForOne) {
                val ev = awaitItem()
                when (ev) {
                    is CaptureEvent.ShotProgress -> {
                        if (ev.index == 1) {
                            progressCountForOne++
                            if (progressCountForOne >= 2) sawSecondProgressForOne = true
                        } else if (ev.index > 1) {
                            fail("Unexpected ShotProgress index=${ev.index} before retake re-emission")
                        }
                    }
                    is CaptureEvent.InterShotCountdown -> {
                        if (!retakeRequested && ev.seconds != null) {
                            sawInterShot = true
                            repo.requestRetakeLastShot()
                            retakeRequested = true
                        }
                    }
                    is CaptureEvent.ShotRetaken -> {
                        sawShotRetaken = true
                        assertEquals(1, ev.index)
                    }
                    is CaptureEvent.Completed -> fail("Completed before retake took effect")
                    else -> {}
                }
            }

            assertTrue(sawInterShot)
            assertTrue(sawShotRetaken)
            assertEquals(2, progressCountForOne)
            cancelAndIgnoreRemainingEvents()
        }

        repo.stop()
    }

    @Test
    fun wakeUpIfStaleForcesReconnectWhenActiveProviderNotReady() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()

        // Simulate the Sony provider being disconnected after a background/USB stall.
        primaryProvider.cameraState.value = CameraState.Disconnected
        primaryProvider.forceReconnectCount = 0

        repo.wakeUpIfStale()
        advanceUntilIdle()

        assertEquals(1, primaryProvider.forceReconnectCount)
        repo.stop()
    }

    @Test
    fun wakeUpIfStaleIsNoOpWhenActiveProviderIsReady() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()
        primaryProvider.forceReconnectCount = 0

        repo.wakeUpIfStale()
        advanceUntilIdle()

        assertEquals(0, primaryProvider.forceReconnectCount)
        repo.stop()
    }

    @Test
    fun wakeUpIfStaleBeforeStartIsNoOp() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        // Never call start() — the repository must not touch providers in this state.
        repo.wakeUpIfStale()
        advanceUntilIdle()

        assertEquals(0, primaryProvider.forceReconnectCount)
        assertFalse(primaryProvider.started)
    }

    @Test
    fun wakeUpIfStaleOnlyAffectsTheActiveProvider() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.setProvider("onboard_front")
        advanceUntilIdle()

        secondaryProvider.cameraState.value = CameraState.Disconnected
        primaryProvider.forceReconnectCount = 0
        secondaryProvider.forceReconnectCount = 0

        repo.wakeUpIfStale()
        advanceUntilIdle()

        assertEquals(0, primaryProvider.forceReconnectCount)
        assertEquals(1, secondaryProvider.forceReconnectCount)
        repo.stop()
    }

    @Test
    fun triggerFocusAndDiagnosticsBridgeToProvider() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()

        assertEquals(FocusResult.SUCCESS, repo.triggerFocus(0.3f, 0.7f))
        assertEquals("diag-ok", repo.requestDiagnostics())

        repo.stop()
    }

    @Test
    fun aTapWithoutAPhotoGivesTheFocusBackToTheFaces() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        repo.start("sony_ptp")
        repo.triggerFocus(0.3f, 0.7f)
        advanceTimeBy(CameraRepository.FOCUS_POINT_MS - 1_000)
        assertEquals("the tap must still count for a photo after the longest countdown", 0, primaryProvider.clearedAfterShots.size)
        advanceTimeBy(2_000)
        assertEquals("the point would keep the camera from focusing on the next guests", 1, primaryProvider.clearedAfterShots.size)
        repo.stop()
    }

    @Test
    fun theFocusButtonSetsNoPoint() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        repo.start("sony_ptp")
        repo.triggerFocus()
        assertEquals("a point in the center would outrank the faces", listOf<Pair<Float?, Float?>>(null to null), primaryProvider.focusedAt)
        repo.stop()
    }

    @Test
    fun unansweredFocusAndDiagnosticsTimeOutInsteadOfHanging() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()
        primaryProvider.silentCallbacks = true

        assertEquals(FocusResult.FAILED, repo.triggerFocus(0.5f, 0.5f))
        assertTrue(repo.requestDiagnostics().contains("timeout"))

        repo.stop()
    }

    @Test
    fun watchdogRecoversProlongedConnectingButNotInBackground() {
        assertFalse(LiveViewWatchdog.isConnectingStuck(LiveViewWatchdog.CONNECTING_STALL_MS - 1, inBackground = false))
        assertTrue(LiveViewWatchdog.isConnectingStuck(LiveViewWatchdog.CONNECTING_STALL_MS, inBackground = false))
        assertFalse(LiveViewWatchdog.isConnectingStuck(10 * LiveViewWatchdog.CONNECTING_STALL_MS, inBackground = true))
    }

    @Test
    fun repositoryIsRestartableAfterStop() = runTest {
        // Regression: stop() cancelled the singleton's scope for good, so after an Activity
        // finish + relaunch in the same process camera state never reached the UI again.
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()
        repo.stop()
        advanceUntilIdle()

        repo.start("sony_ptp")
        advanceUntilIdle()
        primaryProvider.cameraState.value = CameraState.Ready("A7 IV")
        advanceUntilIdle()

        assertTrue(primaryProvider.started)
        assertEquals(CameraState.Ready("A7 IV"), repo.cameraState.value)
        repo.stop()
    }

    @Test
    fun backgroundReleasesCameraAndForegroundRestartsIt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.setInForeground(false)
        assertFalse(primaryProvider.started)

        repo.setInForeground(true)
        assertTrue(primaryProvider.started)
        repo.stop()
    }

    @Test
    fun theCameraIsReleasedOnceASessionLeftInTheBackgroundEnds() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        primaryProvider.cameraState.value = CameraState.Ready("Sony A7IV")
        primaryProvider.delayPauseBetweenShots = true
        repo.start("sony_ptp")
        advanceUntilIdle()

        val session = launch { repo.capturePhoto(frameId = "none", mode = CaptureMode.COLLAGE_3, quality = PhotoQuality.LOW, interShotSec = 2).collect {} }
        runCurrent()
        repo.setInForeground(false)
        assertTrue("not in the middle of a photo", primaryProvider.started)
        session.cancel()
        advanceUntilIdle()
        assertFalse("other apps need the camera, and Android takes it away anyway", primaryProvider.started)

        repo.setInForeground(true)
        assertTrue(primaryProvider.started)
        repo.stop()
    }

    @Test
    fun leftBeforeTheCameraStartedItWaitsForTheReturn() = runTest {
        val repo = createRepo(StandardTestDispatcher(testScheduler))
        repo.setInForeground(false)
        repo.start("sony_ptp")
        advanceUntilIdle()
        assertFalse(primaryProvider.started)
        repo.setInForeground(true)
        assertTrue(primaryProvider.started)
        repo.stop()
    }

    @Test
    fun liveViewPauseIsForwardedAndSurvivesProviderSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = createRepo(dispatcher)
        repo.start("sony_ptp")
        advanceUntilIdle()

        repo.setLiveViewPaused(true)
        assertTrue(primaryProvider.pausedFlag)

        repo.setProvider("onboard_front")
        assertTrue(secondaryProvider.pausedFlag)
        repo.stop()
    }

    @Test
    fun readBoundedRejectsOversizedInput() {
        val small = CameraRepository.readBounded(java.io.ByteArrayInputStream(ByteArray(1000)), 2000)
        assertEquals(1000, small.size)
        try {
            CameraRepository.readBounded(java.io.ByteArrayInputStream(ByteArray(3000)), 2000)
            fail("expected size limit")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    private object NoGallery : PublicGallery {
        override fun export(displayName: String, mimeType: String, write: (java.io.OutputStream) -> Unit) = Unit
        override fun delete(displayName: String) = Unit
        override fun deleteAll() = Unit
    }

    private class FakeCameraProvider(override val info: CameraProviderInfo) : CameraProvider {
        override val cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
        override val liveViewBitmap = MutableStateFlow<Bitmap?>(null)
        override val exposureSummary = MutableStateFlow<String?>(null)

        var started = false
        var lastOriginalQuality: Boolean? = null
        var lastLiveViewQuality: LiveViewQuality? = null
        var forceReconnectCount: Int = 0
        val afRequested = mutableListOf<Boolean>()
        /** Attempts (1-based, over the whole test) that fail. */
        val failAttempts = mutableMapOf<Int, Exception>()
        /** Photos taken when the focus point was cleared, one entry per call. */
        val clearedAfterShots = mutableListOf<Int>()
        override fun clearFocusPoint() { clearedAfterShots += afRequested.size }

        var pausedFlag = false
        override fun setLiveViewPaused(paused: Boolean) { pausedFlag = paused }

        override fun start() { started = true }
        override fun stop() { started = false }
        override fun forceReconnect() { forceReconnectCount++ }
        override fun setDownloadQuality(original: Boolean) { lastOriginalQuality = original }
        override fun setLiveViewQuality(quality: LiveViewQuality) { lastLiveViewQuality = quality }
        /** Simulates a session that ended without answering (orphaned callback). */
        var silentCallbacks = false
        val focusedAt = mutableListOf<Pair<Float?, Float?>>()
        override fun triggerFocus(xNorm: Float?, yNorm: Float?, onResult: (FocusResult) -> Unit) {
            focusedAt += xNorm to yNorm
            if (!silentCallbacks) onResult(FocusResult.SUCCESS)
        }
        override fun requestDiagnostics(onResult: (String) -> Unit) {
            if (!silentCallbacks) onResult("diag-ok")
        }
        /** Photos taken so far at every announcement of the next one. */
        val announcedAfterShots = mutableListOf<Int>()
        override fun expectPhotoSoon() { announcedAfterShots += afRequested.size }

        var delayPauseBetweenShots: Boolean = false
        override suspend fun pauseBetweenShots(durationMs: Long) {
            if (delayPauseBetweenShots) kotlinx.coroutines.delay(durationMs)
        }

        override suspend fun captureRawShot(
            useAf: Boolean,
            onAfState: (AfUpdate) -> Unit,
            onShutterFired: () -> Unit
        ): ByteArray {
            afRequested += useAf
            failAttempts[afRequested.size]?.let { throw it }
            onAfState(AfUpdate(true))
            onShutterFired()
            return byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        }
    }
}
