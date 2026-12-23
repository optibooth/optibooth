package de.optibooth.ui

import de.optibooth.render.CollageSlotData
import de.optibooth.render.OverlayRenderer
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.OptiboothSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import de.optibooth.render.CollagePreviewResult
import de.optibooth.collage.CollageEditorConfig
import de.optibooth.collage.CollageEditorSnapshot
import de.optibooth.collage.CollageService
import de.optibooth.collage.CollageSlotState
import de.optibooth.collage.ResolvedSource

@OptIn(ExperimentalCoroutinesApi::class)
class CollageEditorControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testDispatchers(dispatcher: CoroutineDispatcher) = object : DispatcherProvider {
        override val main: CoroutineDispatcher = dispatcher
        override val mainImmediate: CoroutineDispatcher = dispatcher
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
    }

    @Test
    fun `changeMode resizes slots while preserving assigned files and supports undo`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("gallery")
        val f1 = File(dir, "1.jpg").apply { writeBytes(byteArrayOf(1)) }
        val f2 = File(dir, "2.jpg").apply { writeBytes(byteArrayOf(2)) }
        val f3 = File(dir, "3.jpg").apply { writeBytes(byteArrayOf(3)) }
        val f4 = File(dir, "4.jpg").apply { writeBytes(byteArrayOf(4)) }

        val controller = CollageEditorController(
            collages = FakeRepo(dir),
            dispatchers = testDispatchers(dispatcher),
            scope = TestScope(dispatcher),
            onSaved = {},
            onMessage = { _, _ -> }
        )

        controller.openFromGallery(
            settings = OptiboothSettings(captureMode = CaptureMode.COLLAGE_4),
            galleryFiles = listOf(f1, f2, f3, f4)
        )
        advanceUntilIdle()

        assertEquals(4, controller.state.value.slots.size)
        assertEquals(f1, controller.state.value.slots[0].file)
        assertFalse(controller.state.value.canUndo)

        // Change to SINGLE then back to COLLAGE_4 preserves slots 2..4 via buffer
        controller.onAction(CollageEditorAction.ChangeMode(CaptureMode.SINGLE))
        advanceUntilIdle()
        assertEquals(CaptureMode.SINGLE, controller.state.value.config.mode)
        assertEquals(1, controller.state.value.slots.size)

        controller.onAction(CollageEditorAction.ChangeMode(CaptureMode.COLLAGE_4))
        advanceUntilIdle()
        assertEquals(4, controller.state.value.slots.size)
        assertEquals(f3, controller.state.value.slots[2].file)
        assertEquals(f4, controller.state.value.slots[3].file)

        // Undo restores SINGLE
        controller.onAction(CollageEditorAction.Undo)
        advanceUntilIdle()
        assertEquals(CaptureMode.SINGLE, controller.state.value.config.mode)
        assertEquals(1, controller.state.value.slots.size)
    }

    @Test
    fun `swapSlots and toggleSlotMirror update slots accurately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("gallery2")
        val f1 = File(dir, "a.jpg").apply { writeBytes(byteArrayOf(1)) }
        val f2 = File(dir, "b.jpg").apply { writeBytes(byteArrayOf(2)) }

        val controller = CollageEditorController(
            collages = FakeRepo(dir),
            dispatchers = testDispatchers(dispatcher),
            scope = TestScope(dispatcher),
            onSaved = {},
            onMessage = { _, _ -> }
        )

        controller.openFromGallery(
            settings = OptiboothSettings(captureMode = CaptureMode.COLLAGE_2),
            galleryFiles = listOf(f1, f2)
        )
        advanceUntilIdle()

        controller.onAction(CollageEditorAction.ToggleSlotMirror(0))
        assertTrue(controller.state.value.slots[0].mirrored)

        controller.onAction(CollageEditorAction.StartSwapSlot(0))
        assertEquals(0, controller.state.value.swapSourceIndex)
        controller.onAction(CollageEditorAction.SelectSlot(1))

        assertEquals(f2, controller.state.value.slots[0].file)
        assertEquals(f1, controller.state.value.slots[1].file)
        assertTrue(controller.state.value.slots[1].mirrored)
        assertNull(controller.state.value.swapSourceIndex)
    }

    @Test
    fun `updateConfig changes theme and look and saveCollage triggers onSaved`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("gallery3")
        val f1 = File(dir, "a.jpg").apply { writeBytes(byteArrayOf(1)) }
        var savedFile: File? = null

        val controller = CollageEditorController(
            collages = FakeRepo(dir),
            dispatchers = testDispatchers(dispatcher),
            scope = TestScope(dispatcher),
            onSaved = { savedFile = it },
            onMessage = { _, _ -> }
        )

        controller.openFromGallery(
            settings = OptiboothSettings(captureMode = CaptureMode.COLLAGE_2),
            galleryFiles = listOf(f1)
        )
        advanceUntilIdle()

        controller.onAction(
            CollageEditorAction.UpdateConfig {
                it.copy(showFooter = false, photoLook = PhotoLook.WARM_GOLD)
            }
        )
        assertFalse(controller.state.value.config.showFooter)
        assertEquals(PhotoLook.WARM_GOLD, controller.state.value.config.photoLook)

        controller.onAction(CollageEditorAction.SaveCollage(overwrite = false))
        advanceUntilIdle()

        assertEquals("edited.jpg", savedFile?.name)
        assertFalse(controller.state.value.isOpen)
    }

    private class FakeRepo(private val dir: File) : CollageService {
        override fun loadCollageSession(photoFile: File): CollageEditorSnapshot? = null
        override fun resolveCleanSource(galleryFile: File): ResolvedSource = ResolvedSource(galleryFile, false)
        override fun listSourcePhotos(): List<File> = emptyList()
        override fun buildCollageEditorPreview(
            slots: List<CollageSlotData?>,
            slotFrames: List<String>,
            config: CollageEditorConfig,
            maxW: Int,
            maxH: Int
        ): CollagePreviewResult = CollagePreviewResult(
            bitmap = null,
            canvasWidth = maxW,
            canvasHeight = maxH,
            slotRects = listOf(OverlayRenderer.SlotRect(0, 0, maxW / 2, maxH, 0))
        )
        override fun saveEditedCollage(
            slots: List<CollageSlotData?>,
            slotStates: List<CollageSlotState>,
            config: CollageEditorConfig,
            overwriteFile: File?
        ): Result<File> = Result.success(overwriteFile ?: File(dir, "edited.jpg"))
    }

    @Test
    fun `mosaic grid level drives photo slots, restores buffered photos and undoes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("gallery_mosaic")
        val files = (1..5).map { File(dir, "$it.jpg").apply { writeBytes(byteArrayOf(it.toByte())) } }
        val controller = CollageEditorController(
            collages = FakeRepo(dir),
            dispatchers = testDispatchers(dispatcher),
            scope = TestScope(dispatcher),
            onSaved = {},
            onMessage = { _, _ -> }
        )
        controller.openFromGallery(
            settings = OptiboothSettings(captureMode = CaptureMode.SHAPE_HEART, mosaicGrid = 5),
            galleryFiles = files
        )
        advanceUntilIdle()
        assertEquals(4, controller.state.value.slots.size)

        controller.onAction(CollageEditorAction.UpdateConfig { it.copy(mosaicGrid = 1) })
        advanceUntilIdle()
        assertEquals("grid 1 = one photo fills the shape", 1, controller.state.value.slots.size)

        controller.onAction(CollageEditorAction.UpdateConfig { it.copy(mosaicGrid = 2) })
        advanceUntilIdle()
        assertEquals(4, controller.state.value.slots.size)
        assertEquals("growing again restores the previously assigned photo", files[3], controller.state.value.slots[3].file)

        controller.onAction(CollageEditorAction.UpdateConfig { it.copy(mosaicGrid = 9) })
        advanceUntilIdle()
        assertEquals("clamped to 5", 5, controller.state.value.config.mosaicGrid)
        assertEquals(4, controller.state.value.slots.size)

        controller.onAction(CollageEditorAction.Undo)
        advanceUntilIdle()
        assertEquals(2, controller.state.value.config.mosaicGrid)

        // non-mosaic templates ignore the grid
        controller.onAction(CollageEditorAction.ChangeMode(CaptureMode.COLLAGE_2))
        advanceUntilIdle()
        assertEquals(2, controller.state.value.slots.size)
    }
}
