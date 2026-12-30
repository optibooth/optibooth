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
    fun templatesOfOlderVersionsAreReplacedOnLoad() {
        val raw = """{"captureMode":"RECAP_GRID_9","framesOnCollages":true,"operatorStyle":{"captureMode":"FILMSTRIP_3"}}"""
        val loaded = SettingsCodec.decode(raw)
        assertFalse("nothing was lost", loaded.corrupt)
        assertEquals(CaptureMode.POLAROID_4, loaded.settings.captureMode)
        assertEquals(CaptureMode.STRIP_3, loaded.settings.operatorStyle?.captureMode)
        assertTrue("a booth that frames its collages keeps doing so", loaded.settings.framesOnCollages)
        assertTrue("the style comes from the active event", SettingsCodec.predatesStyles(raw))
        assertFalse(SettingsCodec.predatesStyles(SettingsCodec.encode(OptiboothSettings())))
    }

    @Test
    fun onlyWholePicturesAreNoCollages() {
        assertEquals(setOf(CaptureMode.SINGLE, CaptureMode.BOOMERANG), CaptureMode.entries.filterNot { it.isComposite }.toSet())
        assertTrue(CaptureMode.entries.all { it.photoCount > 0 && it.isSingleFrame != it.isComposite })
    }

    @Test
    fun everyEventBringsItsStyle() {
        val styles = BuiltInProfiles.all().associate { it.id to it.settings.collageLookOfEvent() }
        assertEquals(CollageStyle.MAGAZINE to Occasion.PARTY, styles[BuiltInProfiles.PARTY_ID])
        assertEquals(CollageStyle.FOREST to Occasion.CHRISTMAS, styles[BuiltInProfiles.CHRISTMAS_ID])
        assertEquals(CollageStyle.MAGAZINE to Occasion.WEDDING, styles[BuiltInProfiles.WEDDING_ID])
        assertEquals("every occasion has its event", Occasion.entries.toSet(), styles.values.map { it.second }.toSet())
    }

    private fun EventSettings.collageLookOfEvent() = collageStyle to occasion

    @Test
    fun theNumberOfTilesBelongsToTheLookOfAMosaic() {
        val fine = OptiboothSettings(captureMode = CaptureMode.MOSAIC_HEART, mosaicGrid = 5)
        assertEquals(5, fine.collageLook.mosaicColumns)
        assertEquals("stored by an old version, no longer on offer", 3, OptiboothSettings(mosaicGrid = 1).collageLook.mosaicColumns)
        assertEquals("other templates are not drawn again", CollageLook(), CollageLook(mosaicColumns = 5).on(CaptureMode.STRIP_3))
        assertEquals("the start of the operator comes back", 3, BoothStyle.of(OptiboothSettings()).applyTo(fine).mosaicGrid)
    }
}
