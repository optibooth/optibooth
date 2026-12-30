package de.optibooth.ui

import de.optibooth.camera.CameraKind
import de.optibooth.camera.CameraProviderInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPickerTest {

    private val sony = CameraProviderInfo("sony_ptp", "Sony", true, false, CameraKind.USB_PTP, priority = 0)
    private val front = CameraProviderInfo("onboard_front", "Front", false, true, CameraKind.FRONT, priority = 10)
    private val back = CameraProviderInfo("onboard_back", "Back", false, true, CameraKind.BACK, priority = 20)
    // DI set order is arbitrary: the picker must not depend on it.
    private val all = listOf(back, sony, front)

    private fun start(explicit: String = "", last: String? = null, connected: Set<String>) =
        startupCamera(explicit, last, all, connected)

    @Test
    fun startupPrefersExplicitThenLastConnectedThenPriority() {
        val everything = setOf("sony_ptp", "onboard_front", "onboard_back")
        // Fresh install: first plugged-in camera by priority.
        assertEquals("sony_ptp", start(connected = everything))
        assertEquals("onboard_front", start(connected = setOf("onboard_front", "onboard_back")))
        // A camera on the cable wins over the last one used: nobody plugs one in to use the tablet's own ...
        assertEquals("sony_ptp", start(last = "onboard_back", connected = everything))
        // ... without one the last connected wins over priority ...
        assertEquals("onboard_back", start(last = "onboard_back", connected = setOf("onboard_front", "onboard_back")))
        // ... the explicit choice wins over all.
        assertEquals("onboard_front", start(explicit = "onboard_front", last = "onboard_back", connected = everything))
        // Explicit camera unplugged: fall back to a plugged-in one, do not wait for it.
        assertEquals("onboard_back", start(explicit = "sony_ptp", last = "onboard_back", connected = setOf("onboard_front", "onboard_back")))
        assertEquals("onboard_front", start(explicit = "sony_ptp", connected = setOf("onboard_front", "onboard_back")))
    }

    @Test
    fun aCameraPluggedInLaterIsPickedUpUnlessAnotherWasChosen() {
        val added = setOf("sony_ptp")
        assertEquals("sony_ptp", cameraToPickUp("", "onboard_front", all, added))
        assertEquals("sony_ptp", cameraToPickUp("sony_ptp", "onboard_front", all, added))
        assertNull("the operator chose the front camera", cameraToPickUp("onboard_front", "onboard_front", all, added))
        assertNull("already in use", cameraToPickUp("", "sony_ptp", all, added))
        assertNull(cameraToPickUp("", "onboard_front", all, setOf("onboard_back")))
    }

    @Test
    fun nothingPluggedInWaitsForTheIntendedCamera() {
        assertEquals("onboard_back", start(explicit = "onboard_back", last = "onboard_front", connected = emptySet()))
        assertEquals("onboard_front", start(last = "onboard_front", connected = emptySet()))
        assertEquals("sony_ptp", start(connected = emptySet()))
        assertNull(startupCamera("", null, emptyList(), emptySet()))
    }

    @Test
    fun unknownIdsFromOlderBuildsAreIgnored() {
        assertEquals("onboard_front", start(explicit = "uvc_legacy", last = "uvc_legacy", connected = setOf("onboard_front")))
    }

    @Test
    fun pickerListsConnectedAndActiveCamerasByPriority() {
        val picker = cameraPicker(all, connectedIds = setOf("onboard_back", "onboard_front"), activeId = "sony_ptp")
        assertEquals(sony, picker.active)
        assertEquals(listOf("sony_ptp", "onboard_front", "onboard_back"), picker.selectable.map { it.info.id })
        assertFalse("the unplugged active camera is listed but not connected", picker.selectable.first().connected)
        assertEquals(listOf("onboard_front", "onboard_back"), picker.alternatives.map { it.info.id })
        assertTrue(picker.hasChoice)
    }

    @Test
    fun singleCameraOffersNoChoice() {
        val picker = cameraPicker(all, connectedIds = setOf("onboard_front"), activeId = "onboard_front")
        assertFalse(picker.hasChoice)
        assertTrue(picker.alternatives.isEmpty())
        assertTrue(picker.selectable.single().active)
    }
}
