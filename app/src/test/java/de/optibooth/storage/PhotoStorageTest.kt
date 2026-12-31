package de.optibooth.storage

import de.optibooth.io.AtomicFiles
import de.optibooth.render.CollageConfig
import de.optibooth.settings.CaptureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

class PhotoStorageTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeGallery : PublicGallery {
        val exported = linkedMapOf<String, ByteArray>()
        val deleted = mutableListOf<String>()
        var deletedAll = false

        override fun export(displayName: String, mimeType: String, write: (OutputStream) -> Unit) {
            exported[displayName] = ByteArrayOutputStream().also(write).toByteArray()
        }

        override fun delete(displayName: String) {
            deleted += displayName
            exported.remove(displayName)
        }

        override fun deleteAll() {
            deletedAll = true
            exported.clear()
        }
    }

    private lateinit var filesDir: File
    private lateinit var gallery: FakeGallery
    private var now = 10_000_000L
    private lateinit var storage: PhotoStorage

    @Before
    fun setUp() {
        filesDir = tmp.newFolder("files")
        gallery = FakeGallery()
        storage = PhotoStorage(filesDir, gallery, clock = { now })
    }

    private fun capture(name: String, vararg shots: ByteArray): File {
        val out = File(storage.photosDir, name)
        storage.publish(out, byteArrayOf(9, 9), "image/jpeg")
        storage.sources.saveCaptureRecipe(
            outputFile = out,
            rawShots = shots.toList(),
            mirror = false,
            mode = if (shots.size > 1) CaptureMode.POLAROID_4 else CaptureMode.SINGLE,
            frameId = "none",
            frameText = "",
            config = CollageConfig()
        )
        return out
    }

    private fun sourceFiles(): List<File> = storage.sources.sourcesDir.listFiles().orEmpty().toList()

    private fun recipeFile(photo: File) = File(filesDir, "recipes/${photo.nameWithoutExtension}.json")

    private fun thumb(photo: File): File =
        File(filesDir, "share_thumbs/${photo.name}.320.jpg").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }

    @Test
    fun deleteRemovesPhotoRecipeSourcesThumbnailsAndGalleryCopy() {
        val photo = capture("IMG_1.jpg", byteArrayOf(1, 2, 3))
        val t = thumb(photo)
        assertEquals(1, sourceFiles().size)
        assertTrue(photo.name in gallery.exported)

        assertTrue(storage.delete(photo))

        assertFalse(photo.exists())
        assertFalse("recipe must go with the photo", recipeFile(photo).exists())
        assertTrue("clean sources must not outlive the photo (GDPR)", sourceFiles().isEmpty())
        assertFalse("share thumbnail must go", t.exists())
        assertTrue(photo.name in gallery.deleted)
        assertEquals(0, storage.savedCount.value)
    }

    @Test
    fun deleteCompletesTheChainEvenIfThePhotoIsAlreadyGone() {
        val photo = capture("IMG_2.jpg", byteArrayOf(4, 5, 6))
        photo.delete() // e.g. a previous delete died after removing the file

        assertTrue(storage.delete(photo))

        assertFalse(recipeFile(photo).exists())
        assertTrue(sourceFiles().isEmpty())
        assertTrue(photo.name in gallery.deleted)
    }

    @Test
    fun deleteKeepsSourcesStillUsedByAnotherPhoto() {
        val shared = byteArrayOf(7, 7, 7)
        val a = capture("IMG_A.jpg", shared)
        val b = capture("COLLAGE_4_B.jpg", shared, byteArrayOf(8, 8))

        storage.delete(a)

        assertEquals(2, sourceFiles().size)
        assertNotNull(storage.sources.loadSession(b))
    }

    @Test
    fun singleShotsOfACollageStayInTheGalleryUntilEverythingIsDeleted() {
        val collage = capture("COLLAGE_4_C.jpg", byteArrayOf(1), byteArrayOf(2))
        storage.exportSingleShots(collage.nameWithoutExtension, listOf(byteArrayOf(1), byteArrayOf(2)))
        val singles = setOf("COLLAGE_4_C_shot1.jpg", "COLLAGE_4_C_shot2.jpg")

        storage.delete(collage)
        assertEquals("the operator keeps the single shots of a deleted collage", singles, gallery.exported.keys)
        storage.deleteAll()
        assertTrue("\"delete all\" must leave no public copy", gallery.exported.isEmpty())

        storage.systemGalleryExportEnabled = false
        storage.exportSingleShots("COLLAGE_4_D", listOf(byteArrayOf(1)))
        assertTrue("no public copies while the operator switched them off", gallery.exported.isEmpty())
    }

    @Test
    fun deleteAllWipesEverything() {
        capture("IMG_1.jpg", byteArrayOf(1))
        capture("IMG_2.jpg", byteArrayOf(2))

        storage.deleteAll()

        assertTrue(storage.list().isEmpty())
        assertTrue(sourceFiles().isEmpty())
        assertTrue(File(filesDir, "recipes").listFiles()!!.isEmpty())
        assertTrue(gallery.deletedAll)
        assertEquals(0, storage.savedCount.value)
    }

    @Test
    fun republishUnderTheSameBaseNameKeepsTheRecipe() {
        // Deliberate invariant: a JPEG → WebP re-save keeps the base name, so the recipe now
        // describes the new file. Dropping it would make the collage no longer re-editable.
        val jpg = capture("COLLAGE_4_X.jpg", byteArrayOf(1), byteArrayOf(2))
        val webp = storage.overwriteTarget(jpg, "webp")!!

        storage.publish(webp, byteArrayOf(5), "image/webp", replaces = jpg)

        assertFalse(jpg.exists())
        assertTrue(webp.exists())
        assertTrue("recipe survives the format switch", recipeFile(webp).exists())
        assertNotNull(storage.sources.loadSession(webp))
        assertEquals(2, sourceFiles().size)
        assertTrue("gallery copy of the old format is retired", jpg.name in gallery.deleted)
        assertEquals(listOf(webp), storage.list())
    }

    @Test
    fun republishUnderAnotherNameDropsTheReplacedRecipe() {
        val old = capture("IMG_OLD.jpg", byteArrayOf(3))
        val other = File(storage.photosDir, "EDIT_NEW.jpg")

        storage.publish(other, byteArrayOf(6), "image/jpeg", replaces = old)

        assertFalse(old.exists())
        assertFalse(recipeFile(old).exists())
        assertTrue(sourceFiles().isEmpty())
    }

    @Test
    fun publishFileMovesTheTempIntoPlaceWithoutLeftovers() {
        val target = storage.newOutputFile("BOOM_", "mp4")
        val temp = storage.newTempFile(target)
        assertTrue(AtomicFiles.isTempFile(temp))
        assertEquals(storage.photosDir.absolutePath, temp.parentFile!!.absolutePath)
        temp.writeBytes(byteArrayOf(0, 0, 0, 24))

        storage.publishFile(temp, target, "video/mp4")

        assertFalse(temp.exists())
        assertEquals(4L, target.length())
        assertEquals(listOf(target.name), storage.photosDir.list()!!.toList())
        assertEquals(4, gallery.exported[target.name]!!.size)
        assertEquals(1, storage.savedCount.value)
    }

    @Test
    fun prepareRemovesTempLeftoversAndOldOrphansButKeepsFreshOnes() {
        val keep = capture("IMG_KEEP.jpg", byteArrayOf(1))
        val gone = capture("IMG_GONE.jpg", byteArrayOf(2))
        gone.delete() // photo vanished without the delete chain (crash, older app version)
        val crashedTemp = storage.newTempFile(File(storage.photosDir, "BOOM_1.mp4")).apply { writeBytes(byteArrayOf(1)) }
        val unreferenced = storage.sources.sourceFile(storage.sources.saveRawSource(byteArrayOf(3)))
        val fresh = storage.sources.sourceFile(storage.sources.saveRawSource(byteArrayOf(4)))

        val old = now - PhotoStorage.ORPHAN_GRACE_MS - 1
        File(filesDir, "recipes").listFiles()!!.forEach { it.setLastModified(old) }
        sourceFiles().forEach { it.setLastModified(old) }
        fresh.setLastModified(now) // in-flight capture: source written, recipe not yet

        storage.prepare()
        storage.sweepOrphans()

        assertFalse(crashedTemp.exists())
        assertTrue(recipeFile(keep).exists())
        assertFalse("recipe of a vanished photo is swept", recipeFile(gone).exists())
        assertFalse("unreferenced old source is swept", unreferenced.exists())
        assertTrue("sources within the grace period survive", fresh.exists())
        assertNotNull(storage.sources.loadSession(keep))
        assertEquals(2, sourceFiles().size) // keep's source + fresh
        assertNull(storage.sources.loadSession(gone))
    }

    @Test
    fun anUnreadableRecipeNeverCostsAPhotoItsSources() {
        val photo = capture("IMG_KEEP.jpg", byteArrayOf(1))
        recipeFile(photo).writeText("{ written by a newer version")
        val old = now - PhotoStorage.ORPHAN_GRACE_MS - 1
        sourceFiles().forEach { it.setLastModified(old) }
        recipeFile(photo).setLastModified(old)

        PhotoStorage(filesDir, gallery, clock = { now }).sweepOrphans()

        assertEquals("the clean source belongs to a photo that still exists", 1, sourceFiles().size)
    }

    @Test
    fun deletingAPhotoRemovesTheThumbnailsOfItsSingleShots() {
        val photo = capture("IMG_1.jpg", byteArrayOf(1))
        val thumbs = storage.shareThumbsDir.apply { mkdirs() }
        val ofSource = File(thumbs, ShareThumbnails.prefixFor(sourceFiles().single().name) + "1.1.view.jpg").apply { writeBytes(byteArrayOf(1)) }

        storage.delete(photo)

        assertFalse("nothing derived may outlive the photo", ofSource.exists())
    }

    @Test
    fun aDeletedPhotoDoesNotComeBackWithANewLook() {
        val photo = capture("COLLAGE_1.jpg", byteArrayOf(1, 2, 3))
        assertTrue(storage.delete(photo)) // while the new look was being drawn
        val saved = runCatching { storage.publish(photo, byteArrayOf(8, 8), "image/jpeg", replaces = photo) }
        assertTrue(saved.exceptionOrNull() is java.io.IOException)
        assertFalse(photo.exists())
        assertFalse("nor its public copy", photo.name in gallery.exported)
    }
}
