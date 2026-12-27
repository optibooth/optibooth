package de.optibooth.settings

import de.optibooth.kiosk.AdminPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {

    @Test
    fun cleanJsonDecodesWithoutBackup() {
        val original = OptiboothSettings(countdownSec = 7, adminPinHash = "abc", kioskModeEnabled = true)
        val decoded = SettingsCodec.decode(SettingsCodec.encode(original))
        assertFalse(decoded.corrupt)
        assertTrue(decoded.droppedFields.isEmpty())
        assertEquals(original, decoded.settings)
    }

    @Test
    fun settingsOfOlderVersionsAreRecognizedOnce() {
        assertTrue(SettingsCodec.predatesFrameMix("""{"selectedFrameId":"random","collageFramePool":[]}"""))
        assertFalse("written by this version", SettingsCodec.predatesFrameMix(SettingsCodec.encode(OptiboothSettings())))
    }

    @Test
    fun oneBadFieldKeepsEveryOtherField() {
        val raw = """{"countdownSec":"seven","reviewSec":9,"frameText":"Wedding","captureMode":"STRIP_3","adminPinHash":"h1","kioskModeEnabled":true}"""
        val decoded = SettingsCodec.decode(raw)
        assertTrue(decoded.corrupt)
        assertEquals(setOf("countdownSec"), decoded.droppedFields)
        assertEquals(OptiboothSettings().countdownSec, decoded.settings.countdownSec)
        assertEquals(9, decoded.settings.reviewSec)
        assertEquals("Wedding", decoded.settings.frameText)
        assertEquals(CaptureMode.STRIP_3, decoded.settings.captureMode)
        assertEquals("h1", decoded.settings.adminPinHash)
        assertTrue(decoded.settings.kioskModeEnabled)
    }

    @Test
    fun unreadablePinStaysLocked() {
        val decoded = SettingsCodec.decode("""{"countdownSec":4,"adminPinHash":{"oops":1}}""")
        assertEquals(4, decoded.settings.countdownSec)
        assertEquals(AdminPin.UNREADABLE, decoded.settings.adminPinHash)
        assertFalse("no input may open a booth whose PIN is unreadable", AdminPin.matches("1234", decoded.settings.adminPinHash))
        assertFalse(AdminPin.matches("", decoded.settings.adminPinHash))
    }

    @Test
    fun unreadableKioskFlagStaysOn() {
        val decoded = SettingsCodec.decode("""{"kioskModeEnabled":"maybe","reviewSec":6}""")
        assertTrue(decoded.settings.kioskModeEnabled)
        assertEquals(6, decoded.settings.reviewSec)
    }

    @Test
    fun truncatedJsonRecoversSecurityStateFromTheRawText() {
        val raw = """{"countdownSec":4,"adminPinHash":"deadbeef","kioskModeEnabled":true,"frameText":"Fro"""
        val decoded = SettingsCodec.decode(raw)
        assertTrue(decoded.corrupt)
        assertEquals("deadbeef", decoded.settings.adminPinHash)
        assertTrue(decoded.settings.kioskModeEnabled)
    }

    @Test
    fun truncatedJsonWithoutPinStaysOpen() {
        val decoded = SettingsCodec.decode("""{"countdownSec":4,"adminPinHash":null,"kioskModeEnabled":false,"frame""")
        assertNull(decoded.settings.adminPinHash)
        assertFalse(decoded.settings.kioskModeEnabled)
    }

    @Test
    fun truncatedPinValueFailsClosed() {
        val decoded = SettingsCodec.decode("""{"countdownSec":4,"adminPinHash":"dead""")
        assertEquals(AdminPin.UNREADABLE, decoded.settings.adminPinHash)
    }
}
