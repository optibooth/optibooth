package de.optibooth.ui

import de.optibooth.camera.CameraController
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.share.LocalPhotoServer
import de.optibooth.share.PhotoServerFactory
import de.optibooth.share.PhotoShareCoordinator
import de.optibooth.storage.PhotoLibrary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryControllerTest {

    private val photo = File("IMG_1.jpg")
    private val original = File("src_1.jpg")
    private val state = SubState.detached(GalleryUiState())
    private var sharing = true
    private val photos = mutableListOf(photo)
    private val undeletable = mutableSetOf<File>()
    private val banners = mutableListOf<Boolean>()

    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

    /** The share server is never started: like a booth without a network, there are no links. */
    private fun TestScope.controller(): GalleryController {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        val share = PhotoShareCoordinator(
            photoServerFactory = PhotoServerFactory { onFramesUpdated, getActiveFrameId ->
                LocalPhotoServer({ File("unused") }, fake<FrameOverlayStore> { null }, onFramesUpdated, getActiveFrameId, port = 8080)
            },
            onFramesUpdated = {},
            getActiveFrameId = { "none" },
            dispatchers = dispatchers
        )
        val library = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PhotoLibrary::class.java)) { _, method, args ->
            when (method.name) {
                "listPhotos" -> photos.toList()
                "listOriginals" -> listOf(original)
                "shotsLeftBy" -> 3
                "deletePhotos" -> (args[0] as List<*>).count { it in undeletable || !photos.remove(it) }
                else -> null
            }
        } as PhotoLibrary
        return GalleryController(library, fake<CameraController> { null }, share, backgroundScope, dispatchers, state, { sharing }, { _, isError -> banners += isError })
    }

    @Test
    fun aMissingNetworkIsSaidInsteadOfHidingTheQrCode() = runTest {
        val controller = controller()
        controller.openWith(photo)
        runCurrent()
        assertTrue(state.value.isOffline)

        sharing = false
        controller.select(photo)
        runCurrent()
        assertFalse("sharing is off on purpose: nothing to explain", state.value.isOffline)
    }

    @Test
    fun originalsAreShownOnDemandAndAFinishedPhotoLeadsBack() = runTest {
        val controller = controller()
        controller.open()
        controller.showOriginals(true) // while the photos are still being listed
        runCurrent()
        assertEquals(listOf(original), state.value.files)

        controller.openWith(photo)
        runCurrent()
        assertEquals("the swipe must stay among the finished photos", listOf(photo), state.value.files)
        assertEquals(photo, state.value.selectedFile)

        controller.showOriginals(true)
        controller.open()
        runCurrent()
        assertFalse("the gallery starts with the finished photos", state.value.showsOriginals)
    }

    @Test
    fun markedPhotosAreDeletedTogether() = runTest {
        val (a, b, c) = listOf("IMG_2.jpg", "IMG_3.jpg", "IMG_4.jpg").map(::File)
        photos += listOf(a, b, c)
        val controller = controller()
        controller.open()
        runCurrent()

        controller.toggleMarked(listOf(c))
        controller.toggleMarked(listOf(photo, a)) // e.g. a whole day
        assertEquals("a collage takes them in this order", listOf(c, photo, a), state.value.marked!!.toList())
        controller.toggleMarked(listOf(a))
        controller.toggleMarked(listOf(b, c)) // partly marked: all of them
        assertEquals(listOf(c, photo, b), state.value.marked!!.toList())
        controller.toggleMarked(listOf(b))

        controller.askToDelete(state.value.marked!!.toList())
        runCurrent()
        assertEquals("the question says what stays behind", 3, state.value.deleteRequest!!.shotsLeft)
        assertEquals("nothing goes before the answer", 4, photos.size)
        controller.cancelDelete()

        undeletable += c
        controller.delete(listOf(c, photo))
        runCurrent()
        assertEquals(listOf(a, b, c), state.value.files)
        assertEquals("a photo that stays must be reported", listOf(true), banners)
        assertNull(state.value.marked)
        assertNull("the grid stays open", state.value.selectedFile)
    }

    @Test
    fun marksNeverPointToPhotosThatAreNotOnShow() = runTest {
        val gone = File("IMG_2.jpg").also { photos += it }
        val controller = controller()
        controller.open()
        runCurrent()
        controller.toggleMarked(listOf(photo, gone))
        photos -= gone // deleted elsewhere
        controller.refreshFiles()
        runCurrent()
        assertEquals(listOf(photo), state.value.marked!!.toList())

        controller.showOriginals(true)
        assertNull("the marks belong to the other list", state.value.marked)
        controller.mark(true)
        controller.close()
        assertNull(state.value.marked)
    }

    @Test
    fun onlyAPhotoJustTakenLeadsStraightBackToTheCamera() = runTest {
        val controller = controller()
        controller.openWith(photo, fromReview = true)
        runCurrent()
        assertEquals(photo, state.value.selectedFile)
        assertTrue(state.value.fromReview)

        controller.select(null)
        assertFalse("the grid is open now", state.value.fromReview)

        controller.openWith(photo, fromReview = true)
        controller.close()
        controller.open()
        assertFalse(state.value.fromReview)
    }
}
