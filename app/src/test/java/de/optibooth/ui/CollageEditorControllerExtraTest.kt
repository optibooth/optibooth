package de.optibooth.ui

import de.optibooth.render.CollageSlotData
import de.optibooth.render.OverlayRenderer
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.OptiboothSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class CollageEditorControllerExtraTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun dispatchers(d: CoroutineDispatcher) = object : DispatcherProvider {
        override val main = d
        override val mainImmediate = d
        override val io = d
        override val default = d
    }

    private fun files(dir: File, n: Int) = (1..n).map { File(dir, "$it.jpg").apply { writeBytes(byteArrayOf(it.toByte())) } }

    @Test
    fun aTemplateIsChosenThatTakesAllMarkedPhotos() {
        val party = OptiboothSettings(captureMode = CaptureMode.SINGLE)
        for (n in 2..CollageChoice.MAX_PHOTOS) assertTrue("$n photos", CollageChoice.templateFor(n, party).photoCount >= n)
        assertEquals("the template in use fits", CaptureMode.STRIP_3, CollageChoice.templateFor(3, party.copy(captureMode = CaptureMode.STRIP_3)))
        assertEquals("none may be left out", 4, CollageChoice.templateFor(4, party.copy(captureMode = CaptureMode.STRIP_3)).photoCount)
    }

    @Test
    fun `cleared slot stays cleared after shrinking and growing the template`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("g")
        val f = files(dir, 4)
        val repo = Repo(dir)
        val c = CollageEditorController(repo, dispatchers(d), TestScope(d), {}, { _, _ -> })
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.POLAROID_4), f)
        advanceUntilIdle()
        c.onAction(CollageEditorAction.ClearSlot(3))
        c.onAction(CollageEditorAction.ToggleSlotMirror(2))
        c.onAction(CollageEditorAction.ChangeMode(CaptureMode.SHAPE_RINGS))
        advanceUntilIdle()
        c.onAction(CollageEditorAction.ChangeMode(CaptureMode.POLAROID_4))
        advanceUntilIdle()
        assertNull("cleared photo must not come back", c.state.value.slots[3].file)
        assertTrue("mirror survives the round trip", c.state.value.slots[2].mirrored)
    }

    @Test
    fun `a save that ends after the editor was closed opens nothing`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("s")
        val opened = mutableListOf<File>()
        val messages = mutableListOf<Boolean>()
        val c = CollageEditorController(Repo(dir), dispatchers(d), TestScope(d), { opened += it }, { _, isError -> messages += isError })
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.SHAPE_RINGS), files(dir, 2))
        advanceUntilIdle()
        c.onAction(CollageEditorAction.SaveCollage())
        c.onAction(CollageEditorAction.Close)
        advanceUntilIdle()
        assertEquals("the gallery would cover the next guest's countdown", emptyList<File>(), opened)
        assertEquals("saved, without an error", listOf(false), messages)
    }

    @Test
    fun `typing the title is one undo step`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("t")
        var now = 1_000L
        val c = CollageEditorController(Repo(dir), dispatchers(d), TestScope(d), {}, { _, _ -> }, clock = { now })
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.SHAPE_RINGS, frameText = "Start"), files(dir, 2))
        advanceUntilIdle()
        for (t in listOf("S", "Sa", "Sal", "Salu", "Salut")) {
            c.onAction(CollageEditorAction.UpdateConfig { it.copy(frameText = t) })
            now += 200
        }
        assertEquals("Salut", c.state.value.config.frameText)
        c.onAction(CollageEditorAction.Undo)
        assertEquals("Start", c.state.value.config.frameText)
        assertFalse(c.state.value.canUndo)

        // a pause starts a new undo step
        c.onAction(CollageEditorAction.UpdateConfig { it.copy(frameText = "A") })
        now += 5_000
        c.onAction(CollageEditorAction.UpdateConfig { it.copy(frameText = "AB") })
        c.onAction(CollageEditorAction.Undo)
        assertEquals("A", c.state.value.config.frameText)
    }

    @Test
    fun `frames are fixed per slot - random setting never reaches the editor`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("s")
        val repo = Repo(dir)
        val c = CollageEditorController(repo, dispatchers(d), TestScope(d), {}, { _, _ -> })
        val settings = OptiboothSettings(
            captureMode = CaptureMode.POLAROID_FAN_3,
            selectedFrameId = "random",
            collageFramePool = setOf("custom_a", "custom_b")
        )
        c.openFromGallery(settings, files(dir, 3))
        advanceUntilIdle()
        assertEquals(listOf("none", "none", "none"), repo.previewFrames.last())
    }

    @Test
    fun `frame can be set per slot or for all slots and travels with the photo`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("pf")
        val repo = Repo(dir)
        val c = CollageEditorController(repo, dispatchers(d), TestScope(d), {}, { _, _ -> })
        val photos = files(dir, 3)
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.POLAROID_FAN_3, selectedFrameId = "custom_a", framesOnCollages = false), photos)
        advanceUntilIdle()
        assertEquals(listOf("custom_a", "custom_a", "custom_a"), repo.previewFrames.last())

        // one photo only; picking a frame switches collage frames back on
        c.onAction(CollageEditorAction.SetSlotFrame(1, "custom_b"))
        advanceUntilIdle()
        assertEquals(listOf("custom_a", "custom_b", "custom_a"), repo.previewFrames.last())
        assertTrue(c.state.value.config.framesOnCollages)

        // swap: the frame stays with its photo
        val second = c.state.value.slots[1].file
        c.onAction(CollageEditorAction.StartSwapSlot(1))
        c.onAction(CollageEditorAction.SelectSlot(0))
        advanceUntilIdle()
        assertEquals(second, c.state.value.slots[0].file)
        assertEquals(listOf("custom_b", "custom_a", "custom_a"), repo.previewFrames.last())

        // all slots, also the default for slots added later
        c.onAction(CollageEditorAction.SetSlotFrame(null, "none"))
        c.onAction(CollageEditorAction.ChangeMode(CaptureMode.POLAROID_4))
        advanceUntilIdle()
        assertEquals(listOf("none", "none", "none", "none"), repo.previewFrames.last())

        c.onAction(CollageEditorAction.Undo)
        c.onAction(CollageEditorAction.Undo)
        advanceUntilIdle()
        assertEquals(listOf("custom_b", "custom_a", "custom_a"), repo.previewFrames.last())

        c.onAction(CollageEditorAction.SaveCollage())
        advanceUntilIdle()
        assertEquals(listOf("custom_b", "custom_a", "custom_a"), repo.savedSlots?.map { it.frameId })
    }

    @Test
    fun `random pseudo frame cannot be assigned in the editor`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("rf")
        val repo = Repo(dir)
        val c = CollageEditorController(repo, dispatchers(d), TestScope(d), {}, { _, _ -> })
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.POLAROID_FAN_3, selectedFrameId = "custom_a"), files(dir, 3))
        advanceUntilIdle()
        c.onAction(CollageEditorAction.SetSlotFrame(0, "random"))
        advanceUntilIdle()
        assertEquals(listOf("none", "custom_a", "custom_a"), repo.previewFrames.last())
    }

    @Test
    fun `canvas tap selects the topmost slot`() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("h")
        val repo = Repo(dir).apply {
            rects = listOf(
                OverlayRenderer.SlotRect(0, 0, 600, 400, 0),
                OverlayRenderer.SlotRect(400, 300, 700, 500, 1) // overlaps slot 0, painted later
            )
        }
        val c = CollageEditorController(repo, dispatchers(d), TestScope(d), {}, { _, _ -> })
        c.openFromGallery(OptiboothSettings(captureMode = CaptureMode.SHAPE_RINGS), files(dir, 2))
        advanceUntilIdle()
        c.onAction(CollageEditorAction.TapCanvasNormalized(500f / 960f, 350f / 720f))
        assertEquals(1, c.state.value.selectedSlotIndex)
    }

    @Test
    fun `byte bounded lru evicts oldest and supports prefix invalidation`() {
        val lru = ByteBoundedLru<ByteArray>(100) { it.size.toLong() }
        lru.put("a|1", ByteArray(40))
        lru.put("b|1", ByteArray(40))
        lru.get("a|1")
        lru.put("c|1", ByteArray(40)) // evicts b (least recently used)
        assertNotNull(lru.get("a|1"))
        assertNull(lru.get("b|1"))
        assertEquals(80L, lru.bytes)
        lru.removeIf { it.startsWith("a|") }
        assertNull(lru.get("a|1"))
        assertEquals(40L, lru.bytes)
        lru.put("huge", ByteArray(500)) // newest entry is always kept
        assertNotNull(lru.get("huge"))
        assertEquals(1, lru.size)
    }

    private class Repo(private val dir: File) : CollageService {
        var rects: List<OverlayRenderer.SlotRect>? = null
        val previewConfigs = mutableListOf<CollageEditorConfig>()
        val previewFrames = mutableListOf<List<String>>()
        var savedConfig: CollageEditorConfig? = null
        var savedSlots: List<CollageSlotState>? = null
        override fun loadCollageSession(photoFile: File): CollageEditorSnapshot? = null
        override fun resolveCleanSource(galleryFile: File): ResolvedSource = ResolvedSource(galleryFile, false)
        override fun listSourcePhotos(): List<File> = emptyList()
        override fun buildCollageEditorPreview(
            slots: List<CollageSlotData?>,
            slotFrames: List<String>,
            config: CollageEditorConfig,
            maxW: Int,
            maxH: Int
        ): CollagePreviewResult {
            previewConfigs += config
            previewFrames += slotFrames
            return CollagePreviewResult(null, maxW, maxH, rects ?: listOf(OverlayRenderer.SlotRect(0, 0, maxW / 2, maxH, 0)))
        }
        override fun previewInLook(photoFile: File, look: de.optibooth.settings.CollageLook, maxPx: Int): android.graphics.Bitmap? = null
        override fun saveInLook(photoFile: File, look: de.optibooth.settings.CollageLook): Result<File> = Result.success(photoFile)
        override fun saveEditedCollage(
            slots: List<CollageSlotData?>,
            slotStates: List<CollageSlotState>,
            config: CollageEditorConfig,
            overwriteFile: File?
        ): Result<File> {
            savedConfig = config
            savedSlots = slotStates
            return Result.success(File(dir, "edited.jpg"))
        }
    }
}
