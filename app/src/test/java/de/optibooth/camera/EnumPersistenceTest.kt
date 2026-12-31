package de.optibooth.camera

import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.MaxFileSizePreset
import de.optibooth.settings.WifiSecurity
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.CameraLook
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.SkinSmoothing
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.RemoteTriggerAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameAnchor
import de.optibooth.render.frame.FrameCorrectionsFile
import de.optibooth.render.frame.FrameDecomposer
import de.optibooth.render.frame.FrameFit

/**
 * Enum names are persisted (settings, recipes, frame manifests). Renaming or removing an entry
 * silently resets user data, so the names are pinned here. Adding entries is fine: extend the
 * expected lists (append; for [FrameAnchor] the order is pinned too).
 */
class EnumPersistenceTest {

    private fun names(e: Array<out Enum<*>>) = e.map { it.name }

    @Test
    fun captureModeNamesArePinned() {
        val pinned = listOf(
            "SINGLE", "HERO_POLAROIDS_4", "POLAROID_FAN_3", "SHAPE_HEART", "SHAPE_TREE", "SHAPE_BAUBLE", "SHAPE_STAR",
            "POLAROID_4", "STRIP_3", "STORY_3", "BOOMERANG",
            "SHAPE_RINGS", "SHAPE_BALLOONS", "COUNTDOWN_3", "MOSAIC_HEART", "MOSAIC_TREE", "MOSAIC_BAUBLE"
        )
        assertTrue("CaptureMode entries renamed/removed", names(CaptureMode.values()).containsAll(pinned))
    }

    @Test
    fun collageStyleAndOccasionNamesArePinned() {
        assertTrue("CollageStyle entries renamed/removed", names(CollageStyle.values()).containsAll(listOf("MAGAZINE", "ANALOG", "FESTIVE", "FOREST")))
        assertTrue(
            "CollageColor entries renamed/removed",
            names(CollageColor.values()).containsAll(listOf("CREAM", "SAND", "BLUSH", "RED", "PLUM", "NIGHT", "PETROL", "GREEN", "BLACK"))
        )
        assertTrue("Occasion entries renamed/removed", names(Occasion.values()).containsAll(listOf("PARTY", "CHRISTMAS", "NEW_YEAR", "WEDDING", "BIRTHDAY")))
    }

    @Test
    fun frameAnchorNamesAndOrderArePinned() {
        // FrameDecomposer.anchorFor and the adjust UI index entries[row * 3 + col]
        assertEquals(
            listOf("TOP_LEFT", "TOP", "TOP_RIGHT", "LEFT", "CENTER", "RIGHT", "BOTTOM_LEFT", "BOTTOM", "BOTTOM_RIGHT"),
            names(FrameAnchor.values())
        )
        assertEquals(FrameAnchor.TOP_LEFT, FrameDecomposer.anchorFor(0.1f, 0.1f))
        assertEquals(FrameAnchor.CENTER, FrameDecomposer.anchorFor(0.5f, 0.5f))
        assertEquals(FrameAnchor.BOTTOM_RIGHT, FrameDecomposer.anchorFor(0.9f, 0.9f))
    }

    @Test
    fun frameFitNamesArePinned() {
        assertTrue(names(FrameFit.values()).containsAll(listOf("FIXED", "STRETCH", "REPEAT", "DISTRIBUTE", "ENDS_TILE")))
    }

    @Test
    fun photoLookQualityAndFormatNamesArePinned() {
        assertTrue(names(PhotoLook.values()).containsAll(listOf("NONE", "WARM_GOLD", "VINTAGE_FILM", "BW_HIGH_CONTRAST", "SOFT_GLOW")))
        assertTrue(names(PhotoQuality.values()).containsAll(listOf("LOW", "MEDIUM", "FULL")))
        assertTrue(names(OutputFormat.values()).containsAll(listOf("JPEG", "WEBP")))
        assertTrue(names(RemoteTriggerAccess.values()).containsAll(listOf("OFF", "QR_ONLY", "EVERYONE")))
    }

