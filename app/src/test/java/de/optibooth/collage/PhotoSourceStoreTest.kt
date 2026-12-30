package de.optibooth.collage

import de.optibooth.render.CollageConfig
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotoSourceStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `saveCaptureRecipe stores raw sources and resolves clean source for gallery output`() {
        val baseDir = tempFolder.newFolder("files")
        val store = PhotoSourceStore(baseDir)
        val outputFile = File(baseDir, "IMG_20261213.jpg").apply { writeBytes(byteArrayOf(99)) }

        store.saveCaptureRecipe(
            outputFile = outputFile,
            rawShots = listOf(byteArrayOf(1, 2, 3)),
            mirror = true,
            mode = CaptureMode.SINGLE,
            frameId = "custom_2.svg",
            frameText = "Merry Christmas",
            config = CollageConfig(
                photoLook = PhotoLook.WARM_GOLD
            )
        )

        val resolved = store.resolveCleanSource(outputFile)
        val resolvedClean = resolved.file
        assertTrue(resolved.mirrored)
        assertNotEquals(outputFile.absolutePath, resolvedClean.absolutePath)
        assertTrue(resolvedClean.exists())
        assertEquals(3, resolvedClean.readBytes().size)

        // Identical raw bytes are deduplicated via SHA-256
        val id1 = store.saveRawSource(byteArrayOf(1, 2, 3))
        val id2 = store.saveRawSource(byteArrayOf(1, 2, 3))
        assertEquals(id1, id2)

        val session = store.loadSession(outputFile)
        assertNotNull(session)
        session!!
        assertEquals(CaptureMode.SINGLE, session.config.mode)
        assertEquals("custom_2.svg", session.config.frameId)
        assertEquals(PhotoLook.WARM_GOLD, session.config.photoLook)
        assertEquals(1, session.slots.size)
        assertEquals(resolvedClean.absolutePath, session.slots[0].file?.absolutePath)
        assertTrue(session.slots[0].mirrored)
    }

    @Test
    fun `deleteRecipeFor keeps shared sources until last referencing recipe is deleted`() {
        val baseDir = tempFolder.newFolder("files2")
        val store = PhotoSourceStore(baseDir)
        val firstOutput = File(baseDir, "IMG_1.jpg")
        val secondOutput = File(baseDir, "EDIT_2.jpg")

        store.saveCaptureRecipe(
            outputFile = firstOutput,
            rawShots = listOf(byteArrayOf(10, 20, 30)),
            mirror = false,
            mode = CaptureMode.SINGLE,
            frameId = "custom_2.svg",
            frameText = "Test",
            config = CollageConfig()
        )
        val cleanSource = store.resolveCleanSourceFile(firstOutput)
        assertTrue(cleanSource.exists())

        store.saveEditorRecipe(
            outputFile = secondOutput,
            config = CollageEditorConfig(mode = CaptureMode.SINGLE, frameId = "none"),
            slots = listOf(CollageSlotState(index = 0, file = cleanSource, mirrored = false))
        )

        // Delete first recipe -> shared source must remain
        store.deleteRecipeFor(firstOutput)
        assertNull(store.loadSession(firstOutput))
        assertTrue(cleanSource.exists())
        assertNotNull(store.loadSession(secondOutput))

        // Delete second recipe -> unreferenced source must be cleaned up
        store.deleteRecipeFor(secondOutput)
        assertNull(store.loadSession(secondOutput))
        assertFalse(cleanSource.exists())
    }

    @Test
    fun `a photo replaced in a collage does not stay behind`() {
        val baseDir = tempFolder.newFolder("files")
        val gone = mutableListOf<String>()
        val store = PhotoSourceStore(baseDir) { gone += it }
        val collage = File(baseDir, "COLLAGE_1.jpg").apply { writeBytes(byteArrayOf(99)) }
        fun save(vararg shots: ByteArray) = store.saveCaptureRecipe(
            outputFile = collage, rawShots = shots.toList(), mirror = false, mode = CaptureMode.SHAPE_RINGS,
            frameId = "none", frameText = "", config = CollageConfig()
        )
        val (a, b, c) = listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
        save(a, b)
        val replaced = store.saveRawSource(b)
        save(a, c)
        assertFalse("nothing refers to it any more, so deleting the collage would never delete it", store.sourceFile(replaced).exists())
        assertEquals(listOf(replaced), gone)
        assertEquals(2, store.listAllSources().size)
    }
}
