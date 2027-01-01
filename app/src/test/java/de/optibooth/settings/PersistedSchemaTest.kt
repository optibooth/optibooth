package de.optibooth.settings

import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameCorrectionsFile
import de.optibooth.render.frame.FramePart
import de.optibooth.render.frame.FramePiece
import de.optibooth.render.frame.FrameWindow
import de.optibooth.render.frame.PartCorrection
import de.optibooth.collage.PhotoRecipe
import de.optibooth.collage.PhotoRecipeSlot
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.elementNames
import de.optibooth.share.ShareKeys
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Field names of every persisted `@Serializable` class are part of the storage format (DataStore
 * JSON, profile archives, recipes, frame manifests). Renaming or removing one silently resets
 * that value for every existing install. Adding fields is fine: append them to the snapshot.
 */
class PersistedSchemaTest {

    private val snapshot: Map<KSerializer<*>, List<String>> = mapOf(
        OptiboothSettings.serializer() to listOf(
            "countdownSec", "reviewSec", "selectedFrameId", "frameText", "httpShareEnabled", "afBeforeShutter",
            "soundEnabled", "captureMode", "photoQuality", "liveViewQuality", "frameUploadWebEnabled",
            "cameraProviderId", "collageShowFooter", "framesOnCollages", "mosaicGrid", "outputFormat",
            "maxFileSizePreset", "interShotSec", "collageFramePool", "smartCropEnabled", "photoLook",
            "powerSavingEnabled", "powerSavingIdleSec", "powerSavingMinBrightnessPercent",
            "powerSavingDimBrightnessEnabled", "exportToSystemGallery", "galleryIndexEnabled",
            "guestGalleryEnabled", "kioskModeEnabled", "adminPinHash", "remoteShutterKeysEnabled",
            "remoteTriggerAccess", "guestWifiMode", "guestWifiSsid", "guestWifiPassword", "guestWifiSecurity",
            "photoWallEnabled", "attractModeEnabled", "attractIdleSec", "attractShowPhotos",
            "immersiveCollage", "shareOpenAccess", "cameraLook", "skinSmoothing", "burstBoomerang", "mirrorPhotos",
            "resetGuestStyle", "operatorStyle", "guestResetSec",
            "remoteStyleEnabled", "setupPending", "collageStyle", "occasion", "collageColor", "collageReviewSec", "frameColor", "boomerangSec",
            "attractScenes", "attractMood"
        ),
        // guestGalleryEnabled/photoWallEnabled were dropped on purpose (privacy): old files still
        // decode, the values are ignored (EventProfilesTest.profilesNeverSwitchOnGuestGalleryOrPhotoWall).
        EventSettings.serializer() to listOf(
            "captureMode", "mosaicGrid", "selectedFrameId", "collageFramePool", "framesOnCollages", "frameText",
            "collageShowFooter", "photoLook", "smartCropEnabled", "countdownSec", "reviewSec", "interShotSec",
            "soundEnabled", "afBeforeShutter", "outputFormat", "maxFileSizePreset", "attractModeEnabled",
            "attractIdleSec", "attractShowPhotos", "immersiveCollage", "cameraLook", "skinSmoothing", "collageStyle", "occasion", "collageColor", "collageReviewSec", "frameColor", "boomerangSec",
            "attractScenes", "attractMood"
        ),
        BoothStyle.serializer() to listOf("captureMode", "mosaicGrid", "selectedFrameId", "photoLook", "cameraLook", "skinSmoothing", "framesOnCollages", "collageStyle", "collageColor", "frameColor", "boomerangSec"),
        ShareKeys.serializer() to listOf(
            "secret", "framesGeneration", "guestGalleryGeneration", "guestRemoteGeneration", "remoteGeneration", "wallGeneration"
        ),
        EventProfile.serializer() to listOf("id", "name", "settings", "builtIn"),
        EventProfilesState.serializer() to listOf("custom", "activeId", "edited", "hasFrameMixes"),
        EventProfileArchive.Manifest.serializer() to listOf("format", "name", "settings", "frames"),
        EventProfileArchive.FrameRef.serializer() to listOf("id", "label", "file"),
        PhotoRecipe.serializer() to listOf(
            "mode", "frameId", "frameText", "showFooter", "framesOnCollages", "mosaicGrid", "photoLook",
            "smartCropEnabled", "framePool", "quality", "outputFormat", "slots", "slotCount", "frameSeed",
            "captureYear", "slotFrames", "collageStyle", "occasion", "captureDate", "collageColor"
        ),
        PhotoRecipeSlot.serializer() to listOf("sourceId", "mirrored", "index"),
        AdaptiveFrame.serializer() to listOf("version", "sourceW", "sourceH", "parts", "sourceKey", "opening"),
        FramePart.serializer() to listOf(
            "id", "label", "anchor", "fit", "boundsL", "boundsT", "boundsR", "boundsB", "pieces", "endCap", "betweenCorners"
        ),
        FrameWindow.serializer() to listOf("left", "top", "right", "bottom"),
        FramePiece.serializer() to listOf("file", "srcL", "srcT", "srcR", "srcB"),
        PartCorrection.serializer() to listOf("l", "t", "r", "b", "anchor", "fit"),
        FrameCorrectionsFile.serializer() to listOf("version", "parts")
    )

    @Test
    fun persistedFieldNamesAreStable() {
        val problems = snapshot.mapNotNull { (serializer, expected) ->
            val actual = serializer.descriptor.elementNames.toList()
            val missing = expected - actual.toSet()
            val added = actual - expected.toSet()
            val name = serializer.descriptor.serialName.substringAfterLast('.')
            when {
                missing.isNotEmpty() ->
                    "$name: persisted field renamed/removed $missing – add a migration instead (keep the old name, " +
                        "map it on load) or, if dropping the value is intended, document why in this snapshot."
                added.isNotEmpty() -> "$name: new fields $added – append them to the snapshot in PersistedSchemaTest."
                else -> null
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
