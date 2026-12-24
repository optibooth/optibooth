package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraHealthTest {
    private val fine = CameraHealth(batteryPercent = 80, savesToCard = true, card = CameraHealth.Card.READY, photosLeftOnCard = 900)

    @Test
    fun warnsOnlyAboutWhatTheOperatorHasToActOn() {
        assertEquals(emptyList<CameraWarning>(), fine.warnings)
        assertEquals("a camera that tells nothing is no reason to worry", emptyList<CameraWarning>(), CameraHealth.UNKNOWN.warnings)
        assertEquals(listOf(CameraWarning.BATTERY_LOW), fine.copy(batteryPercent = 20).warnings)
        assertEquals(emptyList<CameraWarning>(), fine.copy(batteryPercent = 21).warnings)
        assertEquals(listOf(CameraWarning.CARD_FULL), fine.copy(photosLeftOnCard = 0).warnings)
        assertEquals(listOf(CameraWarning.NO_CARD), fine.copy(card = CameraHealth.Card.MISSING, photosLeftOnCard = 0).warnings)
        assertEquals(
            "most urgent first",
            listOf(CameraWarning.NOT_SENT, CameraWarning.OVERHEATING, CameraWarning.BATTERY_LOW),
            fine.copy(sendsPhotos = false, overheating = true, batteryPercent = 3).warnings
        )
    }

    @Test
    fun theCardIsIrrelevantIfNothingIsSavedOnIt() {
        assertEquals(emptyList<CameraWarning>(), fine.copy(savesToCard = false, card = CameraHealth.Card.MISSING, photosLeftOnCard = 0).warnings)
    }
}
