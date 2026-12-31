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
        val library = fake<PhotoLibrary> { if (it == "listPhotos") listOf(photo) else if (it == "listOriginals") listOf(original) else null }
        return GalleryController(library, fake<CameraController> { null }, share, backgroundScope, dispatchers, state, { sharing }, { _, _ -> })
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
