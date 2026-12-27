package de.optibooth.ui

import de.optibooth.settings.PhotoQuality
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.camera.CameraSupport
import de.optibooth.camera.CameraTraits
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OptiboothSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the booth offers depending on the connected body. */
class CameraCapabilitiesTest {

    private val noLiveView = CameraTraits(hasLiveView = false, support = CameraSupport.GENERIC)

    @Test
    fun traitsSurviveTheShotAndEndWithTheConnection() {
        val ready = OptiboothUiState().withCamera(CameraState.Ready("Generic", noLiveView))
        assertEquals(
            "CameraState.Capturing has no traits: keep the last known ones, else the placeholder flips to a black live view during every shot",
            noLiveView,
            ready.withCamera(CameraState.Capturing).cameraTraits
        )
        listOf(CameraState.Disconnected, CameraState.Connecting, CameraState.Error("gone")).forEach {
            assertEquals("the traits belong to the connected body and must not outlive it ($it)", CameraTraits(), ready.withCamera(it).cameraTraits)
        }
    }

    @Test
    fun onlyTheBoomerangNeedsALiveView() {
        assertEquals(
            "templates disabled without a live view; a new mode recorded from the stream belongs into CaptureMode.needsLiveView",
            listOf(CaptureMode.BOOMERANG),
            CaptureMode.entries.filterNot { it.isAvailable(hasLiveView = false) }
        )
        assertTrue("every template must be offered with a live view", CaptureMode.entries.all { it.isAvailable(hasLiveView = true) })
    }

    @Test
    fun aSelectedBoomerangBecomesASinglePhotoWithoutTouchingTheStoredChoice() {
        val state = OptiboothUiState(settings = OptiboothSettings(captureMode = CaptureMode.BOOMERANG))
            .withCamera(CameraState.Ready("Generic", noLiveView))
        assertEquals("the shutter must take a photo instead of failing on missing live frames", CaptureMode.SINGLE, state.boothSettings.captureMode)
        assertEquals("the stored template must stay for the next camera with a live view", CaptureMode.BOOMERANG, state.settings.captureMode)
        assertEquals(
            "with a live view the boomerang must be back",
            CaptureMode.BOOMERANG,
            state.withCamera(CameraState.Ready("ILCE-7M4")).boothSettings.captureMode
        )
    }

    @Test
    fun builtInCamerasNeverTakeLowQualityPhotos() {
        val low = OptiboothUiState(settings = OptiboothSettings(photoQuality = PhotoQuality.LOW))
        val builtIn = low.withCamera(CameraState.Ready("Front", CameraTraits(isBuiltIn = true)))
        assertEquals("low quality only saves transfer time over USB", PhotoQuality.MEDIUM, builtIn.boothSettings.photoQuality)
        assertFalse("and is not offered", PhotoQuality.LOW in builtIn.cameraTraits.photoQualities)
        assertEquals("the stored choice is back with a USB camera", PhotoQuality.LOW, builtIn.withCamera(CameraState.Ready("ILCE-7M4")).boothSettings.photoQuality)
        val full = low.copy(settings = OptiboothSettings(photoQuality = PhotoQuality.FULL)).withCamera(CameraState.Ready("Front", CameraTraits(isBuiltIn = true)))
        assertEquals(PhotoQuality.FULL, full.boothSettings.photoQuality)
    }

    @Test
    fun onlyUncheckedModelsAreMarked() {
        assertFalse("a tested body must not carry the untested mark", CameraTraits(support = CameraSupport.TESTED).isUntested)
        listOf(CameraSupport.VENDOR, CameraSupport.GENERIC).forEach {
            assertTrue("$it bodies were never checked on hardware and must be marked as untested", CameraTraits(support = it).isUntested)
        }
    }

    @Test
    fun wrongUsbModeShowsTheVendorHintOrANeutralOne() {
        val wrongMode = CameraState.Error("wrong mode", CameraErrorReason.USB_WRONG_MODE)
        assertEquals(
            "a hint passed by the driver wins",
            R.string.booth_usb_wrong_mode_hint,
            wrongMode.copy(hintRes = R.string.booth_usb_wrong_mode_hint).operatorHint()
        )
        assertEquals(
            "without a driver hint the text must stay vendor-neutral (no Sony menu path)",
            R.string.booth_usb_mode_hint,
            wrongMode.operatorHint()
        )
        CameraErrorReason.entries.filter { it != CameraErrorReason.USB_WRONG_MODE }.forEach {
            assertNull("the USB mode hint is misleading for $it", CameraState.Error("x", it).operatorHint())
        }
    }
}
