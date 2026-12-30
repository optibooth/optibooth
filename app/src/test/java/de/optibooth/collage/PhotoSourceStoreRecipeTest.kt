package de.optibooth.collage

import de.optibooth.render.CollageConfig
import de.optibooth.render.FrameAssignment
import de.optibooth.render.ImageMath
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotoSourceStoreRecipeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `editor recipe keeps empty middle slot - photos do not shift on re-edit`() {
        val base = tempFolder.newFolder("files")
        val store = PhotoSourceStore(base)
        val a = File(base, "sources").apply { mkdirs() }.let { File(it, store.saveRawSource(byteArrayOf(1, 1))) }
        val c = File(base, "sources").let { File(it, store.saveRawSource(byteArrayOf(3, 3, 3))) }
        val out = File(base, "EDIT_1.jpg")
        val config = CollageEditorConfig(
            mode = CaptureMode.COLLAGE_4, look = CollageLook(CollageStyle.FESTIVE, Occasion.WEDDING, CollageColor.BLACK), date = LocalDate.of(2025, 6, 14)
        )

        store.saveEditorRecipe(
            out, config,
            listOf(
                CollageSlotState(0, a, mirrored = true, frameId = "custom_a"),
                CollageSlotState(1, null, frameId = "custom_b"),
                CollageSlotState(2, c, frameId = "random"),
                CollageSlotState(3, null)
            )
        )

        val session = store.loadSession(out)!!
        assertEquals(4, session.slots.size)
        assertEquals(a, session.slots[0].file)
        assertTrue(session.slots[0].mirrored)
        assertNull("gap stays a gap", session.slots[1].file)
        assertEquals("photo stays in slot 2", c, session.slots[2].file)
        assertNull(session.slots[3].file)
        assertEquals((0..3).toList(), session.slots.map { it.index })
        assertEquals("fixed frame per slot, empty slots included", listOf("custom_a", "custom_b", "none", "none"), session.slots.map { it.frameId })
        assertEquals(LocalDate.of(2025, 6, 14), session.config.date)
        assertEquals(CollageLook(CollageStyle.FESTIVE, Occasion.WEDDING, CollageColor.BLACK), session.config.look)
    }

    @Test
    fun `legacy recipe without slot indices still loads sequentially`() {
        val base = tempFolder.newFolder("legacy")
        val store = PhotoSourceStore(base)
        val id = store.saveRawSource(byteArrayOf(7, 7, 7))
        val out = File(base, "IMG_old.jpg")
        File(base, "recipes").apply { mkdirs() }
        File(base, "recipes/IMG_old.json").writeText(
            """{"mode":"COLLAGE_2","frameId":"none","frameText":"x","slots":[{"sourceId":"$id","mirrored":true},{"sourceId":"$id"}],"unknownFutureField":1}"""
        )
        val session = store.loadSession(out)!!
        assertEquals(2, session.slots.size)
        assertTrue(session.slots[0].mirrored)
        assertFalse(session.slots[1].mirrored)
        assertEquals(listOf("none", "none"), session.slots.map { it.frameId })
    }

    @Test
    fun `legacy pool recipe replays the seeded frames it was rendered with`() {
        val base = tempFolder.newFolder("legacyPool")
        val store = PhotoSourceStore(base)
        val id = store.saveRawSource(byteArrayOf(7, 7, 7))
        File(base, "recipes").apply { mkdirs() }
        File(base, "recipes/IMG_pool.json").writeText(
            """{"mode":"COLLAGE_4","frameId":"custom_a","frameText":"x","framePool":["custom_a","custom_b","custom_c"],
               "slots":[{"sourceId":"$id","index":0}],"slotCount":4}"""
        )
        val session = store.loadSession(File(base, "IMG_pool.jpg"))!!
        // no stored seed → derived from the first source, exactly like the original capture render
        val expected = FrameAssignment.assign(4, "custom_a", listOf("custom_a", "custom_b", "custom_c"), ImageMath.fingerprint(byteArrayOf(7, 7, 7)))
        assertEquals(expected, session.slots.map { it.frameId })
    }

    @Test
    fun `mosaics of older versions stay mosaics`() {
        val base = tempFolder.newFolder("mosaic")
        val store = PhotoSourceStore(base)
        val id = store.saveRawSource(byteArrayOf(1, 2, 3))
        val slots = (0..3).joinToString(",") { """{"sourceId":"$id","index":$it}""" }
        fun load(name: String, extra: String): CollageEditorSnapshot {
            File(base, "recipes").apply { mkdirs() }.let { File(it, "$name.json") }
                .writeText("""{"mode":"SHAPE_HEART","frameId":"none","frameText":"x","mosaicGrid":4,"slots":[$slots],"slotCount":4$extra}""")
            return store.loadSession(File(base, "$name.jpg"))!!
        }
        val old = load("OLD", "")
        assertEquals("up to 1.11 the name meant the mosaic", CaptureMode.MOSAIC_HEART, old.config.mode)
        assertEquals("as fine as it was made", 4, old.config.look.mosaicColumns)
        assertEquals("every photo keeps its place", old.slots.size, old.config.photoCount)
        assertEquals(CaptureMode.SHAPE_HEART, load("NEW", ""","captureDate":"2026-12-30"""").config.mode)
    }

    @Test
    fun `capture recipe freezes the randomly assigned frames`() {
        val base = tempFolder.newFolder("seed")
        val store = PhotoSourceStore(base)
        val shots = listOf(ByteArray(2000) { 1 }, ByteArray(2000) { 2 }, ByteArray(2000) { 3 })
        val out = File(base, "COLLAGE_3_x.jpg")
        val pool = setOf("custom_a", "custom_b", "custom_c")
        store.saveCaptureRecipe(
            out, shots, mirror = false, mode = CaptureMode.FILMSTRIP_3, frameId = "custom_a", frameText = "t",
            config = CollageConfig(framePool = pool)
        )
        val session = store.loadSession(out)!!
        // exactly what the renderer drew (seed from the first shot)
        val drawn = FrameAssignment.assign(3, "custom_a", pool, FrameAssignment.seedFor(shots.first()))
        assertEquals(drawn, session.slots.map { it.frameId })
        assertNotNull(session.config.date)

        // re-saving from the editor keeps them even if the template gets more slots later
        store.saveEditorRecipe(out, session.config, session.slots)
        assertEquals(drawn, store.loadSession(out)!!.slots.map { it.frameId })
    }

    @Test
    fun `single capture keeps its frame even with a collage pool configured`() {
        val base = tempFolder.newFolder("single")
        val store = PhotoSourceStore(base)
        val out = File(base, "IMG_x.jpg")
        store.saveCaptureRecipe(
            out, listOf(ByteArray(500) { 9 }), mirror = false, mode = CaptureMode.SINGLE, frameId = "custom_z", frameText = "t",
            config = CollageConfig(framePool = setOf("custom_a", "custom_b"))
        )
        assertEquals(listOf("custom_z"), store.loadSession(out)!!.slots.map { it.frameId })
    }

    @Test
    fun `truncated source is repaired on dedupe and writes leave no temp files`() {
        val base = tempFolder.newFolder("trunc")
        val store = PhotoSourceStore(base)
        val bytes = ByteArray(4096) { (it % 251).toByte() }
        val id = store.saveRawSource(bytes)
        val f = store.sourceFile(id)
        f.writeBytes(bytes.copyOf(100)) // simulate a crash mid-write of the old non-atomic code
        assertEquals(id, store.saveRawSource(bytes))
        assertEquals(bytes.size.toLong(), f.length())
        assertTrue(File(base, "sources").listFiles()!!.none { it.name.startsWith(".") })
        assertEquals(1, store.listAllSources().size)
    }

    @Test
    fun `delete keeps sources shared with other recipes (indexed)`() {
        val base = tempFolder.newFolder("del")
        val store = PhotoSourceStore(base)
        val shared = byteArrayOf(4, 4)
        val own = byteArrayOf(5, 5)
        val o1 = File(base, "IMG_1.jpg")
        val o2 = File(base, "IMG_2.jpg")
        store.saveCaptureRecipe(o1, listOf(shared, own), false, CaptureMode.COLLAGE_2, "none", "", CollageConfig())
        store.saveCaptureRecipe(o2, listOf(shared), false, CaptureMode.SINGLE, "none", "", CollageConfig())
        val sharedFile = store.sourceFile(store.saveRawSource(shared))
        val ownFile = store.sourceFile(store.saveRawSource(own))

        // a fresh store instance must rebuild the index from disk
        val reopened = PhotoSourceStore(base)
        reopened.deleteRecipeFor(o1)
        assertTrue(sharedFile.exists())
        assertFalse(ownFile.exists())
        reopened.deleteRecipeFor(o2)
        assertFalse(sharedFile.exists())

        // overwriting a recipe re-indexes its references
        val third = PhotoSourceStore(base)
        third.saveCaptureRecipe(o1, listOf(own), false, CaptureMode.SINGLE, "none", "", CollageConfig())
        third.saveCaptureRecipe(o1, listOf(shared), false, CaptureMode.SINGLE, "none", "", CollageConfig())
        third.saveCaptureRecipe(o2, listOf(own), false, CaptureMode.SINGLE, "none", "", CollageConfig())
        third.deleteRecipeFor(o1)
        assertFalse("only IMG_1 referenced it", sharedFile.exists())
        assertTrue("still referenced by IMG_2", ownFile.exists())
    }
}