    @Test
    fun everyPersistedSettingsEnumIsPinned() {
        val pinned: Map<String, Pair<Array<out Enum<*>>, List<String>>> = mapOf(
            "LiveViewQuality" to (LiveViewQuality.values() to listOf("LOW", "MEDIUM", "FULL")),
            "MaxFileSizePreset" to (MaxFileSizePreset.values() to listOf("UNLIMITED", "MB_4", "MB_2", "MB_1", "KB_500")),
            "GuestWifiMode" to (GuestWifiMode.values() to listOf("OFF", "MANUAL", "APP_HOTSPOT")),
            "WifiSecurity" to (WifiSecurity.values() to listOf("WPA", "WPA3", "OPEN")),
            "PhotoQuality" to (PhotoQuality.values() to listOf("LOW", "MEDIUM", "FULL")),
            "OutputFormat" to (OutputFormat.values() to listOf("JPEG", "WEBP")),
            "PhotoLook" to (PhotoLook.values() to listOf("NONE", "WARM_GOLD", "VINTAGE_FILM", "BW_HIGH_CONTRAST", "SOFT_GLOW")),
            "CameraLook" to (CameraLook.values() to listOf("STANDARD", "PORTRAIT", "NEUTRAL", "VIVID", "VIVID_BRIGHT", "FILM", "INSTANT", "SOFT_BRIGHT", "BLACK_WHITE", "SEPIA")),
            "SkinSmoothing" to (SkinSmoothing.values() to listOf("OFF", "LOW", "MEDIUM", "HIGH")),
            "RemoteTriggerAccess" to (RemoteTriggerAccess.values() to listOf("OFF", "QR_ONLY", "EVERYONE")),
            "AttractScene" to (AttractScene.values() to listOf("FLOATING_PRINTS", "MIRROR", "PRINT_RAIN")),
            "AttractMood" to (AttractMood.values() to listOf("CALM", "PARTY"))
        )
        for ((enumName, entry) in pinned) {
            val (values, expected) = entry
            val missing = expected - names(values).toSet()
            assertTrue(
                "$enumName entries $missing renamed/removed: stored settings, profiles and recipes would " +
                    "silently fall back. Keep the entry (deprecate it) or add a migration.",
                missing.isEmpty()
            )
        }
    }

    @Test
    fun everySerializableEnumInPersistedClassesIsPinned() {
        // Enums reachable from persisted classes; a new one must be pinned above.
        val reachable = listOf(
            de.optibooth.settings.OptiboothSettings.serializer().descriptor,
            de.optibooth.settings.EventSettings.serializer().descriptor,
            de.optibooth.collage.PhotoRecipe.serializer().descriptor,
            AdaptiveFrame.serializer().descriptor,
            FrameCorrectionsFile.serializer().descriptor
        ).flatMap { enumsIn(it) }.toSet()
        val pinnedEnums = setOf(
            "CaptureMode", "PhotoLook", "OutputFormat", "MaxFileSizePreset", "PhotoQuality", "LiveViewQuality",
            "RemoteTriggerAccess", "GuestWifiMode", "WifiSecurity", "FrameAnchor", "FrameFit",
            "CameraLook", "SkinSmoothing", "CollageStyle", "CollageColor", "Occasion", "AttractMood"
        )
        val unpinned = reachable - pinnedEnums
        assertTrue("persisted enums $unpinned are not pinned in EnumPersistenceTest – add their entry names", unpinned.isEmpty())
    }

    private fun enumsIn(
        d: kotlinx.serialization.descriptors.SerialDescriptor,
        seen: MutableSet<String> = mutableSetOf()
    ): Set<String> {
        if (!seen.add(d.serialName)) return emptySet()
        if (d.kind == kotlinx.serialization.descriptors.SerialKind.ENUM) return setOf(d.serialName.substringAfterLast('.').removeSuffix("?"))
        return (0 until d.elementsCount).flatMap { enumsIn(d.getElementDescriptor(it), seen) }.toSet()
    }
}
