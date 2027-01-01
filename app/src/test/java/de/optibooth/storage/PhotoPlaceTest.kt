package de.optibooth.storage

import de.optibooth.collage.PhotoSourceStore
import de.optibooth.render.CollageConfig
import de.optibooth.settings.CaptureMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Photos in the public folder: the move there and back, what stays after a delete, and the return after a reinstall. */
class PhotoPlaceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class OldCopies : PublicGallery {
        val files = linkedMapOf<String, ByteArray>()

        /** Name and content: a replaced file is hidden again until it is announced once more. */
        val announced = mutableSetOf<Pair<String, List<Byte>>>()
        override fun announce(file: File) { announced += seen(file) }
        override fun announceMissed(dir: File) = dir.walkTopDown().filter { it.isFile }.forEach(::announce)
        fun seen(file: File) = file.name to file.readBytes().toList()
        override fun export(displayName: String, mimeType: String, write: (OutputStream) -> Unit) = error("no second copy of $displayName")
        override fun delete(displayName: String) { files.remove(displayName) }
        override fun deleteAll() = files.clear()
        override fun removeCopies(isObsolete: (PublicCopy) -> Boolean): Int {
            val gone = files.filter { (name, bytes) -> isObsolete(PublicCopy(name, bytes.size.toLong(), SHOT_AT) { bytes.inputStream() }) }.keys.toList()
            gone.forEach(files::remove)
            return gone.size
        }
    }

    private lateinit var filesDir: File
    private lateinit var publicDir: File
    private val copies = OldCopies()
    private var now = System.currentTimeMillis()
    private lateinit var storage: PhotoStorage

    @Before
    fun setUp() {
        filesDir = tmp.newFolder("files")
        publicDir = File(tmp.root, "Documents/Optibooth")
        storage = start()
    }

    private fun start() = PhotoStorage(filesDir, copies, publicDir, clock = { now }).apply { prepare(); sweepOrphans() }

    private fun capture(name: String, vararg shots: ByteArray, to: PhotoStorage = storage): File {
        val out = to.publish(File(to.photosDir, name), byteArrayOf(9, 9), "image/jpeg")
        to.sources.saveCaptureRecipe(
            outputFile = out, rawShots = shots.toList(), mirror = false,
            mode = if (shots.size > 1) CaptureMode.POLAROID_4 else CaptureMode.SINGLE,
            frameId = "none", frameText = "", config = CollageConfig()
        )
        return out
    }

    private fun publicFiles() = publicDir.walkTopDown().filter { it.isFile }.map { it.name }.toSet()
    private fun hiddenFromGalleryApps() =
        publicDir.walkTopDown().filter { it.isFile && copies.seen(it) !in copies.announced }.map { it.name }.toList()

    private fun assertAllAnnounced(after: String) = assertEquals(
        "Gallery apps do not see these files after $after: every write to the public folder has to end with PhotoStorage.announce()",
        emptyList<String>(), hiddenFromGalleryApps()
    )

    private fun appFiles() = listOf("photos", "sources", "recipes").flatMap { File(filesDir, it).list().orEmpty().toList() }.toSet()
    private fun shot(vararg bytes: Byte) = PhotoSourceStore.sourceIdOf(bytes)

    @Test
    fun everyPhotoExistsOnceAndKeepsItsDateAndRecipe() {
        val photo = capture(PHOTO, byteArrayOf(1))
        photo.setLastModified(SHOT_AT)

        assertEquals(MoveResult.MOVED, storage.moveTo(publicFolder = true))
        storage.cleanUpAfterMove()

        assertEquals(setOf(PHOTO, "$BASE.json", shot(1)), publicFiles())
        assertTrue("a second copy wastes the storage: ${appFiles()}", appFiles().isEmpty())
        val moved = storage.list().single()
        assertEquals(File(publicDir, PHOTO), moved)
        assertEquals("the gallery sorts by the date", SHOT_AT, moved.lastModified())
        assertNotNull(storage.sources.loadSession(moved))
        assertEquals("the next start finds the photos there", listOf(moved), start().list())
        assertEquals(MoveResult.UNCHANGED, storage.moveTo(publicFolder = true))
    }

    @Test
    fun aFileHandedOutBeforeTheMoveStillMeansThePhoto() {
        val old = capture(PHOTO, byteArrayOf(1))
        val target = storage.newOutputFile("IMG_", "jpg")
        val clip = storage.newOutputFile("BOOM_", "mp4")
        val temp = storage.newTempFile(clip).apply { writeBytes(byteArrayOf(5)) }
        storage.moveTo(publicFolder = true)
        storage.cleanUpAfterMove()

        val saved = storage.publish(target, byteArrayOf(7), "image/jpeg")
        assertEquals("a photo taken during the move must not get lost at the old place", publicDir, saved.parentFile)
        val video = storage.publishFile(temp, clip, "video/mp4")
        assertArrayEquals(byteArrayOf(5), File(publicDir, video.name).readBytes())
        assertEquals(File(publicDir, "$BASE.webp"), storage.overwriteTarget(old, "webp"))
        assertTrue(storage.delete(old))
        assertFalse(File(publicDir, PHOTO).exists())
    }

    @Test
    fun aCrashLeavesOneCompleteSet() {
        capture(PHOTO, byteArrayOf(1))
        // Killed while copying: the old place still counts, half a copy does no harm.
        publicDir.mkdirs()
        File(publicDir, ".$PHOTO.tmp-1").writeBytes(byteArrayOf(9))
        assertEquals(File(filesDir, "photos/$PHOTO"), start().list().single())

        storage = start().also { it.moveTo(publicFolder = true) }
        // Killed before the old files were deleted.
        assertTrue(PHOTO in appFiles())
        storage = start()
        assertTrue(appFiles().isEmpty())
        assertEquals(File(publicDir, PHOTO), storage.list().single())
    }

    @Test
    fun whatWasDeletedNeverComesBackWithAMove() {
        val photo = capture(PHOTO, byteArrayOf(1))
        storage.moveTo(publicFolder = true)
        storage.delete(photo) // the old files are still there
        storage.moveTo(publicFolder = false)

        assertTrue(storage.list().isEmpty())
        assertTrue(appFiles().isEmpty())
    }

    @Test
    fun aCopyOfAnInterruptedMoveGoesWithThePhoto() {
        val photo = capture(PHOTO, byteArrayOf(1))
        publicDir.mkdirs()
        photo.copyTo(File(publicDir, PHOTO)) // killed after this file

        storage = start()
        storage.delete(photo)
        storage.moveTo(publicFolder = true)

        assertTrue("a deleted photo came back: ${storage.list()}", storage.list().isEmpty())
    }

    @Test
    fun aMoveThatFailsKeepsThePhotosWhereTheyAre() {
        val photo = capture(PHOTO, byteArrayOf(1))
        publicDir.parentFile!!.mkdirs()
        publicDir.writeText("a file where the folder should be")

        assertEquals(MoveResult.FAILED, storage.moveTo(publicFolder = true))

        assertEquals(listOf(photo), storage.list())
        assertNotNull(storage.sources.loadSession(photo))
    }

    @Test
    fun aMoveIntoAUsedFolderKeepsThePhotosInIt() {
        publicDir.mkdirs()
        File(publicDir, OTHER).writeBytes(byteArrayOf(3)) // e.g. the app data was cleared
        capture(PHOTO, byteArrayOf(1))

        storage.moveTo(publicFolder = true)
        storage.cleanUpAfterMove()

        assertEquals(setOf(PHOTO, OTHER), storage.list().map { it.name }.toSet())
    }

    @Test
    fun theShotsOfADeletedCollageStayUntilTheyAreDeletedThemselves() {
        storage.moveTo(publicFolder = true)
        val collage = capture(COLLAGE, byteArrayOf(1), byteArrayOf(2))
        val single = capture(PHOTO, byteArrayOf(3))

        storage.delete(collage)
        storage.delete(single)

        assertEquals("shots of the collage stay, the one of the photo goes", setOf(shot(1), shot(2)), publicFiles())
        assertFalse("the guest gallery must not list the shots of a deleted collage", storage.sources.isInUse(shot(1)))
        assertEquals("the booth shows them", setOf(shot(1), shot(2)), storage.sources.listAllSources().map { it.name }.toSet())

        now += 2 * PhotoStorage.ORPHAN_GRACE_MS
        storage = start()
        assertEquals("nor may the next start sweep them", setOf(shot(1), shot(2)), publicFiles())
        storage.moveTo(publicFolder = false)
        storage.cleanUpAfterMove()
        assertEquals("nor a move into the app", setOf(shot(1), shot(2)), publicFiles())
        storage.deleteAll()
        assertTrue("\"delete all\" means all", publicFiles().isEmpty())
    }

    @Test
    fun theShotsOfCollagesGoAlongOnRequest() {
        storage.moveTo(publicFolder = true)
        val collage = capture(COLLAGE, byteArrayOf(1), byteArrayOf(2))
        val single = capture(PHOTO, byteArrayOf(2)) // shares a shot
        val other = capture(OTHER, byteArrayOf(3))

        assertEquals("the shared one is still in use", 1, storage.sources.shotsLeftBy(listOf(collage)))
        assertEquals("the shot of a single photo never stays", 0, storage.sources.shotsLeftBy(listOf(other)))
        assertEquals(2, storage.sources.shotsLeftBy(listOf(collage, single)))

        assertEquals(0, storage.delete(listOf(collage, other), withShots = true))

        assertEquals(setOf(PHOTO, "$BASE.json", shot(2)), publicFiles())
        assertEquals(1, storage.savedCount.value)
    }

    @Test
    fun deletingAnOriginalKeepsThePhotoMadeOfIt() {
        storage.moveTo(publicFolder = true)
        val collage = capture(COLLAGE, byteArrayOf(1), byteArrayOf(2))

        assertTrue(storage.delete(storage.sources.sourceFile(shot(1))))

        assertEquals(setOf(COLLAGE, COLLAGE.replace(".jpg", ".json"), shot(2)), publicFiles())
        assertEquals("the other shot can still be edited", listOf(false, true), storage.sources.loadSession(collage)!!.slots.map { it.file != null })
        assertEquals(1, storage.savedCount.value)
    }

    @Test
    fun anUnreadableRecipeTakesItsShotsAlongIntoTheApp() {
        storage.moveTo(publicFolder = true)
        capture(PHOTO, byteArrayOf(1))
        File(publicDir, "recipes/$BASE.json").writeText("{ written by a newer version")
        now += 2 * PhotoStorage.ORPHAN_GRACE_MS
        storage = start()

        storage.moveTo(publicFolder = false)
        storage.cleanUpAfterMove()

        assertEquals("the photo still needs its shot", setOf(PHOTO, "$BASE.json", shot(1)), appFiles())
        assertTrue(publicFiles().isEmpty())
    }

    @Test
    fun inTheAppNothingOutlivesTheCollage() {
        storage.delete(capture(COLLAGE, byteArrayOf(1), byteArrayOf(2)))
        assertTrue(appFiles().isEmpty())
    }

    @Test
    fun copiesOfOlderVersionsGoAndTheirOnlyShotsStay() {
        capture(PHOTO, byteArrayOf(1))
        copies.files[PHOTO] = byteArrayOf(9, 9)
        copies.files[OTHER] = byteArrayOf(4) // not in the app any more
        copies.files["${COLLAGE.removeSuffix(".jpg")}_shot1.jpg"] = byteArrayOf(6)

        storage.replaceOldCopies()
        assertEquals("while the photos are in the app the copies are wanted", 3, copies.files.size)
        storage.moveTo(publicFolder = true)
        storage.replaceOldCopies()

        assertEquals("a photo that is nowhere else must stay", setOf(OTHER), copies.files.keys)
        assertArrayEquals(byteArrayOf(6), File(publicDir, "Singles/${shot(6)}").readBytes())
        assertEquals(SHOT_AT, File(publicDir, "Singles/${shot(6)}").lastModified())
    }

    private fun picked(file: File, folder: String = "Optibooth", size: Long = file.length()) =
        PickedFile(file.name, folder, size, SHOT_AT, file, open = { file.inputStream() }, delete = { file.delete() })

    private fun folder(vararg files: Pair<String, ByteArray>): List<File> {
        val dir = File(tmp.root, "Pictures/Optibooth").apply { mkdirs() }
        return files.map { (name, bytes) -> File(dir, name).apply { writeBytes(bytes) } }
    }

    @Test
    fun galleryAppsSeeEveryFileInThePublicFolder() {
        capture(OTHER, byteArrayOf(5))
        assertTrue("files inside the app are nobody else's business", copies.announced.isEmpty())

        storage.moveTo(publicFolder = true)
        assertAllAnnounced("the move")

        val photo = capture(PHOTO, byteArrayOf(1))
        capture(COLLAGE, byteArrayOf(1), byteArrayOf(2))
        assertAllAnnounced("a capture")

        storage.publish(photo, byteArrayOf(7, 7, 7), "image/jpeg", replaces = photo)
        assertAllAnnounced("an edit")

        val clip = File(storage.photosDir, "BOOM_20261224_200000_000.mp4")
        storage.publishFile(storage.newTempFile(clip).apply { writeBytes(byteArrayOf(3)) }, clip, "video/mp4")
        assertAllAnnounced("a clip")

        storage.restore(folder("IMG_20261224_210000_000.jpg" to byteArrayOf(4), "${BASE}_shot1.jpg" to byteArrayOf(8)).map(::picked))
        assertAllAnnounced("a restore")
    }

    @Test
    fun filesLeftHiddenAreAnnouncedAtTheNextStart() {
        storage.moveTo(publicFolder = true)
        capture(PHOTO, byteArrayOf(1))
        copies.announced.clear() // killed before the announcement, or written by a version without it

        storage = start()

        assertAllAnnounced("a restart")
    }

    @Test
    fun photosOfAnEarlierInstallationComeBackWithTheirShots() {
        // Written by the earlier installation, then taken over from another folder with the same layout.
        val earlier = PhotoStorage(tmp.newFolder("old"), copies, File(tmp.root, "backup/Optibooth"), clock = { now })
        earlier.moveTo(publicFolder = true)
        capture(COLLAGE, byteArrayOf(1), byteArrayOf(2), to = earlier)
        storage.moveTo(publicFolder = true)
        val files = File(tmp.root, "backup/Optibooth").walkTopDown().filter { it.isFile }.map { picked(it, it.parentFile!!.name) }.toList()

        assertEquals(RestoreResult(restored = 1, failed = 0), storage.restore(files.reversed()))

        val photo = storage.list().single()
        assertEquals(SHOT_AT, photo.lastModified())
        assertEquals("the collage can be edited again", 2, storage.sources.loadSession(photo)!!.slots.count { it.file != null })
        assertTrue("no second copy may stay behind", files.none { it.path!!.exists() })
        assertEquals(1, storage.savedCount.value)
        assertEquals(RestoreResult(0, 0), storage.restore(publicDir.walkTopDown().filter { it.isFile }.map { picked(it, it.parentFile!!.name) }.toList()))
        assertEquals("picking our own folder again must delete nothing", photo, storage.list().single())
    }

    @Test
    fun aPickedFolderOnlyGivesUpFilesOfTheBooth() {
        val files = folder(PHOTO to byteArrayOf(1), "holiday.jpg" to byteArrayOf(2), "$BASE.json" to byteArrayOf(3), "${BASE}_shot1.jpg" to byteArrayOf(4))

        storage.restore(files.map(::picked))

        assertEquals(listOf("holiday.jpg", "$BASE.json"), files.filter { it.exists() }.map { it.name })
        assertEquals(setOf(PHOTO, shot(4)), appFiles())
    }

    @Test
    fun theOriginalGoesOnlyWhenTheCopyIsComplete() {
        val (cut, taken) = folder(PHOTO to byteArrayOf(1), OTHER to byteArrayOf(2, 2))
        capture(OTHER, byteArrayOf(1)).writeBytes(byteArrayOf(7)) // another photo under this name

        val result = storage.restore(
            listOf(picked(cut, size = 99), picked(taken), PickedFile(COLLAGE, "Optibooth", 1, SHOT_AT, null, open = { throw IOException("unplugged") }, delete = null))
        )

        assertEquals(RestoreResult(restored = 0, failed = 3), result)
        assertTrue(cut.exists() && taken.exists())
        assertArrayEquals(byteArrayOf(7), File(storage.photosDir, OTHER).readBytes())
    }

    @Test
    fun anInterruptedTakeOverIsCompletedAtTheNextStart() {
        val dir = storage.photosDir
        File(dir, ".$PHOTO.restored").writeBytes(byteArrayOf(1)) // the original is gone: this is the only copy
        File(dir, ".$OTHER.restored").writeBytes(byteArrayOf(2))
        File(dir, OTHER).writeBytes(byteArrayOf(2, 2)) // the original is still there: half a copy

        storage = start()

        assertArrayEquals(byteArrayOf(1), File(dir, PHOTO).readBytes())
        assertArrayEquals(byteArrayOf(2, 2), File(dir, OTHER).readBytes())
        assertEquals(setOf(PHOTO, OTHER), dir.list()!!.toSet())
    }

    @Test
    fun aRecipeFromThePublicFolderCannotReachOtherFiles() {
        storage.moveTo(publicFolder = true)
        val photo = capture(PHOTO, byteArrayOf(1))
        val secret = File(filesDir, "settings.json").apply { writeText("{}") }
        val recipe = File(publicDir, "recipes/$BASE.json")
        recipe.writeText(recipe.readText().replace(shot(1), "../../../files/settings.json"))
        storage = start()

        assertNull(storage.sources.loadSession(photo))
        storage.delete(photo)
        assertTrue("another app can write recipes: they must not name files outside the shots", secret.exists())
    }

    private companion object {
        const val SHOT_AT = 1_700_000_000_000
        const val BASE = "IMG_20261224_200000_123"
        const val PHOTO = "$BASE.jpg"
        const val OTHER = "IMG_20261224_210000_123.jpg"
        const val COLLAGE = "GRID_4_GOLD_20261224_220000_123.jpg"
    }
}
