package de.optibooth.camera.driver.sony

import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SonyHealthTest {
    private fun prop(code: Int, value: Long, isEnabled: Int = 2) =
        code to SonyDeviceProp(code, SonyDeviceProps.TYPE_UINT8, 0, isEnabled, value, emptyList())

    /** What our ILCE-7M4 (firmware 6.01) sent with a card in slot 1. */
    private val body = mapOf(
        prop(SonyHealth.PROP_BATTERY_PERCENT, 99, isEnabled = 1), prop(SonyHealth.PROP_OVERHEATING, 0), prop(SonyHealth.PROP_SAVE_DESTINATION, 17),
        prop(SonyHealth.PROP_SLOT1_STATUS, 1), prop(SonyHealth.PROP_SLOT1_PHOTOS_LEFT, 1561),
        prop(SonyHealth.PROP_SLOT2_STATUS, 1, isEnabled = 0), prop(SonyHealth.PROP_SLOT2_PHOTOS_LEFT, 0, isEnabled = 0)
    )

    private fun warnings(vararg changed: Pair<Int, SonyDeviceProp>) = SonyHealth.toHealth(body + changed).warnings

    @Test
    fun readsTheIlce7m4() {
        assertEquals(CameraHealth(99, false, savesToCard = true, sendsPhotos = true, card = CameraHealth.Card.READY, photosLeftOnCard = 1561), SonyHealth.toHealth(body))
        assertEquals(emptyList<CameraWarning>(), warnings())
    }

    @Test
    fun warnsBeforePhotosAreLost() {
        assertEquals(listOf(CameraWarning.OVERHEATING), warnings(prop(SonyHealth.PROP_OVERHEATING, 1)))
        assertEquals(listOf(CameraWarning.NOT_SENT), warnings(prop(SonyHealth.PROP_SAVE_DESTINATION, 16)))
        assertEquals(listOf(CameraWarning.NO_CARD), warnings(prop(SonyHealth.PROP_SLOT1_STATUS, 2)))
        assertEquals(listOf(CameraWarning.CARD_ERROR), warnings(prop(SonyHealth.PROP_SLOT1_STATUS, 3)))
        assertEquals(listOf(CameraWarning.CARD_FULL), warnings(prop(SonyHealth.PROP_SLOT1_PHOTOS_LEFT, 0)))
        assertEquals("the second card takes over", emptyList<CameraWarning>(), warnings(prop(SonyHealth.PROP_SLOT1_PHOTOS_LEFT, 0), prop(SonyHealth.PROP_SLOT2_STATUS, 1), prop(SonyHealth.PROP_SLOT2_PHOTOS_LEFT, 50)))
        assertEquals("a card being read is no error", emptyList<CameraWarning>(), warnings(prop(SonyHealth.PROP_SLOT1_STATUS, 6)))
    }

    @Test
    fun whatTheBodyDoesNotTellIsUnknown() {
        assertEquals(CameraHealth.UNKNOWN, SonyHealth.toHealth(emptyMap()))
        assertNull(SonyHealth.toHealth(mapOf(prop(SonyHealth.PROP_BATTERY_PERCENT, -1))).batteryPercent)
    }
}
