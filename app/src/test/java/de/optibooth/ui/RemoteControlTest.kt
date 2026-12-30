package de.optibooth.ui

import kotlinx.collections.immutable.persistentListOf
import de.optibooth.render.frame.FrameOption
import de.optibooth.camera.CameraLooks
import de.optibooth.camera.CameraState
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CameraLook
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.share.RemoteIdleScreen
import de.optibooth.share.RemoteStyleKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteControlTest {

    private var screen = OptiboothUiState(
        cameraState = CameraState.Ready("TestCam"),
        settings = OptiboothSettings(remoteTriggerAccess = RemoteTriggerAccess.EVERYONE, remoteStyleEnabled = true)
    )
    private var wakes = 0
    private var captures = 0

    private val remote = RemoteControl(
        screen = { screen },
        dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = Dispatchers.Unconfined
            override val mainImmediate: CoroutineDispatcher = Dispatchers.Unconfined
            override val io: CoroutineDispatcher = Dispatchers.Unconfined
            override val default: CoroutineDispatcher = Dispatchers.Unconfined
        },
        capture = { captures++; true },
        recheckStorage = {},
        updateSettings = { change -> screen = screen.copy(settings = change(screen.settings)) },
        wakeScreen = { wakes++ },
        templatePreview = { null },
        framePreview = { null }
    )

    private fun set(change: (OptiboothSettings) -> OptiboothSettings) {
        screen = screen.copy(settings = change(screen.settings))
    }

    private fun select(kind: RemoteStyleKind, id: String) = runBlocking { remote.selectStyle(kind, id) }

    @Test
    fun nothingWorksWhileTheRemoteIsOff() {
        set { it.copy(remoteTriggerAccess = RemoteTriggerAccess.OFF) }
        assertFalse(runBlocking { remote.wake() })
        assertFalse(runBlocking { remote.trigger {} })
        assertNull(remote.style())
        assertFalse(select(RemoteStyleKind.LOOK, "app:${PhotoLook.entries.last().name}"))
        assertEquals(0, wakes + captures)
    }

    @Test
    fun wakingDoesNotNeedThePermissionToChoose() {
        set { it.copy(remoteStyleEnabled = false) }
        remote.idleScreen = RemoteIdleScreen.BLACKOUT
        assertEquals(RemoteIdleScreen.BLACKOUT, remote.status().idleScreen)
        assertTrue(runBlocking { remote.wake() })
        assertEquals(1, wakes)
        assertNull(remote.style())
        assertFalse(select(RemoteStyleKind.TEMPLATE, CaptureMode.STORY_3.name))
    }

    @Test
    fun aChoiceReachesTheBoothAndWakesIt() {
        val before = remote.style()!!.revision
        assertTrue(select(RemoteStyleKind.TEMPLATE, CaptureMode.STORY_3.name))
        assertEquals(CaptureMode.STORY_3, screen.settings.captureMode)
        assertEquals(1, wakes)
        assertNotEquals("other phones must notice the change", before, remote.style()!!.revision)
        assertTrue("a collage has a style", select(RemoteStyleKind.COLLAGE_STYLE, CollageStyle.ANALOG.name))
        assertEquals(CollageStyle.ANALOG, screen.settings.collageStyle)
        assertTrue(select(RemoteStyleKind.COLLAGE_COLOR, CollageColor.NIGHT.name))
        assertEquals(CollageColor.NIGHT, screen.settings.collageColor)
        assertFalse("only a mosaic has tiles", select(RemoteStyleKind.MOSAIC_TILES, "4"))
        set { it.copy(captureMode = CaptureMode.MOSAIC_HEART) }
        assertTrue(select(RemoteStyleKind.MOSAIC_TILES, "4"))
        assertEquals(4, screen.settings.mosaicGrid)
        assertTrue(select(RemoteStyleKind.FRAME, "random"))
        assertEquals("random", screen.settings.selectedFrameId)
    }

    @Test
    fun aPhoneChoosesTheFrameOfTheTemplateAtHandAndItsColor() {
        screen = screen.copy(availableFrames = persistentListOf(FrameOption("none", "", null), FrameOption("design_a", "A", null, paper = 1), FrameOption("design_b", "B", null)))
        assertFalse("no frame, no color", select(RemoteStyleKind.FRAME_COLOR, CollageColor.NIGHT.name))
        assertTrue(select(RemoteStyleKind.FRAME, "design_a"))
        assertTrue(select(RemoteStyleKind.FRAME_COLOR, CollageColor.NIGHT.name))
        assertEquals(CollageColor.NIGHT, screen.settings.frameColor)
        assertTrue(select(RemoteStyleKind.FRAME_COLOR, "own"))
        assertNull(screen.settings.frameColor)
        assertTrue(select(RemoteStyleKind.FRAME, "design_b"))
        assertFalse("this one keeps its colors", select(RemoteStyleKind.FRAME_COLOR, CollageColor.NIGHT.name))
        assertTrue(select(RemoteStyleKind.TEMPLATE, CaptureMode.STORY_3.name))
        assertTrue(select(RemoteStyleKind.FRAME, "design_a"))
        assertTrue("chosen for a collage, seen on the collage", screen.settings.framesOnCollages)
    }

    @Test
    fun onlyABoomerangHasALength() {
        assertFalse(select(RemoteStyleKind.BOOMERANG_LENGTH, "3"))
        set { it.copy(captureMode = CaptureMode.BOOMERANG) }
        assertTrue(select(RemoteStyleKind.BOOMERANG_LENGTH, "3"))
        assertEquals(3, screen.settings.boomerangSec)
        assertFalse(select(RemoteStyleKind.BOOMERANG_LENGTH, "60"))
    }

    @Test
    fun onlyOfferedChoicesAreAccepted() {
        assertFalse(select(RemoteStyleKind.TEMPLATE, "NO_SUCH_TEMPLATE"))
        assertFalse("a template of another event", select(RemoteStyleKind.TEMPLATE, CaptureMode.SHAPE_RINGS.name))
        assertFalse("a single photo has no style", select(RemoteStyleKind.COLLAGE_STYLE, CollageStyle.ANALOG.name))
        assertFalse(select(RemoteStyleKind.FRAME, "../secret"))
        val look = CameraLook.entries.first { it != CameraLook.STANDARD }
        assertFalse("camera without looks", select(RemoteStyleKind.LOOK, "camera:${look.name}"))
        screen = screen.copy(cameraLooks = CameraLooks(looks = listOf(CameraLook.STANDARD, look)))
        assertTrue(select(RemoteStyleKind.LOOK, "camera:${look.name}"))
        assertEquals(look, screen.settings.cameraLook)
    }

    @Test
    fun aRunningSessionKeepsItsStyle() {
        screen = screen.copy(capture = CaptureUiState(isCaptureActive = true))
        assertNotNull(remote.style())
        assertFalse(select(RemoteStyleKind.TEMPLATE, CaptureMode.STORY_3.name))
        assertFalse(runBlocking { remote.trigger {} })
        assertEquals(0, wakes + captures)
    }
}
