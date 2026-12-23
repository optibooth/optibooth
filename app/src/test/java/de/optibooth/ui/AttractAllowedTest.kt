package de.optibooth.ui

import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.camera.CameraTraits
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The attract slideshow belongs to the running viewfinder only. */
class AttractAllowedTest {

    private val viewfinder = OptiboothUiState(cameraState = CameraState.Ready("TestCam"))

    @Test
    fun runsOverTheViewfinder() {
        assertTrue(viewfinder.isAttractAllowed)
    }

    @Test
    fun runsForACameraWithoutLiveView() {
        val placeholder = OptiboothUiState().withCamera(CameraState.Ready("Generic", CameraTraits(hasLiveView = false)))
        assertTrue("attract mode must not depend on live frames: the camera is ready to shoot", placeholder.isAttractAllowed)
    }

    @Test
    fun neverCoversTheCameraConnectionDialog() {
        listOf(
            CameraState.Disconnected,
            CameraState.Connecting,
            CameraState.Error("denied", CameraErrorReason.USB_PERMISSION_DENIED)
        ).forEach {
            assertFalse("attract mode must stay off while the connection dialog shows ($it)", viewfinder.copy(cameraState = it).isAttractAllowed)
        }
    }

    @Test
    fun neverCoversSettingsDialogsOrTheGallery() {
        mapOf(
            "settings" to viewfinder.copy(showSettings = true),
            "PIN prompt" to viewfinder.copy(pinPrompt = PinPromptState()),
            "supported devices" to viewfinder.copy(showSupportedDevices = true),
            "licenses" to viewfinder.copy(showLicenses = true),
            "gallery" to viewfinder.copy(gallery = GalleryUiState(isOpen = true))
        ).forEach { (screen, state) ->
            assertFalse("attract mode must stay off over: $screen", state.isAttractAllowed)
        }
    }
}
