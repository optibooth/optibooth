package de.optibooth.settings

import java.util.Locale
import de.optibooth.settings.isSingleFrame
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OptiboothSettingsTest {

    @Test
    fun defaultSettingsHaveSensibleValues() {
        val s = OptiboothSettings()
        assertEquals(3, s.countdownSec)
        assertEquals(5, s.reviewSec)
        assertEquals("none", s.selectedFrameId)
        assertEquals(defaultFrameText(), s.frameText)
        assertEquals("Our party 2027", defaultFrameText(2027, Locale.US))
        assertEquals("Unsere Feier 2027", defaultFrameText(2027, Locale.GERMANY))
        assertEquals("other languages fall back to English", "Our party 2027", defaultFrameText(2027, Locale.FRANCE))
        assertTrue(s.httpShareEnabled)
        assertTrue(s.soundEnabled)
        assertEquals(CaptureMode.SINGLE, s.captureMode)
    }

    @Test
    fun captureModesHavePositivePhotoCounts() {
        CaptureMode.entries.forEach { mode ->
            for (grid in MOSAIC_GRID_MIN..MOSAIC_GRID_MAX) {
                assertTrue("${mode.name} photoCount($grid) > 0", mode.photoCount(grid) > 0)
            }
        }
        assertEquals(1, CaptureMode.SINGLE.photoCount(MOSAIC_GRID_DEFAULT))
        assertEquals(3, CaptureMode.STRIP_3.photoCount(MOSAIC_GRID_DEFAULT))
        assertEquals(5, CaptureMode.COLLAGE_5.photoCount(MOSAIC_GRID_DEFAULT))
        assertEquals(1, CaptureMode.SHAPE_HEART.photoCount(1))
        assertEquals(MOSAIC_PHOTOS, CaptureMode.SHAPE_HEART.photoCount(3))
    }

    @Test
    fun settingsJsonRoundtripPreservesAllFields() {
        val original = OptiboothSettings(
            countdownSec = 5,
            captureMode = CaptureMode.FILMSTRIP_3,
            framesOnCollages = false,
            collageFramePool = setOf("a", "b"),
            powerSavingEnabled = true,
            powerSavingIdleSec = 45,
            powerSavingMinBrightnessPercent = 5,
            powerSavingDimBrightnessEnabled = true
        )
        val encoded = SettingsStore.json.encodeToString(original)
        val decoded = SettingsStore.json.decodeFromString<OptiboothSettings>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun powerSavingDefaultsAreOffAndTwoMinutes() {
        val s = OptiboothSettings()
        assertFalse(s.powerSavingEnabled)
        assertEquals(120, s.powerSavingIdleSec)
        assertEquals(0, s.powerSavingMinBrightnessPercent)
        assertEquals(0f, s.powerSavingMinBrightness, 0.0001f)
        assertFalse(s.powerSavingDimBrightnessEnabled)
    }

    @Test
    fun powerSavingBrightnessPercentClampsToValidFloat() {
        val low = OptiboothSettings(powerSavingMinBrightnessPercent = -10).powerSavingMinBrightness
        val high = OptiboothSettings(powerSavingMinBrightnessPercent = 500).powerSavingMinBrightness
        val mid = OptiboothSettings(powerSavingMinBrightnessPercent = 20).powerSavingMinBrightness
        assertEquals(0f, low, 0.0001f)
        assertEquals(1f, high, 0.0001f)
        assertEquals(0.2f, mid, 0.0001f)
    }

    @Test
    fun legacySettingsJsonWithoutPowerSavingDecodesToDefaults() {
        val legacyJson = """{"countdownSec":4}"""
        val decoded = SettingsStore.json.decodeFromString<OptiboothSettings>(legacyJson)
        assertEquals(4, decoded.countdownSec)
        assertFalse(decoded.powerSavingEnabled)
        assertEquals(120, decoded.powerSavingIdleSec)
        assertFalse(decoded.powerSavingDimBrightnessEnabled)
    }

    @Test
    fun framesOnCollagesDefaultsToTrueForOldSettingsJson() {
        val legacy = """{"countdownSec":3,"captureMode":"COLLAGE_4","collageTheme":"XMAS_PINE"}"""
        val decoded = SettingsStore.json.decodeFromString<OptiboothSettings>(legacy)
        assertTrue(decoded.framesOnCollages)
        assertEquals(CaptureMode.COLLAGE_4, decoded.captureMode)
    }

    @Test
    fun faceCroppingIsOffByDefaultButStaysAsItWasSet() {
        assertFalse("crops that jump to faces confuse guests: only on request", OptiboothSettings().smartCropEnabled)
        assertFalse("applying a built-in profile must not switch it on", BuiltInProfiles.all().any { it.settings.smartCropEnabled })
        val chosen = OptiboothSettings(smartCropEnabled = true)
        assertTrue("a booth that uses it keeps it", SettingsStore.json.decodeFromString<OptiboothSettings>(SettingsStore.json.encodeToString(chosen)).smartCropEnabled)
    }

    @Test
    fun unknownTemplateNameFallsBackInsteadOfResettingEverything() {
        val json = """{"countdownSec":7,"captureMode":"NOT_A_TEMPLATE"}"""
        val decoded = SettingsStore.json.decodeFromString<OptiboothSettings>(json)
        assertEquals(7, decoded.countdownSec)
        assertEquals(CaptureMode.SINGLE, decoded.captureMode)
    }

    @Test
    fun mosaicGridPersistsAndDefaultsToThree() {
        val original = OptiboothSettings(captureMode = CaptureMode.SHAPE_STAR, mosaicGrid = 1)
        val decoded = SettingsStore.json.decodeFromString<OptiboothSettings>(SettingsStore.json.encodeToString(original))
        assertEquals(1, decoded.mosaicGrid)
        assertEquals(1, decoded.photoCount())
        // settings saved by the previous build (photo-count field) fall back to the default grid
        val legacy = SettingsStore.json.decodeFromString<OptiboothSettings>("""{"captureMode":"SHAPE_STAR","mosaicPhotoCount":2}""")
        assertEquals(3, legacy.mosaicGrid)
        assertEquals(4, legacy.photoCount())
    }

    @Test
    fun everyTemplateExceptSingleIsCompositeEvenWithOnePhoto() {
        assertFalse(CaptureMode.SINGLE.isComposite)
        for (mode in CaptureMode.entries.filter { it.isMosaic }) {
            assertEquals(1, mode.photoCount(1))
            assertTrue("$mode grid 1 must still render the mosaic", mode.isComposite)
        }
        assertFalse("a boomerang is one clip, not a collage", CaptureMode.BOOMERANG.isComposite)
        assertTrue(CaptureMode.entries.filter { !it.isSingleFrame }.all { it.isComposite })
    }
}
