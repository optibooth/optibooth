package de.optibooth.ui

import de.optibooth.settings.PhotoLook
import de.optibooth.core.LocalizedException
import org.junit.Assert.assertNotNull

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import de.optibooth.R
import de.optibooth.audio.SoundFeedback
import de.optibooth.camera.CameraKind
import de.optibooth.camera.CameraProviderInfo
import de.optibooth.camera.CameraState
import de.optibooth.camera.CameraTraits
import de.optibooth.camera.CaptureEvent
import de.optibooth.render.CollageConfig
import de.optibooth.render.CollageSlotData
import de.optibooth.render.FrameAssignment
import de.optibooth.camera.FocusArea
import de.optibooth.camera.FocusResult
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.camera.CameraController
import de.optibooth.collage.CollageService
import de.optibooth.storage.PhotoLibrary
import de.optibooth.collage.CollageEditorConfig
import de.optibooth.collage.CollageEditorSnapshot
import de.optibooth.render.CollagePreviewResult
import de.optibooth.collage.CollageSlotState
import de.optibooth.collage.ResolvedSource
import de.optibooth.core.DispatcherProvider
import de.optibooth.share.PhotoServerFactory
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.SettingsRepository
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.share.LanNetworkMonitor
import de.optibooth.share.LocalPhotoServer
import de.optibooth.share.NoLanNetworkMonitor
import de.optibooth.share.RemoteShutterState
import de.optibooth.share.RemoteShutterStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class OptiboothViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var tempDir: File
    private lateinit var fakeRepo: FakeCameraRepository
    private lateinit var fakeSettings: FakeSettingsRepository
    private lateinit var fakeSound: FakeSoundFeedback
    private lateinit var viewModel: OptiboothViewModel
    private var nowMs = 1_000_000L
    private lateinit var testDispatchers: DispatcherProvider

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tempDir = Files.createTempDirectory("vm_test").toFile()
        fakeRepo = FakeCameraRepository(tempDir)
        fakeSettings = FakeSettingsRepository()
        fakeSound = FakeSoundFeedback()
        testDispatchers = object : DispatcherProvider {
            override val main = testDispatcher
            override val mainImmediate = testDispatcher
            override val io = testDispatcher
            override val default = testDispatcher
        }
        viewModel = newViewModel()
    }

    private val fakeLog = mutableListOf("first", "second")
    private var crash: de.optibooth.diagnostics.CrashReport? = null
    private val fakeDiagnostics = object : de.optibooth.diagnostics.Diagnostics by de.optibooth.diagnostics.NoDiagnostics {
        override fun recentLog(maxLines: Int) = fakeLog.toList()
        override fun clearLog() = fakeLog.clear()
        override fun latestCrash() = crash
        override fun consumeUnseenCrash() = crash != null
    }

    /** What the frames page of the web server reports. */
    private var framesPage: suspend (String?) -> Unit = {}

    private fun newViewModel(lanNetwork: LanNetworkMonitor = NoLanNetworkMonitor) = OptiboothViewModel(
            diagnostics = fakeDiagnostics,
            camera = fakeRepo,
            library = fakeRepo,
            collages = fakeRepo,
            frames = fakeRepo.overlayRenderer,
            settingsStore = fakeSettings,
            photoServerFactory = PhotoServerFactory { onFramesUpdated, getActiveFrameId ->
                framesPage = onFramesUpdated
                LocalPhotoServer(
                    photosDir = { tempDir },
                    overlayRenderer = fakeRepo.overlayRenderer,
                    onFramesUpdated = onFramesUpdated,
                    getActiveFrameId = getActiveFrameId,
                    port = 0
                )
            },
            soundFeedback = fakeSound,
            lanNetwork = lanNetwork,
            frameCoordinator = FramePreviewCoordinator(fakeRepo.overlayRenderer, testDispatchers),
            dispatchers = testDispatchers,
            clock = { nowMs }
        )

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        tempDir.deleteRecursively()
    }

    @Test
    fun aFreshInstallStartsWithTheSetupAndAsksForNothingBefore() = runTest {
        fakeSettings.currentSettings = OptiboothSettings(setupPending = true)
        viewModel = newViewModel()
        viewModel.events.test {
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.showSetup)
            assertFalse("the live view behind the setup is not in front", viewModel.uiState.value.isLiveViewInFront)
            assertNull("a new install waits for its operator", viewModel.uiState.value.idleReturnMs)
            expectNoEvents()

            viewModel.onAction(OptiboothAction.UpdateSettings { it.copy(captureMode = CaptureMode.STRIP_3) })
            viewModel.onAction(OptiboothAction.FinishSetup(completed = true))
            advanceUntilIdle()
            assertEquals("the last step explained the network permission", OptiboothEvent.RequestLocalNetworkPermission, awaitItem())
        }
        assertFalse(viewModel.uiState.value.showSetup)
        assertFalse("must not come again", fakeSettings.currentSettings.setupPending)
        assertEquals("the choice is the start for guests", CaptureMode.STRIP_3, fakeSettings.currentSettings.operatorStyle?.captureMode)
    }

    @Test
    fun theSetupTakesARealPhotoAndLeadsToItsCode() = runTest {
        fakeSettings.currentSettings = OptiboothSettings(setupPending = true)
        viewModel = newViewModel()
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Cam")
        fakeRepo.emitCompletedOnCapture = true
        viewModel.onAction(OptiboothAction.GoToSetupStep(SetupStep.PHOTO))
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.isSetupInFront)

        viewModel.onAction(OptiboothAction.TakeSetupPhoto)
        testDispatcher.scheduler.runCurrent()
        assertNotNull(viewModel.uiState.value.countdown)
        assertFalse("the photo is taken on the real booth screen", viewModel.uiState.value.isSetupInFront)
        assertFalse("still no guests", viewModel.uiState.value.isLiveViewInFront)

        advanceUntilIdle()
        val setup = viewModel.uiState.value.setup
        assertTrue(viewModel.uiState.value.isSetupInFront)
        assertEquals(SetupStep.GUESTS, setup.step)
        assertEquals("captured.jpg", setup.photo?.name)
    }

    @Test
    fun aCancelledSetupPhotoLeadsBackToItsStep() = runTest {
        fakeSettings.currentSettings = OptiboothSettings(setupPending = true)
        viewModel = newViewModel()
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Cam")
        viewModel.onAction(OptiboothAction.GoToSetupStep(SetupStep.PHOTO))
        viewModel.onAction(OptiboothAction.TakeSetupPhoto)
        testDispatcher.scheduler.runCurrent()
        viewModel.cancelCountdown()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSetupInFront)
        assertEquals(SetupStep.PHOTO, viewModel.uiState.value.setup.step)
        assertNull(viewModel.uiState.value.setup.photo)
    }

    @Test
    fun aCameraOnTheCableIsUsedOnceTheSessionIsOver() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Cam")
        testDispatcher.scheduler.runCurrent()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.runCurrent()
        fakeRepo.connectedProviderIds.value = setOf("fake", "usb")
        testDispatcher.scheduler.runCurrent()
        assertNull("never in the middle of a session", fakeRepo.lastSetProvider)
        viewModel.cancelCountdown()
        advanceUntilIdle()
        assertEquals("usb", fakeRepo.lastSetProvider)
    }

    @Test
    fun whatTurnsOutToBeNoCameraGivesTheOldOneBack() = runTest {
        advanceUntilIdle()
        fakeRepo.connectedProviderIds.value = setOf("fake", "usb")
        advanceUntilIdle()
        assertEquals("usb", fakeRepo.lastSetProvider)
        fakeRepo.connectedProviderIds.value = setOf("fake")
        advanceUntilIdle()
        assertEquals("a phone on the cable must not leave the booth dark", "fake", fakeRepo.lastSetProvider)

        fakeRepo.connectedProviderIds.value = setOf("fake", "usb")
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("UsbCam")
        advanceUntilIdle()
        fakeRepo.connectedProviderIds.value = setOf("fake")
        advanceUntilIdle()
        assertEquals("a cable that slips is waited for", "usb", fakeRepo.lastSetProvider)
    }

    @Test
    fun theLaunchScreenWaitsForThePictureNotForALostCamera() {
        val starting = OptiboothUiState()
        assertFalse(starting.hasSomethingToShow(hasPicture = false))
        val ready = starting.withCamera(CameraState.Ready("Cam", CameraTraits(hasLiveView = true)))
        assertFalse(ready.hasSomethingToShow(hasPicture = false))
        assertTrue(ready.hasSomethingToShow(hasPicture = true))
        assertTrue(starting.withCamera(CameraState.Ready("Cam", CameraTraits(hasLiveView = false))).hasSomethingToShow(hasPicture = false))
        assertTrue(starting.withCamera(CameraState.Error("gone")).hasSomethingToShow(hasPicture = false))
    }

    @Test
    fun afterACrashTheReportIsOneTapAway() = runTest {
        crash = de.optibooth.diagnostics.CrashReport(1L, "boom", "stack trace")
        viewModel = newViewModel()
        viewModel.events.test {
            testDispatcher.scheduler.runCurrent()
            assertTrue(viewModel.uiState.value.bannerMessage!!.offersCrashReport)
            viewModel.onAction(OptiboothAction.SendCrashReport)
            advanceUntilIdle()
            assertEquals("stack trace", (awaitItem() as OptiboothEvent.SendFeedback).crash)
        }
        assertNull(viewModel.uiState.value.bannerMessage)
    }

    @Test
    fun leavingTheAppEndsTheCountdown() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Cam")
        testDispatcher.scheduler.runCurrent()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.runCurrent()
        assertNotNull(viewModel.uiState.value.countdown)
        viewModel.onAppBackground()
        assertNull("nobody poses for an app that is not there", viewModel.uiState.value.countdown)
        assertFalse(viewModel.uiState.value.isCaptureActive)
    }

    @Test
    fun aSkippedSetupLeavesTheNetworkQuestionToTheFirstQrCode() = runTest {
        fakeSettings.currentSettings = OptiboothSettings(setupPending = true)
        viewModel = newViewModel()
        viewModel.events.test {
            advanceUntilIdle()
            viewModel.onAction(OptiboothAction.FinishSetup(completed = false))
            advanceUntilIdle()
            expectNoEvents()
        }
        assertFalse(viewModel.uiState.value.servesPhones)
        assertFalse("sharing alone shows nothing to a phone yet", OptiboothUiState(settings = OptiboothSettings(httpShareEnabled = true)).servesPhones)
        assertTrue(OptiboothUiState(settings = OptiboothSettings(remoteTriggerAccess = RemoteTriggerAccess.QR_ONLY)).servesPhones)
    }

    @Test
    fun theSetupReopenedFromTheSettingsClosesWhenNobodyIsThere() = runTest {
        advanceUntilIdle()
        assertFalse("an update must not show the setup", viewModel.uiState.value.showSetup)
        viewModel.openSettings()
        viewModel.onAction(OptiboothAction.OpenSetup)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showSetup)
        assertFalse(viewModel.uiState.value.showSettings)
        assertNotNull(viewModel.uiState.value.idleReturnMs)
        viewModel.onIdle()
        assertFalse(viewModel.uiState.value.showSetup)
    }

    @Test
    fun initialLoadAppliesSettingsAndProviderState() = runTest {
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(fakeSettings.currentSettings, state.settings)
        assertEquals(2, state.availableProviders.size)

        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        assertEquals(CameraState.Ready("TestCam"), viewModel.uiState.value.cameraState)
    }

    @Test
    fun theNetworkIsWatchedOnceAndReleasedWithTheScreen() = runTest {
        val network = object : LanNetworkMonitor {
            override val addresses = MutableSharedFlow<Set<String>>()
        }
        val store = ViewModelStore().apply { put("booth", newViewModel(network)) }
        advanceUntilIdle()
        assertEquals("the operator links follow the network", 1, network.addresses.subscriptionCount.value)
        store.clear()
        advanceUntilIdle()
        assertEquals("the system callback must not leak", 0, network.addresses.subscriptionCount.value)
    }

    @Test
    fun firstLaunchOpensFirstAvailableCameraAndRemembersItOnlyOnceConnected() = runTest {
        advanceUntilIdle()
        assertEquals("fake", fakeRepo.startedWith)
        // Automatic pick: no explicit choice is invented, nothing is remembered before Ready.
        assertEquals("", viewModel.uiState.value.settings.cameraProviderId)
        assertEquals(null, fakeSettings.lastConnectedCamera)
        testDispatcher.scheduler.advanceTimeBy(OptiboothViewModel.SETTINGS_SAVE_DEBOUNCE_MS * 3)
        advanceUntilIdle()
        assertEquals("", fakeSettings.currentSettings.cameraProviderId)
        assertEquals(0, fakeSettings.saveCount)

        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        assertEquals("fake", fakeSettings.lastConnectedCamera)
        assertEquals("the settings JSON is not rewritten for a connect", 0, fakeSettings.saveCount)
    }

    @Test
    fun selectingACameraIsAnExplicitChoiceThatSwitchesImmediately() = runTest {
        advanceUntilIdle()
        viewModel.events.test {
            viewModel.onAction(OptiboothAction.SelectCamera("fake"))
            assertEquals("fake", fakeRepo.lastSetProvider)
            assertEquals("fake", viewModel.uiState.value.settings.cameraProviderId)
            expectNoEvents()
        }
        advanceUntilIdle()
        assertEquals("fake", fakeSettings.currentSettings.cameraProviderId)
        // Unknown ids (stale UI) are ignored.
        viewModel.onAction(OptiboothAction.SelectCamera("ghost"))
        assertEquals("fake", fakeRepo.lastSetProvider)
    }

    @Test
    fun settingsChangesArePersistedByOneDebouncedSave() = runTest {
        advanceUntilIdle()
        repeat(10) { i -> viewModel.updateSettings { it.copy(frameText = "Text $i") } }
        viewModel.updateSettings { it.copy(countdownSec = 7) }
        advanceUntilIdle()
        assertEquals(1, fakeSettings.saveCount)
        assertEquals("Text 9", fakeSettings.currentSettings.frameText)
        assertEquals(7, fakeSettings.currentSettings.countdownSec)
    }

    @Test
    fun wrongPinsBackOffAndTheLockSurvivesDismissAndRestart() = runTest {
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SetAdminPin("123456"))
        advanceUntilIdle()
        val hash = viewModel.uiState.value.settings.adminPinHash!!
        assertTrue(hash.startsWith("pbkdf2-sha256$"))

        viewModel.onAction(OptiboothAction.OpenSettings)
        repeat(4) {
            viewModel.onAction(OptiboothAction.SubmitAdminPin("000000"))
            advanceUntilIdle()
        }
        val locked = viewModel.uiState.value.pinPrompt!!
        assertEquals(4, locked.wrongAttempts)
        assertEquals(nowMs + 30_000L, locked.lockedUntilMs)

        // Dismissing and reopening keeps the lock; even the right PIN is refused meanwhile.
        viewModel.onAction(OptiboothAction.DismissAdminPin)
        viewModel.onAction(OptiboothAction.OpenSettings)
        advanceUntilIdle()
        assertEquals(nowMs + 30_000L, viewModel.uiState.value.pinPrompt?.lockedUntilMs)
        viewModel.onAction(OptiboothAction.SubmitAdminPin("123456"))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showSettings)

        // A restarted app reads the persisted backoff.
        viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.OpenSettings)
        advanceUntilIdle()
        assertEquals(nowMs + 30_000L, viewModel.uiState.value.pinPrompt?.lockedUntilMs)

        nowMs += 31_000L
        viewModel.onAction(OptiboothAction.SubmitAdminPin("123456"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showSettings)
        assertNull(viewModel.uiState.value.pinPrompt)
        assertEquals(de.optibooth.kiosk.PinThrottle(), fakeSettings.pinThrottle)
    }

    @Test
    fun withAPinGuestActionsThatLosePhotosOrLeaveTheAppAskForIt() = runTest {
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SetAdminPin("123456"))
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        val photo = File(tempDir, "guest.jpg").apply { writeBytes(byteArrayOf(1)) }

        viewModel.events.test {
            listOf(
                OptiboothAction.DeletePhotos(listOf(photo)),
                OptiboothAction.SharePhotos(listOf(photo)),
                OptiboothAction.ImportGalleryPhoto,
                OptiboothAction.PickCustomOverlay,
                OptiboothAction.SelectCamera("fake"),
                OptiboothAction.ForceReconnect,
                OptiboothAction.OpenAppSettings,
                OptiboothAction.CollageEditor(CollageEditorAction.SaveCollage(overwrite = true))
            ).forEach { action ->
                viewModel.onAction(action)
                advanceUntilIdle()
                assertTrue("$action must ask for the PIN (operatorOnly)", viewModel.uiState.value.pinPrompt != null)
                viewModel.onAction(OptiboothAction.DismissAdminPin)
            }
            expectNoEvents()
        }
        assertTrue(photo.exists())
        assertEquals("", viewModel.uiState.value.settings.cameraProviderId)
    }

    @Test
    fun theRightPinRunsOnlyTheActionItWasAskedFor() = runTest {
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SetAdminPin("123456"))
        advanceUntilIdle()
        val kept = File(tempDir, "kept.jpg").apply { writeBytes(byteArrayOf(1)) }
        val deleted = File(tempDir, "deleted.jpg").apply { writeBytes(byteArrayOf(1)) }

        viewModel.onAction(OptiboothAction.DeletePhotos(listOf(kept)))
        viewModel.onAction(OptiboothAction.DismissAdminPin)
        viewModel.onAction(OptiboothAction.DeletePhotos(listOf(deleted)))
        viewModel.onAction(OptiboothAction.SubmitAdminPin("123456"))
        advanceUntilIdle()

        assertFalse(deleted.exists())
        assertTrue("a dismissed prompt must drop its action", kept.exists())
        assertNull(viewModel.uiState.value.pinPrompt)
        assertFalse(viewModel.uiState.value.showSettings)

        // Inside the settings the PIN was already entered.
        viewModel.onAction(OptiboothAction.OpenSettings)
        viewModel.onAction(OptiboothAction.SubmitAdminPin("123456"))
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SelectCamera("fake"))
        assertNull(viewModel.uiState.value.pinPrompt)
        assertEquals("fake", viewModel.uiState.value.settings.cameraProviderId)
    }

    @Test
    fun guestsMayReconnectALostCameraDespiteThePin() = runTest {
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SetAdminPin("123456"))
        fakeRepo._cameraState.value = CameraState.Disconnected
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.ForceReconnect)
        assertNull(viewModel.uiState.value.pinPrompt)
    }

    @Test
    fun newPinsShorterThanSixDigitsAreRejected() = runTest {
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.SetAdminPin("1234"))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.settings.adminPinHash)
    }

    @Test
    fun eventProfilesSaveApplyUpdateAndDelete() = runTest {
        advanceUntilIdle()
        val christmas = de.optibooth.settings.BuiltInProfiles.CHRISTMAS_ID
        assertEquals(de.optibooth.settings.BuiltInProfiles.PARTY_ID, viewModel.uiState.value.profiles.activeId)

        viewModel.updateSettings { it.copy(frameText = "Silvester", captureMode = CaptureMode.STRIP_3) }
        viewModel.onAction(OptiboothAction.SaveProfileAs("Silvester"))
        advanceUntilIdle()
        val saved = viewModel.uiState.value.profiles.custom.single()
        assertEquals("Silvester", saved.name)
        assertEquals(saved.id, viewModel.uiState.value.profiles.activeId)

        viewModel.onAction(OptiboothAction.SaveProfileAs("silvester"))
        advanceUntilIdle()
        assertEquals("silvester (2)", viewModel.uiState.value.profiles.custom.last().name)

        viewModel.onAction(OptiboothAction.ApplyProfile(christmas))
        advanceUntilIdle()
        assertEquals(CaptureMode.SINGLE, viewModel.uiState.value.settings.captureMode)
        assertEquals(de.optibooth.settings.BuiltInProfiles.all().single { it.id == christmas }.settings.frameText, viewModel.uiState.value.settings.frameText)

        viewModel.onAction(OptiboothAction.ApplyProfile(saved.id))
        advanceUntilIdle()
        assertEquals("Silvester", viewModel.uiState.value.settings.frameText)
        viewModel.updateSettings { it.copy(frameText = "Silvester 2027") }
        viewModel.onAction(OptiboothAction.UpdateActiveProfile)
        advanceUntilIdle()
        assertEquals("Silvester 2027", viewModel.uiState.value.profiles.active?.settings?.frameText)

        viewModel.onAction(OptiboothAction.DeleteProfile(saved.id))
        advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.profiles.activeId)
        assertEquals(1, viewModel.uiState.value.profiles.custom.size)
    }

    @Test
    fun switchingProfilesKeepsUnsavedChangesUntilTheyAreDiscarded() = runTest {
        fakeRepo.listFramesOverride = listOf(FrameOption("none", "No frame", null), FrameOption("random", "Random", null))
        advanceUntilIdle()
        val party = de.optibooth.settings.BuiltInProfiles.PARTY_ID
        val christmas = de.optibooth.settings.BuiltInProfiles.CHRISTMAS_ID
        fun profiles() = viewModel.uiState.value.profiles
        fun isModified(id: String) = profiles().run {
            isModified(all.single { it.id == id }, de.optibooth.settings.EventSettings.of(viewModel.uiState.value.settings))
        }
        val original = viewModel.uiState.value.settings.frameText
        viewModel.updateSettings { it.copy(frameText = "Anna turns 30", countdownSec = 7) }

        viewModel.onAction(OptiboothAction.ApplyProfile(christmas))
        advanceUntilIdle()
        assertTrue("the profile left behind must still show that it was changed", isModified(party))
        assertFalse("a profile just applied is not modified", isModified(christmas))

        viewModel.onAction(OptiboothAction.ApplyProfile(party))
        advanceUntilIdle()
        assertEquals("switching away and back must not lose changes", "Anna turns 30", viewModel.uiState.value.settings.frameText)
        assertEquals(7, viewModel.uiState.value.settings.countdownSec)
        assertTrue(isModified(party))
        assertTrue("the changes live in the settings again, not twice", profiles().edited.isEmpty())

        viewModel.onAction(OptiboothAction.ApplyProfile(party))
        advanceUntilIdle()
        assertEquals("tapping the active profile must not reset it", "Anna turns 30", viewModel.uiState.value.settings.frameText)

        viewModel.onAction(OptiboothAction.DiscardProfileChanges(party))
        advanceUntilIdle()
        assertEquals(original, viewModel.uiState.value.settings.frameText)
        assertFalse(isModified(party))
    }

    @Test
    fun toggleMirrorAndCaptureModeUpdateStateAndPersist() = runTest {
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isMirrored)
        viewModel.toggleMirror()
        assertFalse(viewModel.uiState.value.isMirrored)
        advanceUntilIdle()
        assertFalse("the mirror switch must survive a restart", fakeSettings.currentSettings.mirrorPhotos)

        viewModel.setCaptureMode(CaptureMode.STRIP_3)
        advanceUntilIdle()
        assertEquals(CaptureMode.STRIP_3, viewModel.uiState.value.settings.captureMode)
        assertEquals(CaptureMode.STRIP_3, fakeSettings.currentSettings.captureMode)
    }

    @Test
    fun theLastPhotoIsFollowedByASignOfWorkUntilThePictureIsReady() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.POLAROID_FAN_3, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        fun isRendering() = viewModel.uiState.value.capture.isRendering
        for (shot in 1..3) {
            fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(shot, 3))
            testDispatcher.scheduler.runCurrent()
            assertFalse("photo $shot is still to come", isRendering())
            fakeRepo.captureEventFlow.emit(CaptureEvent.ShutterFired)
            testDispatcher.scheduler.runCurrent()
            assertEquals("after photo $shot of 3", shot == 3, isRendering())
        }
        fakeRepo.captureEventFlow.emit(CaptureEvent.Completed(Result.failure(IllegalStateException("x"))))
        testDispatcher.scheduler.runCurrent()
        assertFalse(isRendering())
    }

    @Test
    fun anIdleBoothForgetsTheChoiceOfGuestsButNotTheOneOfTheOperator() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        fun state() = viewModel.uiState.value
        viewModel.setCaptureMode(CaptureMode.STRIP_3)
        assertNull("without settings of the operator there is nothing to go back to", state().idleReturnMs)

        viewModel.onAction(OptiboothAction.OpenSettings)
        viewModel.onAction(OptiboothAction.CloseSettings)
        assertNull("what was set when the settings were closed counts", state().idleReturnMs)

        viewModel.setCaptureMode(CaptureMode.STORY_3)
        viewModel.updateSettings { it.copy(photoLook = PhotoLook.BW_HIGH_CONTRAST, countdownSec = 9) }
        assertNull("unless the operator wants it, the choice of guests stays", state().idleReturnMs)
        viewModel.onAction(OptiboothAction.OpenSettings)
        assertEquals("opening the settings must not reset it either", CaptureMode.STORY_3, state().settings.captureMode)
        viewModel.updateSettings { it.copy(guestResetSec = 60, captureMode = CaptureMode.STRIP_3, photoLook = PhotoLook.NONE) }
        viewModel.onAction(OptiboothAction.CloseSettings)

        viewModel.setCaptureMode(CaptureMode.STORY_3)
        viewModel.updateSettings { it.copy(photoLook = PhotoLook.BW_HIGH_CONTRAST) }
        assertEquals("its own time, not the one of the show", 60_000L, state().idleReturnMs)
        viewModel.onIdle()
        assertEquals(CaptureMode.STRIP_3, state().settings.captureMode)
        assertEquals(PhotoLook.NONE, state().settings.photoLook)
        assertEquals("only what guests can change", 9, state().settings.countdownSec)
        assertNull(state().idleReturnMs)

        viewModel.updateSettings { it.copy(guestResetSec = 0, captureMode = CaptureMode.STORY_3) }
        assertNull("the operator may switch it off", state().idleReturnMs)
    }

    @Test
    fun theChoiceOfAGuestNeverBecomesTheOneOfTheOperatorByItself() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        fun state() = viewModel.uiState.value
        fun start() = state().settings.operatorStyle!!
        viewModel.onAction(OptiboothAction.OpenSettings)
        viewModel.updateSettings { it.copy(guestResetSec = 30, captureMode = CaptureMode.STRIP_3, framesOnCollages = true) }
        viewModel.onAction(OptiboothAction.CloseSettings)

        viewModel.updateSettings { it.copy(captureMode = CaptureMode.STORY_3, photoLook = PhotoLook.BW_HIGH_CONTRAST, framesOnCollages = false) }
        viewModel.forceReconnect()
        assertEquals("reconnecting is not closing the settings", CaptureMode.STRIP_3, start().captureMode)

        viewModel.onAction(OptiboothAction.OpenSettings)
        assertEquals("profiles and settings work on the start", CaptureMode.STRIP_3, state().settings.captureMode)
        viewModel.updateSettings { it.copy(collageStyle = CollageStyle.ANALOG) }
        assertEquals("counts at once: the app may end with the settings open", CollageStyle.ANALOG, start().collageStyle)
        viewModel.onAction(OptiboothAction.CloseSettings)
        assertEquals(CaptureMode.STRIP_3, start().captureMode)
        assertEquals(PhotoLook.NONE, start().photoLook)
        assertTrue("guests can switch the frames on collages off", state().settings.framesOnCollages)
        assertFalse(state().settings.hasGuestStyle)

        // Looks exist on the booth screen only: the settings offer to keep one chosen there.
        viewModel.updateSettings { it.copy(photoLook = PhotoLook.BW_HIGH_CONTRAST) }
        viewModel.onAction(OptiboothAction.OpenSettings)
        assertEquals(PhotoLook.NONE, state().settings.photoLook)
        viewModel.updateSettings(state().screenStyle!!::applyTo)
        viewModel.onAction(OptiboothAction.CloseSettings)
        assertEquals(PhotoLook.BW_HIGH_CONTRAST, start().photoLook)
        assertNull(state().screenStyle)
    }

    @Test
    fun deletingAFrameOfAGuestKeepsTheOneOfTheOperator() = runTest {
        fun offer(vararg ids: String) { fakeRepo.listFramesOverride = (listOf("none") + ids).map { FrameOption(it, it, null) } }
        offer("custom_a.png", "custom_b.png")
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.OpenSettings)
        viewModel.updateSettings { it.copy(guestResetSec = 30, selectedFrameId = "custom_a.png") }
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.CloseSettings)
        viewModel.updateSettings { it.copy(selectedFrameId = "custom_b.png") }
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.OpenSettings)
        offer("custom_a.png")
        viewModel.deleteCustomOverlay("custom_b.png")
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.CloseSettings)
        fun start() = viewModel.uiState.value.settings.operatorStyle?.selectedFrameId
        assertEquals("custom_a.png", start())

        // The same on the frames page, which reports "none" for the frame in use.
        offer("custom_a.png", "custom_b.png")
        viewModel.updateSettings { it.copy(selectedFrameId = "custom_b.png") }
        advanceUntilIdle()
        offer("custom_a.png")
        launch { framesPage("none") }
        advanceUntilIdle()
        assertEquals("custom_a.png", start())

        offer("custom_a.png", "custom_c.png")
        launch { framesPage("custom_c.png") }
        advanceUntilIdle()
        assertEquals("a frame activated there is the choice of the operator", "custom_c.png", start())
    }

    @Test
    fun aBoomerangBeingSavedNeedsNoCamera() = runTest {
        fakeRepo.useCaptureEventFlow = true
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.BOOMERANG, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_100)
        fakeRepo.captureEventFlow.emit(CaptureEvent.Recording(null))
        fakeRepo.captureEventFlow.emit(CaptureEvent.Recorded)
        fakeRepo._cameraState.value = CameraState.Disconnected
        testDispatcher.scheduler.runCurrent()
        viewModel.onAction(OptiboothAction.OpenGallery)
        testDispatcher.scheduler.runCurrent()
        assertTrue("the clip must not be thrown away", viewModel.uiState.value.isCaptureActive)
        viewModel.cancelCountdown()
    }

    @Test
    fun theFrameOfTheOperatorSurvivesTheFramesPageAndADeletion() = runTest {
        fakeRepo.listFramesOverride = listOf(FrameOption("none", "No frame", null), FrameOption("custom_1.png", "Own", null))
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.OpenSettings)
        viewModel.updateSettings { it.copy(selectedFrameId = "custom_1.png") }
        advanceUntilIdle()
        viewModel.onAction(OptiboothAction.CloseSettings)
        fakeRepo.listFramesOverride = listOf(FrameOption("none", "No frame", null))
        viewModel.deleteCustomOverlay("custom_1.png")
        advanceUntilIdle()
        assertEquals("a deleted frame would come back at every idle reset", "none", viewModel.uiState.value.settings.operatorStyle?.selectedFrameId)
    }

    @Test
    fun aSessionEndsWhenSomebodyOpensTheGallery() = runTest {
        fakeRepo.useCaptureEventFlow = true
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.POLAROID_FAN_3, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_100)
        fakeRepo.captureEventFlow.emit(CaptureEvent.AfState(null))
        testDispatcher.scheduler.runCurrent()
        assertEquals(AfStatus.FOCUSING, viewModel.uiState.value.capture.afStatus)
        viewModel.onAction(OptiboothAction.OpenGallery)
        testDispatcher.scheduler.runCurrent()
        assertFalse("the camera would photograph whoever looks at the gallery", viewModel.uiState.value.isCaptureActive)
        assertNull("no result will come any more", viewModel.uiState.value.capture.afStatus)
    }

    @Test
    fun aCollageWaitingForItsCameraEndsWhenSomeoneLeavesTheCamera() = runTest {
        fakeRepo.useCaptureEventFlow = true
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.POLAROID_FAN_3, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_100)
        assertTrue(viewModel.uiState.value.isCaptureActive)
        assertEquals("the camera must not restart by itself", true, fakeRepo.sessionRunning)
        fakeRepo._cameraState.value = CameraState.Disconnected
        testDispatcher.scheduler.runCurrent()
        viewModel.onAction(OptiboothAction.OpenGallery)
        testDispatcher.scheduler.runCurrent()
        assertFalse("nobody poses behind the gallery", viewModel.uiState.value.isCaptureActive)
        assertEquals(false, fakeRepo.sessionRunning)
    }

    @Test
    fun freedSpaceIsNoticedWithoutANewPhoto() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(remoteTriggerAccess = RemoteTriggerAccess.EVERYONE, countdownSec = 1, httpShareEnabled = false) }
        fakeRepo.freeBytes = 10L * 1024 * 1024
        fakeRepo._savedPhotoCount.value = 1
        advanceUntilIdle()
        fun phone() = viewModel.remoteShutter.status().state
        assertEquals(RemoteShutterState.STORAGE_FULL, phone())
        advanceUntilIdle()
        fakeRepo.freeBytes = Long.MAX_VALUE
        phone() // the page asks all the time, its button is locked
        advanceUntilIdle()
        assertEquals("phones must not stay locked out", RemoteShutterState.READY, phone())
    }

    @Test
    fun anAbandonedScreenGoesBackToTheCamera() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        fun state() = viewModel.uiState.value
        assertNull(state().idleReturnMs)
        viewModel.onIdle()

        viewModel.onAction(OptiboothAction.OpenGallery)
        val gallery = state().idleReturnMs!!
        viewModel.onAction(OptiboothAction.OpenSettings)
        assertTrue("the operator gets more time than a guest", state().idleReturnMs!! > gallery)
        viewModel.onIdle()
        assertTrue("settings behind the PIN must not stay open for guests", state().isLiveViewInFront)
    }

    @Test
    fun theOperatorIsWarnedBeforeTheStorageIsFull() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()
        fun state() = viewModel.uiState.value
        assertNull(state().storageWarning)
        fakeRepo.freeBytes = 800L * 1024 * 1024
        fakeRepo._savedPhotoCount.value = 1
        advanceUntilIdle()
        assertEquals(UiText.Res(R.string.banner_storage_full), state().storageWarning)
        assertEquals(RemoteShutterState.READY, OptiboothViewModel.remoteShutterStatus(state()).state)

        fakeRepo.freeBytes = 10L * 1024 * 1024
        fakeRepo._savedPhotoCount.value = 2
        advanceUntilIdle()
        assertEquals("phones must say why", RemoteShutterState.STORAGE_FULL, OptiboothViewModel.remoteShutterStatus(state()).state)

        fakeRepo.freeBytes = Long.MAX_VALUE
        fakeRepo._savedPhotoCount.value = 0
        advanceUntilIdle()
        assertNull("deleting clears the warning", state().storageWarning)
    }

    @Test
    fun errorsStayLongEnoughToBeReadAndCloseOnATap() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.freeBytes = 0
        advanceUntilIdle()
        fun banner() = viewModel.uiState.value.bannerMessage
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.runCurrent()
        testDispatcher.scheduler.advanceTimeBy(8_000)
        assertNotNull("an error must stay for someone walking up to the booth", banner())
        testDispatcher.scheduler.advanceTimeBy(2_000)
        assertNull(banner())
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.runCurrent()
        viewModel.onAction(OptiboothAction.DismissBanner)
        assertNull(banner())
    }

    @Test
    fun fullStorageBlocksNewSessionsWithABanner() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.freeBytes = 10L * 1024 * 1024
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.runCurrent()
        assertFalse(viewModel.uiState.value.isCaptureActive)
        assertEquals(UiText.Res(R.string.banner_storage_full), viewModel.uiState.value.bannerMessage?.text)
    }

    @Test
    fun pausingInitialCountdownResetsToFullDuration() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 5, httpShareEnabled = false) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(50)
        assertEquals(5, viewModel.uiState.value.countdown)

        testDispatcher.scheduler.advanceTimeBy(1000)
        assertEquals(4, viewModel.uiState.value.countdown)

        fakeRepo.setCapturePaused(true)
        testDispatcher.scheduler.advanceTimeBy(300)
        assertTrue(viewModel.uiState.value.isCapturePaused)
        assertEquals(5, viewModel.uiState.value.countdown)

        fakeRepo.setCapturePaused(false)
        testDispatcher.scheduler.advanceTimeBy(150)
        assertEquals(5, viewModel.uiState.value.countdown)

        viewModel.cancelCountdown()
    }

    @Test
    fun retakeLastShotActionIsIgnoredWhenGateDisabled() = runTest {
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.canRetakeLastShot)
        viewModel.onAction(OptiboothAction.RetakeLastShot)
        advanceUntilIdle()
        assertEquals(0, fakeRepo.retakeRequests)
    }

    @Test
    fun interShotCountdownEnablesRetakeGateAndRoutesToRepository() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(
                countdownSec = 1,
                captureMode = CaptureMode.POLAROID_FAN_3,
                httpShareEnabled = false
            ) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(1, 3))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.canRetakeLastShot)

        fakeRepo.captureEventFlow.emit(CaptureEvent.InterShotCountdown(2))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canRetakeLastShot)

        viewModel.onAction(OptiboothAction.RetakeLastShot)
        advanceUntilIdle()
        assertEquals(1, fakeRepo.retakeRequests)

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotRetaken(1))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.canRetakeLastShot)
    }

    @Test
    fun theAppLogOpensSharesAndClears() = runTest {
        advanceUntilIdle()
        val events = mutableListOf<OptiboothEvent>()
        val job = launch(testDispatcher) { viewModel.events.collect { events += it } }
        viewModel.onAction(OptiboothAction.OpenAppLog)
        advanceUntilIdle()
        assertEquals(listOf("first", "second"), viewModel.uiState.value.appLog)

        viewModel.onAction(OptiboothAction.ShareAppLog)
        advanceUntilIdle()
        assertEquals("first\nsecond", events.filterIsInstance<OptiboothEvent.ShareText>().single().text)

        viewModel.onAction(OptiboothAction.ClearAppLog)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), viewModel.uiState.value.appLog)
        assertTrue("the file must go as well", fakeLog.isEmpty())

        viewModel.onAction(OptiboothAction.CloseAppLog)
        assertNull(viewModel.uiState.value.appLog)
        job.cancel()
    }

    @Test
    fun immersiveCollageFollowsShotsRetakesAndIgnoresStaleBases() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(
                countdownSec = 1,
                captureMode = CaptureMode.POLAROID_FAN_3,
                immersiveCollage = true,
                httpShareEnabled = false
            ) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        val im0 = viewModel.uiState.value.capture.immersive
        assertNotNull("immersive session must start for a collage with the setting on", im0)
        assertEquals("empty template base renders at session start", 1000, im0!!.base?.canvasWidth)
        assertEquals(CaptureSessionController.IMMERSIVE_BASE_MAX_PX, fakeRepo.lastCollageBaseMaxPx)

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(1, 3))
        val area = FocusArea.at(0.4f, 0.3f)
        fakeRepo.captureEventFlow.emit(CaptureEvent.AfState(true, listOf(area)))
        testDispatcher.scheduler.runCurrent()
        assertEquals(listOf(area), viewModel.uiState.value.capture.focusAreas)
        fakeRepo.captureEventFlow.emit(CaptureEvent.ShutterFired)
        advanceUntilIdle()
        assertTrue("the marks must not stay for the next photo", viewModel.uiState.value.capture.focusAreas.isEmpty())
        assertEquals("view travels to the next slot after the shutter", 1, viewModel.uiState.value.capture.immersive?.focusShot)

        fakeRepo.captureEventFlow.emit(CaptureEvent.CollageProgress(fakeRepo.fakeBase(1), 1))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.capture.immersive?.filled)

        // retake of shot 1: back to its slot, base from before it (hole again)
        fakeRepo.captureEventFlow.emit(CaptureEvent.InterShotCountdown(2))
        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotRetaken(1))
        advanceUntilIdle()
        viewModel.uiState.value.capture.immersive!!.let {
            assertEquals(0, it.focusShot)
            assertEquals(0, it.filled)
            assertEquals(1000, it.base?.canvasWidth)
        }
        // a base rendered before the retake arrives late: it still shows the discarded shot
        fakeRepo.captureEventFlow.emit(CaptureEvent.CollageProgress(fakeRepo.fakeBase(1), 1))
        advanceUntilIdle()
        assertEquals("stale base after a retake must be ignored", 0, viewModel.uiState.value.capture.immersive?.filled)

        fakeRepo.captureEventFlow.emit(CaptureEvent.Completed(Result.failure(IllegalStateException("x"))))
        advanceUntilIdle()
        assertNull("failed session leaves no immersive stage behind", viewModel.uiState.value.capture.immersive)
    }

    @Test
    fun aShortPauseShortensTheWayToTheNextSlotButNotTheLastShot() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings {
            it.copy(countdownSec = 1, captureMode = CaptureMode.SHAPE_RINGS, immersiveCollage = true, interShotSec = 1, httpShareEnabled = false)
        }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        fun focusShot() = viewModel.uiState.value.capture.immersive?.focusShot

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(1, 2))
        fakeRepo.captureEventFlow.emit(CaptureEvent.ShutterFired)
        testDispatcher.scheduler.advanceTimeBy(400)
        assertEquals("the view must be on its way well before the next photo", 1, focusShot())

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(2, 2))
        fakeRepo.captureEventFlow.emit(CaptureEvent.ShutterFired)
        testDispatcher.scheduler.advanceTimeBy(600)
        assertEquals("nothing follows the last photo, it stays its full time", 1, focusShot())
        testDispatcher.scheduler.advanceTimeBy(200)
        assertEquals(2, focusShot())

        fakeRepo.captureEventFlow.emit(CaptureEvent.Completed(Result.failure(IllegalStateException("x"))))
        advanceUntilIdle()
    }

    /** `launch` runs up to the first wait before it returns, like on the main thread of the app. */
    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    private class AtOnce(test: kotlinx.coroutines.CoroutineDispatcher) : kotlinx.coroutines.CoroutineDispatcher(), kotlinx.coroutines.Delay by (test as kotlinx.coroutines.Delay) {
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) = block.run()
    }

    /** The capture session on its own: pictures cannot be decoded in these tests. */
    private inner class Session(settings: OptiboothSettings) {
        var ui = OptiboothUiState(cameraState = CameraState.Ready("TestCam"), settings = settings)
        val changed = mutableListOf<File>()
        val controller = CaptureSessionController(
            camera = fakeRepo, library = fakeRepo, sound = fakeSound,
            // Starts at once like the main thread of the app: jobs that start each other showed a bug only there.
            scope = kotlinx.coroutines.CoroutineScope(AtOnce(testDispatcher)), dispatchers = testDispatchers,
            state = SubState({ ui.capture }, { change -> ui = ui.copy(capture = change(ui.capture)) }),
            screen = { ui }, onBanner = { _, _ -> }, onClearBanner = {}, onOpenInGallery = {},
            collages = fakeRepo, onPhotoChanged = { changed += it },
            decode = { _, _ -> Bitmap::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }
        )

        fun takePhoto() {
            fakeRepo.emitCompletedOnCapture = true
            assertTrue(controller.start())
            testDispatcher.scheduler.advanceTimeBy(1_100) // countdown
            testDispatcher.scheduler.runCurrent()
        }
    }

    @Test
    fun aFinishedCollageFillsTheScreenForAsLongAsItWasSet() = runTest {
        advanceUntilIdle()
        val session = Session(OptiboothSettings(countdownSec = 1, collageReviewSec = 7, captureMode = CaptureMode.STRIP_3))
        session.takePhoto()
        assertNotNull(session.ui.capture.collageReview)
        testDispatcher.scheduler.advanceTimeBy(6_500)
        assertNotNull(session.ui.capture.collageReview)
        testDispatcher.scheduler.advanceTimeBy(1_000)
        assertNull("nobody touched it", session.ui.capture.collageReview)
        assertNull(session.ui.capture.miniPreviewBitmap)
    }

    @Test
    fun aTouchStopsTheTimeOfACollage() = runTest {
        advanceUntilIdle()
        val session = Session(OptiboothSettings(countdownSec = 1, collageReviewSec = 5, captureMode = CaptureMode.STRIP_3))
        session.takePhoto()
        fun review() = session.ui.capture.collageReview
        testDispatcher.scheduler.advanceTimeBy(4_000)
        session.controller.holdReview()
        testDispatcher.scheduler.advanceTimeBy(CaptureSessionController.HELD_REVIEW_MS - 1_000)
        assertTrue("it must not vanish while somebody looks at it", review()!!.isHeld)
        session.controller.holdReview()
        testDispatcher.scheduler.advanceTimeBy(CaptureSessionController.HELD_REVIEW_MS - 1_000)
        assertNotNull("every touch counts", review())
        testDispatcher.scheduler.advanceTimeBy(2_000)
        assertNull("a booth left alone gets ready for the next guests", review())
    }

    @Test
    fun aFinishedCollageCanChangeItsLook() = runTest {
        advanceUntilIdle()
        val session = Session(OptiboothSettings(countdownSec = 1, collageReviewSec = 5, captureMode = CaptureMode.STRIP_3))
        session.takePhoto()
        val look = CollageLook(CollageStyle.ANALOG, color = CollageColor.NIGHT)
        session.controller.restyle(look)
        testDispatcher.scheduler.advanceTimeBy(10_000)
        assertEquals("choosing is a touch: the time stands still", look, session.ui.capture.collageReview?.look)
        assertFalse(session.ui.capture.collageReview!!.isRendering)
        assertEquals("the file follows", listOf(look), fakeRepo.restyled)
        assertEquals(listOf("captured.jpg"), session.changed.map { it.name })
    }

    @Test
    fun withoutFullDisplayACollageIsReviewedLikeAPhoto() = runTest {
        advanceUntilIdle()
        val session = Session(OptiboothSettings(countdownSec = 1, reviewSec = 2, collageReviewSec = 0, captureMode = CaptureMode.STRIP_3))
        session.takePhoto()
        assertNull(session.ui.capture.collageReview)
        assertNotNull(session.ui.capture.miniPreviewBitmap)
        testDispatcher.scheduler.advanceTimeBy(5_000)
        assertNull(session.ui.capture.miniPreviewBitmap)
    }

    @Test
    fun aSinglePhotoIsReviewedInTheCorner() = runTest {
        advanceUntilIdle()
        val session = Session(OptiboothSettings(countdownSec = 1, reviewSec = 2, captureMode = CaptureMode.SINGLE))
        session.takePhoto()
        assertNotNull(session.ui.capture.miniPreviewBitmap)
        assertNull(session.ui.capture.collageReview)
        testDispatcher.scheduler.advanceTimeBy(5_000)
        assertNull(session.ui.capture.miniPreviewBitmap)
    }

    @Test
    fun immersiveCollageStaysOffForSinglePhotosAndWhenDisabled() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.SINGLE, immersiveCollage = true, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.capture.immersive)
        assertEquals(0, fakeRepo.lastCollageBaseMaxPx)
        viewModel.cancelCountdown()
        advanceUntilIdle()

        viewModel.updateSettings { it.copy(captureMode = CaptureMode.POLAROID_FAN_3, immersiveCollage = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.capture.immersive)
        assertEquals(0, fakeRepo.lastCollageBaseMaxPx)
    }

    @Test
    fun cameraWithoutLiveViewShootsPhotosInsteadOfRunningIntoAFailure() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Generic", CameraTraits(hasLiveView = false))
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(countdownSec = 1, captureMode = CaptureMode.BOOMERANG, immersiveCollage = true, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertEquals("a boomerang needs live frames, the shutter must take a single photo", CaptureMode.SINGLE, fakeRepo.lastCaptureMode)
        viewModel.cancelCountdown()
        advanceUntilIdle()

        viewModel.updateSettings { it.copy(captureMode = CaptureMode.POLAROID_FAN_3) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertEquals("collages stay available", CaptureMode.POLAROID_FAN_3, fakeRepo.lastCaptureMode)
        assertNull("the immersive stage needs a live image: use the classic collage flow", viewModel.uiState.value.capture.immersive)
        assertEquals("the classic flow shows intermediate previews, not immersive bases", 0, fakeRepo.lastCollageBaseMaxPx)
    }

    @Test
    fun focusIsOnlyTriggeredWithALiveView() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("Generic", CameraTraits(hasLiveView = false))
        advanceUntilIdle()
        viewModel.onLiveViewTap(0.3f, 0.3f)
        advanceUntilIdle()
        assertEquals("a tap on the placeholder must not start the autofocus", 0, fakeRepo.focusCalls)

        fakeRepo._cameraState.value = CameraState.Ready("ILCE-7M4")
        advanceUntilIdle()
        viewModel.onLiveViewTap(0.3f, 0.3f)
        advanceUntilIdle()
        assertEquals("tap-to-focus must keep working on the live image", 1, fakeRepo.focusCalls)
    }

    @Test
    fun diagnosticsAreSharedOnceTheyAreRead() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("EOS R6")
        advanceUntilIdle()
        viewModel.events.test {
            viewModel.onAction(OptiboothAction.OpenPtpDiagnostics)
            assertFalse("the reading placeholder is no report", viewModel.uiState.value.canShareDiagnostics)
            viewModel.onAction(OptiboothAction.SharePtpDiagnostics)
            expectNoEvents()

            advanceUntilIdle()
            viewModel.onAction(OptiboothAction.SharePtpDiagnostics)
            assertEquals(
                "the report must carry the diagnostics and name the model",
                OptiboothEvent.ShareText(UiText.Res(R.string.diagnostics_share_subject, "EOS R6"), "OK"),
                awaitItem()
            )
        }
    }

    @Test
    fun captureSessionKeepsScreenAwakeUntilItEnds() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(
                countdownSec = 2,
                captureMode = CaptureMode.SHAPE_STAR,
                httpShareEnabled = false
            ) }
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.keepsScreenAwake)

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertTrue("countdown", viewModel.uiState.value.keepsScreenAwake)

        // Countdown over, shots and rendering still running (no countdown on screen).
        testDispatcher.scheduler.advanceTimeBy(2_500)
        assertNull(viewModel.uiState.value.countdown)
        assertTrue(viewModel.uiState.value.isCaptureActive)
        assertTrue("capture", viewModel.uiState.value.keepsScreenAwake)

        fakeRepo.captureEventFlow.emit(CaptureEvent.ShotProgress(1, 4))
        fakeRepo.captureEventFlow.emit(CaptureEvent.InterShotCountdown(null))
        advanceUntilIdle()
        assertTrue("between shots", viewModel.uiState.value.keepsScreenAwake)

        viewModel.cancelCountdown()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isCaptureActive)
        assertFalse(viewModel.uiState.value.keepsScreenAwake)
    }

    @Test
    fun shutterIsIgnoredWhileSessionIsStillProcessing() = runTest {
        // Regression: after the last shot (camera Ready, no countdown) a second tap cancelled the
        // running session and lost the collage.
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(countdownSec = 1, httpShareEnabled = false) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isCaptureActive)
        assertNull(viewModel.uiState.value.countdown)
        val capturesBefore = fakeRepo.captureCalls

        viewModel.onAction(OptiboothAction.ShutterClick)
        advanceUntilIdle()

        assertEquals(capturesBefore, fakeRepo.captureCalls)
        assertTrue(viewModel.uiState.value.isCaptureActive)
        assertNull(viewModel.uiState.value.countdown)
    }

    @Test
    fun deleteRemovesTheGivenFileNotTheStaleSelection() = runTest {
        advanceUntilIdle()
        val a = File(tempDir, "IMG_a.jpg").apply { writeBytes(byteArrayOf(1)) }
        val b = File(tempDir, "IMG_b.jpg").apply { writeBytes(byteArrayOf(2)) }
        viewModel.onAction(OptiboothAction.OpenGallery)
        advanceUntilIdle()
        viewModel.selectGalleryPhoto(b)
        advanceUntilIdle()

        // The pager shows A while the VM selection is still B (swipe back without a new select).
        viewModel.onAction(OptiboothAction.DeletePhotos(listOf(a)))
        advanceUntilIdle()

        assertFalse(a.exists())
        assertTrue(b.exists())
    }

    @Test
    fun latestGallerySelectionWins() = runTest {
        advanceUntilIdle()
        val a = File(tempDir, "IMG_a.jpg").apply { writeBytes(byteArrayOf(1)) }
        val b = File(tempDir, "IMG_b.jpg").apply { writeBytes(byteArrayOf(2)) }

        viewModel.selectGalleryPhoto(a)
        viewModel.selectGalleryPhoto(b)
        advanceUntilIdle()

        assertEquals(b.absolutePath, viewModel.uiState.value.selectedGalleryFile?.absolutePath)
    }

    @Test
    fun captureErrorsKeepTheirActionableCause() {
        assertEquals(
            UiText.Res(R.string.banner_capture_failed_reason, UiText.Res(R.string.capture_error_not_fired)),
            OptiboothViewModel.captureErrorMessage(LocalizedException(R.string.capture_error_not_fired, "camera did not fire"))
        )
        assertEquals(
            "unknown causes keep their technical message",
            UiText.Res(R.string.banner_capture_failed_reason, "codec died"),
            OptiboothViewModel.captureErrorMessage(IllegalStateException("codec died"))
        )
        assertEquals(
            UiText.Res(R.string.banner_capture_connection_lost),
            OptiboothViewModel.captureErrorMessage(de.optibooth.ptp.PtpTransportException("bulkTransfer IN failed"))
        )
        assertEquals(UiText.Res(R.string.banner_capture_failed), OptiboothViewModel.captureErrorMessage(RuntimeException()))
    }

    @Test
    fun captureBusyFlagClearsWhenCaptureCompletes() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.emitCompletedOnCapture = true
        viewModel.updateSettings { it.copy(countdownSec = 1, httpShareEnabled = false) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertTrue(viewModel.uiState.value.isCaptureActive)
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isCaptureActive)
    }

    @Test
    fun webRemoteTriggersOnlyWhenEnabledAndTheBoothIsReady() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.emitCompletedOnCapture = true
        viewModel.updateSettings { it.copy(countdownSec = 1, httpShareEnabled = false) }
        advanceUntilIdle()
        val results = mutableListOf<File?>()

        assertFalse("remote off", viewModel.remoteShutter.trigger { results += it })
        assertEquals(0, fakeRepo.captureCalls)

        viewModel.updateSettings { it.copy(remoteTriggerAccess = RemoteTriggerAccess.QR_ONLY) }
        advanceUntilIdle()
        viewModel.openSettings()
        assertEquals(RemoteShutterState.BUSY, viewModel.remoteShutter.status().state)
        assertFalse("settings in front", viewModel.remoteShutter.trigger { results += it })
        viewModel.closeSettings()
        advanceUntilIdle()

        assertEquals(RemoteShutterState.READY, viewModel.remoteShutter.status().state)
        assertTrue(viewModel.remoteShutter.trigger { results += it })
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals(RemoteShutterStatus(RemoteShutterState.COUNTDOWN, countdown = 1), viewModel.remoteShutter.status())
        assertFalse("one session at a time", viewModel.remoteShutter.trigger { results += it })

        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()
        assertEquals(1, fakeRepo.captureCalls)
        assertEquals("result reported exactly once", listOf<File?>(File(tempDir, "captured.jpg")), results)
    }

    @Test
    fun leavingSettingsWithOpenDiagnosticsKeepsTheBoothUsable() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        advanceUntilIdle()

        viewModel.openSettings()
        viewModel.loadPtpDiagnostics()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canShareDiagnostics)
        viewModel.closeSettings()
        assertBoothUsable()

        viewModel.openSettings()
        viewModel.loadPtpDiagnostics()
        viewModel.closeSettings() // before the camera answers
        advanceUntilIdle()
        assertBoothUsable()
    }

    private fun assertBoothUsable() {
        val state = viewModel.uiState.value
        assertNull("diagnostics must end with the settings", state.ptpDiagnostics)
        assertTrue("attract mode and remote shutters need the live view in front", state.isAttractAllowed)
    }

    @Test
    fun cancelledRemoteSessionReportsNoPhoto() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(
                countdownSec = 3,
                httpShareEnabled = false,
                remoteTriggerAccess = RemoteTriggerAccess.EVERYONE
            ) }
        advanceUntilIdle()
        val results = mutableListOf<File?>()
        assertTrue(viewModel.remoteShutter.trigger { results += it })
        testDispatcher.scheduler.advanceTimeBy(100)
        viewModel.cancelCountdown()
        advanceUntilIdle()
        assertEquals(listOf<File?>(null), results)
        assertEquals(RemoteShutterState.READY, viewModel.remoteShutter.status().state)
    }

    @Test
    fun remoteStatusWithoutCameraIsNoCamera() {
        val s = OptiboothUiState(cameraState = CameraState.Disconnected)
        assertEquals(RemoteShutterState.NO_CAMERA, OptiboothViewModel.remoteShutterStatus(s).state)
        val collage = OptiboothUiState(
            cameraState = CameraState.Ready("x"),
            capture = CaptureUiState(isCaptureActive = true, collageShotIndex = 2, collageShotTotal = 4)
        )
        assertEquals(
            RemoteShutterStatus(RemoteShutterState.CAPTURING, shot = 2, total = 4),
            OptiboothViewModel.remoteShutterStatus(collage)
        )
    }

    @Test
    fun theCameraHearsShortlyBeforeAPhotoButNotBeforeABoomerang() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 2, httpShareEnabled = false) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1400)
        assertEquals(0, fakeRepo.photosAnnounced)
        testDispatcher.scheduler.advanceTimeBy(200)
        assertEquals(1, fakeRepo.photosAnnounced)
        viewModel.cancelCountdown()

        viewModel.updateSettings { it.copy(captureMode = CaptureMode.BOOMERANG) }
        testDispatcher.scheduler.advanceTimeBy(100)
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1900)
        assertEquals("a boomerang needs the fluent live view", 1, fakeRepo.photosAnnounced)
        viewModel.cancelCountdown()
    }

    @Test
    fun countdownStartsAndCanBeCancelled() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(countdownSec = 3, httpShareEnabled = false) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals(3, viewModel.uiState.value.countdown)

        viewModel.cancelCountdown()
        assertNull(viewModel.uiState.value.countdown)
    }

    @Test
    fun updateSettings_changingSelectedFrameId_isReflectedInUiState() = runTest {
        fakeRepo.listFramesOverride = listOf(
            FrameOption("none", "No frame", null),
            FrameOption("random", "Random", null),
            FrameOption("custom_1.png", "Custom #1", null),
            FrameOption("custom_2.svg", "Custom #2", null)
        )
        advanceUntilIdle()

        viewModel.updateSettings { it.copy(selectedFrameId = "custom_1.png") }
        advanceUntilIdle()
        assertEquals("custom_1.png", viewModel.uiState.value.settings.selectedFrameId)
        assertEquals("custom_1.png", fakeSettings.currentSettings.selectedFrameId)

        viewModel.updateSettings { it.copy(selectedFrameId = "custom_2.svg") }
        advanceUntilIdle()
        assertEquals("custom_2.svg", viewModel.uiState.value.settings.selectedFrameId)
        assertEquals("custom_2.svg", fakeSettings.currentSettings.selectedFrameId)
    }

    @Test
    fun updateSettings_invalidFrameId_fallsBackToNone() = runTest {
        fakeRepo.listFramesOverride = listOf(
            FrameOption("none", "No frame", null),
            FrameOption("custom_1.png", "Custom #1", null)
        )
        advanceUntilIdle()

        viewModel.updateSettings { it.copy(selectedFrameId = "ghost_frame_id") }
        advanceUntilIdle()
        assertEquals("none", viewModel.uiState.value.settings.selectedFrameId)
    }

    @Test
    fun captureWithRandomFrame_resolvesRealFrameAndFillsPool() = runTest {
        fakeRepo.listFramesOverride = listOf(
            FrameOption("none", "No frame", null),
            FrameOption("random", "Random", null),
            FrameOption("custom_1.png", "Custom #1", null),
            FrameOption("custom_2.svg", "Custom #2", null)
        )
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(
                selectedFrameId = "random",
                countdownSec = 1,
                httpShareEnabled = false,
                collageFramePool = emptySet()
            ) }
        advanceUntilIdle()
        assertEquals("random", viewModel.uiState.value.settings.selectedFrameId)

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()

        val resolved = fakeRepo.lastCaptureFrameId
        assertTrue(
            "capture should resolve random to a concrete frame id, got=$resolved",
            resolved == "custom_1.png" || resolved == "custom_2.svg"
        )
        val pool = fakeRepo.lastCaptureFramePool ?: emptySet()
        assertEquals(setOf("custom_1.png", "custom_2.svg"), pool)
    }

    @Test
    fun randomFrameIsDrawnBeforeThePhotoAndUsedUpByIt() = runTest {
        val pool = (1..9).map { "custom_$it.png" }
        fakeRepo.listFramesOverride = listOf(FrameOption("none", "No frame", null), FrameOption("random", "Random", null)) + pool.map { FrameOption(it, it, null) }
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(selectedFrameId = "random", countdownSec = 1, httpShareEnabled = false, collageFramePool = emptySet()) }
        advanceUntilIdle()
        suspend fun take() {
            viewModel.startCountdownAndCapture()
            testDispatcher.scheduler.advanceTimeBy(1_500)
            advanceUntilIdle()
        }

        val seen = viewModel.uiState.value.capture.frameSeed
        fakeRepo.captureResult = Result.failure(IllegalStateException("no focus"))
        take()
        assertEquals("a failed photo must not change the frame the guests see", seen, viewModel.uiState.value.capture.frameSeed)

        fakeRepo.captureResult = Result.success(File("captured.jpg"))
        take()
        assertEquals("the photo must get the frame of the live image", FrameAssignment.drawn("random", 0, pool, seen), fakeRepo.lastCaptureFrameId)
        assertEquals("collages draw their frames with the same seed", seen, fakeRepo.lastCaptureFrameSeed)
        assertTrue("the next guests get a new draw", seen != viewModel.uiState.value.capture.frameSeed)
    }

    @Test
    fun theLiveImageIsReadyForTheNextPhotoOfACollageDuringThePause() = runTest {
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        fakeRepo.useCaptureEventFlow = true
        viewModel.updateSettings { it.copy(captureMode = CaptureMode.STORY_3, countdownSec = 1, httpShareEnabled = false) }
        advanceUntilIdle()
        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        fun next() = viewModel.uiState.value.capture.nextPhoto
        suspend fun event(e: CaptureEvent) { fakeRepo.captureEventFlow.emit(e); testDispatcher.scheduler.runCurrent() }

        event(CaptureEvent.ShotProgress(1, 3))
        assertEquals(0, next())
        event(CaptureEvent.IntermediateShot(Bitmap::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()))
        assertEquals("frame and crop must not change only at the shutter", 1, next())
        event(CaptureEvent.ShotRetaken(1))
        assertEquals("a retake goes back to the photo it repeats", 0, next())
        event(CaptureEvent.ShotProgress(3, 3))
        assertEquals(2, next())
        viewModel.cancelCountdown()
        assertEquals(0, next())
    }

    @Test
    fun captureWithRandomFrame_respectsUserFramePool() = runTest {
        fakeRepo.listFramesOverride = listOf(
            FrameOption("none", "No frame", null),
            FrameOption("random", "Random", null),
            FrameOption("custom_1.png", "Custom #1", null),
            FrameOption("custom_2.svg", "Custom #2", null)
        )
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings { it.copy(
                selectedFrameId = "random",
                countdownSec = 1,
                httpShareEnabled = false,
                collageFramePool = setOf("custom_1.png")
            ) }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()

        assertEquals(setOf("custom_1.png"), fakeRepo.lastCaptureFramePool)
    }

    @Test
    fun theFrameMixNeverReplacesAFramePickedByName() = runTest {
        fakeRepo.listFramesOverride = listOf(
            FrameOption("none", "No frame", null),
            FrameOption("random", "Random", null),
            FrameOption("custom_1.png", "Custom #1", null),
            FrameOption("custom_2.svg", "Custom #2", null)
        )
        advanceUntilIdle()
        fakeRepo._cameraState.value = CameraState.Ready("TestCam")
        viewModel.updateSettings {
            it.copy(selectedFrameId = "none", countdownSec = 1, httpShareEnabled = false, collageFramePool = setOf("custom_1.png", "custom_2.svg"))
        }
        advanceUntilIdle()

        viewModel.startCountdownAndCapture()
        testDispatcher.scheduler.advanceTimeBy(1_500)
        advanceUntilIdle()

        assertEquals("none", fakeRepo.lastCaptureFrameId)
        assertEquals("only \"random\" may use the mix", emptySet<String>(), fakeRepo.lastCaptureFramePool)
    }

    @Test
    fun onActionRoutesPlatformEventsAndStateUpdates() = runTest {
        advanceUntilIdle()
        viewModel.events.test {
            viewModel.onAction(OptiboothAction.PickCustomOverlay)
            assertEquals(OptiboothEvent.PickCustomOverlay, awaitItem())

            viewModel.onAction(OptiboothAction.ImportGalleryPhoto)
            assertEquals(OptiboothEvent.PickGalleryPhoto, awaitItem())

            viewModel.onAction(OptiboothAction.RequestCameraPermission)
            assertEquals(OptiboothEvent.RequestCameraPermission(userInitiated = true), awaitItem())
        }

        viewModel.onAction(OptiboothAction.ToggleMirror)
        assertFalse(viewModel.uiState.value.isMirrored)

        viewModel.onAction(OptiboothAction.OpenSettings)
        assertTrue(viewModel.uiState.value.showSettings)

        viewModel.onAction(OptiboothAction.CloseSettings)
        assertFalse(viewModel.uiState.value.showSettings)
    }

    private class FakeSoundFeedback : SoundFeedback {
        var beeps = 0
        override fun playCountdownBeep(isAccent: Boolean) { beeps++ }
        override fun playShutterBeep() { beeps++ }
        override fun release() {}
    }

    private class FakeSettingsRepository : SettingsRepository {
        var currentSettings = OptiboothSettings(selectedFrameId = "none", httpShareEnabled = false)
        private val _settingsFlow = MutableStateFlow(currentSettings)

        override val settingsFlow: Flow<OptiboothSettings> = _settingsFlow
        override suspend fun load(): OptiboothSettings = currentSettings
        var saveCount = 0
        var lastConnectedCamera: String? = null
        override suspend fun loadLastConnectedCamera(): String? = lastConnectedCamera
        override suspend fun saveLastConnectedCamera(providerId: String) { lastConnectedCamera = providerId }
        var pinThrottle = de.optibooth.kiosk.PinThrottle()
        override suspend fun loadPinThrottle() = pinThrottle
        override suspend fun savePinThrottle(throttle: de.optibooth.kiosk.PinThrottle) { pinThrottle = throttle }
        override suspend fun save(settings: OptiboothSettings) {
            saveCount++
            currentSettings = settings
            _settingsFlow.value = settings
        }
    }

    private class FakeCameraRepository(private val dir: File) : CameraController, PhotoLibrary, CollageService {
        private val providerInfo = CameraProviderInfo("fake", "FakeCam", requiresUsb = false, requiresCameraPermission = false, kind = CameraKind.USB_PTP, priority = 0)
        val usbInfo = CameraProviderInfo("usb", "UsbCam", requiresUsb = true, requiresCameraPermission = false, kind = CameraKind.USB_PTP, priority = 0)
        override val availableProviders = listOf(providerInfo, usbInfo)
        val _cameraState = MutableStateFlow<CameraState>(CameraState.Disconnected)
        override val cameraState: StateFlow<CameraState> = _cameraState
        var freeBytes = Long.MAX_VALUE
        override fun freeStorageBytes(): Long = freeBytes
        override val connectedProviderIds = MutableStateFlow(setOf("fake"))
        override val liveViewBitmap: StateFlow<Bitmap?> = MutableStateFlow(null)
        val _savedPhotoCount = MutableStateFlow(0)
        override val savedPhotoCount: StateFlow<Int> = _savedPhotoCount
        override val exposureSummary: StateFlow<String?> = MutableStateFlow(null)
        override val activeProviderInfo = MutableStateFlow(providerInfo)
        private val _capturePaused = MutableStateFlow(false)
        override val capturePaused: StateFlow<Boolean> = _capturePaused
        override fun setCapturePaused(paused: Boolean) { _capturePaused.value = paused }
        var sessionRunning: Boolean? = null
        override fun setSessionRunning(running: Boolean) { sessionRunning = running }
        var photosAnnounced = 0
        override fun expectPhotoSoon() { photosAnnounced++ }
        var retakeRequests = 0
        override fun requestRetakeLastShot() { retakeRequests++ }

        var listFramesOverride: List<FrameOption> = listOf(FrameOption("none", "No frame", null))
        var lastCaptureFrameId: String? = null
        var lastCaptureFramePool: Set<String>? = null
        var lastCaptureFrameSeed: Long? = null
        var captureResult: Result<File>? = null

        val overlayRenderer: FramePreviewStore = object : FramePreviewStore {
            override fun listFrames(): List<FrameOption> = listFramesOverride
            override fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption? = null
            override fun deleteCustomOverlay(frameId: String) {}
            override fun getFrameBitmap(frameId: String, maxDim: Int, frameText: String): Bitmap? = null
            override fun buildTemplatePreview(mode: CaptureMode, look: CollageLook, footerText: String, maxW: Int, maxH: Int, photo: Bitmap?, frames: de.optibooth.render.frame.TemplateFrames): Bitmap = throw UnsupportedOperationException()
            override fun importCustomOverlay(uri: Uri): FrameOption? = null
            override fun buildCollageBase(
                shots: List<ByteArray>,
                mode: CaptureMode,
                maxW: Int,
                maxH: Int,
                mirror: Boolean,
                frameId: String,
                frameText: String,
                config: CollageConfig
            ): CollagePreviewResult = fakeBase(shots.size)
        }

        /** Distinguishable fake bases: the width encodes the number of baked shots. */
        fun fakeBase(filled: Int) = CollagePreviewResult(null, 1000 + filled, 600, emptyList())

        var startedWith: String? = null
        override fun start(initialProviderId: String) { startedWith = initialProviderId }
        override fun stop() {}
        var lastSetProvider: String? = null
        override fun setProvider(providerId: String) {
            lastSetProvider = providerId
            availableProviders.firstOrNull { it.id == providerId }?.let { activeProviderInfo.value = it }
        }
        override fun setDownloadQuality(original: Boolean) {}
        override fun setLiveViewQuality(quality: LiveViewQuality) {}
        var nextFocusResult: FocusResult = FocusResult.SUCCESS
        override suspend fun triggerFocus(xNorm: Float?, yNorm: Float?): FocusResult {
            focusCalls++
            return nextFocusResult
        }
        var focusCalls = 0
        override suspend fun requestDiagnostics(): String = "OK"
        override fun forceReconnect() {}
        override fun wakeUpIfStale() {}
        override fun onUsbAttachedIntent() {}
        override fun listPhotos(): List<File> = dir.listFiles()?.toList().orEmpty()
        override fun deletePhoto(file: File): Boolean = file.delete()
        override fun deleteAllPhotos() {}
        override fun importPhotoFromUri(uri: Uri): File? = null
        override fun loadCollageSession(photoFile: File): CollageEditorSnapshot? = null
        override fun resolveCleanSource(galleryFile: File): ResolvedSource = ResolvedSource(galleryFile, false)
        override fun listSourcePhotos(): List<File> = emptyList()
        override fun buildCollageEditorPreview(
            slots: List<CollageSlotData?>,
            slotFrames: List<String>,
            config: CollageEditorConfig,
            maxW: Int,
            maxH: Int
        ): CollagePreviewResult = throw UnsupportedOperationException()
        val restyled = mutableListOf<CollageLook>()
        override fun previewInLook(photoFile: File, look: CollageLook, maxPx: Int): Bitmap? = null
        override fun saveInLook(photoFile: File, look: CollageLook): Result<File> {
            restyled += look
            return Result.success(photoFile)
        }
        override fun saveEditedCollage(
            slots: List<CollageSlotData?>,
            slotStates: List<CollageSlotState>,
            config: CollageEditorConfig,
            overwriteFile: File?
        ): Result<File> = Result.success(overwriteFile ?: File(dir, "edited_collage.jpg"))
        val captureEventFlow = MutableSharedFlow<CaptureEvent>(extraBufferCapacity = 64)
        var useCaptureEventFlow: Boolean = false

        override fun capturePhoto(
            frameId: String,
            frameText: String,
            afBeforeShutter: Boolean,
            mirrorPhoto: Boolean,
            mode: CaptureMode,
            quality: PhotoQuality,
            collageConfig: CollageConfig,
            outputFormat: OutputFormat,
            maxFileSizeBytes: Int,
            interShotSec: Int,
            collageBaseMaxPx: Int,
            burstBoomerang: Boolean,
            boomerangMs: Long
        ): Flow<CaptureEvent> {
            captureCalls++
            lastCollageBaseMaxPx = collageBaseMaxPx
            lastCaptureMode = mode
            lastCaptureFrameId = frameId
            lastCaptureFramePool = collageConfig.framePool
            lastCaptureFrameSeed = collageConfig.frameSeed
            return when {
                useCaptureEventFlow -> captureEventFlow
                captureResult != null -> flowOf(CaptureEvent.Completed(captureResult!!))
                emitCompletedOnCapture -> flowOf(CaptureEvent.Completed(Result.success(File(dir, "captured.jpg"))))
                else -> emptyFlow()
            }
        }

        var lastCollageBaseMaxPx: Int = -1
        var lastCaptureMode: CaptureMode? = null
        var emitCompletedOnCapture: Boolean = false
        var captureCalls: Int = 0
    }
}
