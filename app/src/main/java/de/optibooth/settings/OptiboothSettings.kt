package de.optibooth.settings

import java.util.Locale
import de.optibooth.R
import androidx.annotation.StringRes
import android.content.Context
import de.optibooth.core.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import de.optibooth.kiosk.PinThrottle
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val Context.optiboothDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "optibooth_datastore"
)

/**
 * Templates: where the photos of a collage go. Paper, lettering and decoration come from [CollageStyle].
 * Enum names are persisted: never rename or remove an entry (unknown names are coerced to the default on load).
 */
@Serializable
enum class CaptureMode(
    @param:StringRes val labelRes: Int,
    /** Photos this template needs: capture flow, viewfinder counter, editor slots, thumbnails and renderer ask here. */
    val photoCount: Int
) {
    SINGLE(R.string.mode_single, 1),
    HERO_POLAROIDS_4(R.string.mode_hero_polaroids_4, 4),
    POLAROID_FAN_3(R.string.mode_polaroid_fan_3, 3),
    SHAPE_HEART(R.string.mode_shape_heart, 3),
    SHAPE_TREE(R.string.mode_shape_tree, 4),
    SHAPE_BAUBLE(R.string.mode_shape_bauble, 3),
    SHAPE_STAR(R.string.mode_shape_star, 3),
    POLAROID_4(R.string.mode_polaroid_4, 4),
    STRIP_3(R.string.mode_strip_3, 3),
    STORY_3(R.string.mode_story_3, 3),
    /** Short looping clip (forward + backward) from the live view, saved as MP4. */
    BOOMERANG(R.string.mode_boomerang, 1),
    SHAPE_RINGS(R.string.mode_shape_rings, 2),
    SHAPE_BALLOONS(R.string.mode_shape_balloons, 3),
    COUNTDOWN_3(R.string.mode_countdown_3, 3),
    /** One shape made of tiles that repeat the photos. */
    MOSAIC_HEART(R.string.mode_mosaic_heart, 4),
    MOSAIC_TREE(R.string.mode_mosaic_tree, 4),
    MOSAIC_BAUBLE(R.string.mode_mosaic_bauble, 4)
}

/** Pause between the photos of a collage: time to change places or props. */
val INTER_SHOT_RANGE_SEC = 1..20

const val COLLAGE_REVIEW_DEFAULT_SEC = 10
val COLLAGE_REVIEW_RANGE_SEC = 0..60

const val ATTRACT_IDLE_MIN_SEC = 10
const val ATTRACT_IDLE_MAX_SEC = 300
const val ATTRACT_IDLE_DEFAULT_SEC = 30

/**
 * True for every template that renders a composed collage. Branch on this, never on `photoCount == 1`.
 */
val CaptureMode.isComposite: Boolean
    get() = this != CaptureMode.SINGLE && this != CaptureMode.BOOMERANG

/** One full-frame picture (photo or clip): live overlay, previews and frames behave like [CaptureMode.SINGLE]. */
val CaptureMode.isMosaic: Boolean
    get() = this == CaptureMode.MOSAIC_HEART || this == CaptureMode.MOSAIC_TREE || this == CaptureMode.MOSAIC_BAUBLE

val CaptureMode.isSingleFrame: Boolean
    get() = this == CaptureMode.SINGLE || this == CaptureMode.BOOMERANG

/** Recorded from the viewfinder stream: impossible with a camera that has none. */
val CaptureMode.needsLiveView: Boolean
    get() = this == CaptureMode.BOOMERANG

@Serializable
enum class PhotoLook(@param:StringRes val labelRes: Int) {
    NONE(R.string.look_none),
    WARM_GOLD(R.string.look_warm_gold),
    VINTAGE_FILM(R.string.look_vintage_film),
    BW_HIGH_CONTRAST(R.string.look_bw_high_contrast),
    SOFT_GLOW(R.string.look_soft_glow)
}

/** Developed by the camera body into the photo, instead of a [PhotoLook]. Names are persisted. */
@Serializable
enum class CameraLook(@param:StringRes val labelRes: Int) {
    STANDARD(R.string.look_none),
    PORTRAIT(R.string.camera_look_portrait),
    NEUTRAL(R.string.camera_look_neutral),
    VIVID(R.string.camera_look_vivid),
    VIVID_BRIGHT(R.string.camera_look_vivid_bright),
    FILM(R.string.camera_look_film),
    INSTANT(R.string.camera_look_instant),
    SOFT_BRIGHT(R.string.camera_look_soft_bright),
    BLACK_WHITE(R.string.camera_look_black_white),
    SEPIA(R.string.camera_look_sepia)
}

/** Soft skin effect of the camera body. Names are persisted. */
@Serializable
enum class SkinSmoothing(@param:StringRes val labelRes: Int) {
    OFF(R.string.common_off),
    LOW(R.string.skin_low),
    MEDIUM(R.string.skin_medium),
    HIGH(R.string.skin_high)
}

/** What an idle booth shows; several take turns. Names are persisted. */
@Serializable
enum class AttractScene(@param:StringRes val labelRes: Int) {
    /** Prints float in three depths, the view flies to one after the other. */
    FLOATING_PRINTS(R.string.attract_scene_floating),
    /** The live picture; looks and frames change with a wave of light. */
    MIRROR(R.string.attract_scene_mirror),
    /** Prints fall onto a pile until a gust takes them away. */
    PRINT_RAIN(R.string.attract_scene_rain);

    companion object {
        val DEFAULT: Set<AttractScene> = setOf(FLOATING_PRINTS, MIRROR)
    }
}

/** Pace and colors of the attract mode. Names are persisted. */
@Serializable
enum class AttractMood(@param:StringRes val labelRes: Int) {
    CALM(R.string.attract_mood_calm),
    PARTY(R.string.attract_mood_party)
}

@Serializable
enum class OutputFormat(@param:StringRes val labelRes: Int, val extension: String, val mimeType: String) {
    JPEG(R.string.format_jpeg, "jpg", "image/jpeg"),
    WEBP(R.string.format_webp, "webp", "image/webp")
}

@Serializable
enum class MaxFileSizePreset(@param:StringRes val labelRes: Int, val maxBytes: Int) {
    UNLIMITED(R.string.max_size_unlimited, 0),
    MB_4(R.string.max_size_4mb, 4 * 1024 * 1024),
    MB_2(R.string.max_size_2mb, 2 * 1024 * 1024),
    MB_1(R.string.max_size_1mb, 1024 * 1024),
    KB_500(R.string.max_size_500kb, 500 * 1024)
}

@Serializable
enum class PhotoQuality(
    @param:StringRes val labelRes: Int,
    val cameraOriginal: Boolean,
    val maxSingleDim: Int,
    val collageW: Int,
    val collageH: Int,
    val jpegQuality: Int
) {
    LOW(R.string.quality_low, false, 1920, 1920, 1280, 88),
    MEDIUM(R.string.quality_medium, true, 3840, 3840, 2560, 92),
    FULL(R.string.quality_full, true, Int.MAX_VALUE, 6000, 4000, 96)
}

@Serializable
enum class LiveViewQuality(
    @param:StringRes val labelRes: Int,
    val inSampleSize: Int,
    val rgb565: Boolean,
    val frameDelayMs: Long
) {
    LOW(R.string.quality_low, 2, true, 10L),
    MEDIUM(R.string.quality_medium, 1, true, 0L),
    FULL(R.string.quality_full, 1, false, 0L)
}

/**
 * Who may trigger the shutter from a phone browser (`/remote` on the share server).
 * Names are persisted: never rename entries.
 */
@Serializable
enum class RemoteTriggerAccess {
    /** No web remote. */
    OFF,
    /** Only whoever scans the operator QR in the settings (revocable link). */
    QR_ONLY,
    /** Additionally linked on every guest download page. */
    EVERYONE
}

/** How guests get onto the booth's network before scanning a photo QR. Names are persisted. */
@Serializable
enum class GuestWifiMode {
    /** No Wi-Fi step; guests are expected to be on the right network already. */
    OFF,
    /** Operator-entered network (system hotspot of the tablet, venue router). */
    MANUAL,
    /** The app opens its own local-only hotspot; name and password change on every start. */
    APP_HOTSPOT
}

/** Security of the guest network as encoded in a `WIFI:` QR code (`T:` field). Names are persisted. */
@Serializable
enum class WifiSecurity(val qrType: String) {
    WPA("WPA"),
    WPA3("SAE"),
    OPEN("nopass")
}

/** Default title for frames and collage footers, fits any event; follows the calendar and the device language. */
fun defaultFrameText(year: Int = EventDate.today().year, locale: Locale = Locale.getDefault()): String =
    EventTexts.of(locale).party.title(year)

@Serializable
data class OptiboothSettings(
    val countdownSec: Int = 3,
    val reviewSec: Int = 5,
    /** How long a finished collage fills the screen; 0 = small in the corner like a single photo. A touch stops the time. */
    val collageReviewSec: Int = COLLAGE_REVIEW_DEFAULT_SEC,
    val selectedFrameId: String = "none",
    val frameText: String = defaultFrameText(),
    val httpShareEnabled: Boolean = true,
    val afBeforeShutter: Boolean = true,
    val soundEnabled: Boolean = true,
    val captureMode: CaptureMode = CaptureMode.SINGLE,
    val photoQuality: PhotoQuality = PhotoQuality.LOW,
    val liveViewQuality: LiveViewQuality = LiveViewQuality.MEDIUM,
    val frameUploadWebEnabled: Boolean = false,
    /** Every enabled web page works without the token from its QR for everyone in the same network. */
    val shareOpenAccess: Boolean = false,
    /**
     * Camera the operator explicitly picked; "" = automatic (last connected, else first available
     * by priority, see `startupCamera`). Never written by automatic picks: the camera that last
     * reached Ready lives under its own key ([SettingsRepository.loadLastConnectedCamera]).
     */
    val cameraProviderId: String = "",
    val collageShowFooter: Boolean = true,
    /** Apply the selected frame to every rectangular collage photo. Off: the [collageStyle] speaks for itself. */
    val framesOnCollages: Boolean = false,
    /** Tiles across a mosaic, see [CollageLook.mosaicColumns]. */
    val mosaicGrid: Int = MOSAIC_COLUMNS,
    /** How long a boomerang is recorded, see [boomerangMs]. */
    val boomerangSec: Int = BOOMERANG_SEC,
    val collageStyle: CollageStyle = CollageStyle.MAGAZINE,
    val occasion: Occasion = Occasion.PARTY,
    /** null: the color the style brings along. */
    val collageColor: CollageColor? = null,
    /** What the frames wear that can change color; null: as they were drawn. */
    val frameColor: CollageColor? = null,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val maxFileSizePreset: MaxFileSizePreset = MaxFileSizePreset.UNLIMITED,
    val interShotSec: Int = 2,
    val collageFramePool: Set<String> = emptySet(),
    /** Moves crops towards faces. Off: photos stay as they were framed in the live view. */
    val smartCropEnabled: Boolean = false,
    /** Experimental: collages are shot inside the template (live view in the current slot). */
    val immersiveCollage: Boolean = false,
    val photoLook: PhotoLook = PhotoLook.NONE,
    /** null: never touched here, the camera keeps what is set on its body. */
    val cameraLook: CameraLook? = null,
    /** Boomerangs of photos in quick succession instead of the live view, if the camera can. */
    val burstBoomerang: Boolean = true,
    /** Live view like in a mirror. Photos are always as others see it. The name is persisted. */
    val mirrorPhotos: Boolean = true,
    /** No longer read: was on by default and is stored as on everywhere. [guestResetSec] replaced it; the name is persisted. */
    val resetGuestStyle: Boolean = true,
    /** Seconds without a touch until the booth goes back to [operatorStyle]; 0: what guests choose stays. */
    val guestResetSec: Int = 0,
    /** As the operator left the settings; null until they were closed once. */
    val operatorStyle: BoothStyle? = null,
    val skinSmoothing: SkinSmoothing? = null,
    val powerSavingEnabled: Boolean = false,
    val powerSavingIdleSec: Int = 120,
    val powerSavingMinBrightnessPercent: Int = 0,
    val powerSavingDimBrightnessEnabled: Boolean = false,
    /**
     * Photos live in Documents/Optibooth and survive an uninstall; off: in the app only. Before Android 11: copy
     * them into Pictures/Optibooth. The name is persisted.
     */
    val exportToSystemGallery: Boolean = true,
    /** Operator gallery of all photos in the browser (admin QR only; guests see only their own photo). */
    val galleryIndexEnabled: Boolean = false,
    /** Guests may open a gallery of all photos from their own share page (read-only, LAN only). */
    val guestGalleryEnabled: Boolean = false,
    /** Pins the app (lock task / screen pinning) and swallows Back at the root screen. */
    val kioskModeEnabled: Boolean = false,
    /** SHA-256 of the operator PIN guarding settings; null = no PIN. */
    val adminPinHash: String? = null,
    /** Hardware keys (Bluetooth remote, volume, camera key) trigger the shutter. */
    val remoteShutterKeysEnabled: Boolean = true,
    /** Web remote shutter on the share server; see [RemoteTriggerAccess]. */
    val remoteTriggerAccess: RemoteTriggerAccess = RemoteTriggerAccess.OFF,
    /** Phones with the web remote may also choose template, frame and look. */
    val remoteStyleEnabled: Boolean = true,
    /** Wi-Fi step in front of every photo QR; see [GuestWifiMode]. */
    val guestWifiMode: GuestWifiMode = GuestWifiMode.OFF,
    val guestWifiSsid: String = "",
    /** Stored on the device only (DataStore); never leaves it except inside the guest Wi-Fi QR. */
    val guestWifiPassword: String = "",
    val guestWifiSecurity: WifiSecurity = WifiSecurity.WPA,
    /** Live slideshow of all photos at `/wall` (operator QR, e.g. for a TV or laptop browser). */
    val photoWallEnabled: Boolean = false,
    /** The idle live view turns into a show ([attractScenes]) with a "tap to start" call to action. */
    val attractModeEnabled: Boolean = true,
    val attractIdleSec: Int = ATTRACT_IDLE_DEFAULT_SEC,
    /** Attract mode shows recent guest photos; off = sample prints. */
    val attractShowPhotos: Boolean = true,
    /** Never empty in the UI; read empty as [AttractScene.DEFAULT]. */
    @Serializable(with = AttractScenesSerializer::class)
    val attractScenes: Set<AttractScene> = AttractScene.DEFAULT,
    val attractMood: AttractMood = AttractMood.CALM,
    /** Fresh install whose setup was not finished or skipped yet. Off by default: existing installs never see it. */
    val setupPending: Boolean = false
) {
    /** Printed on collages; empty = none. */
    val collageTitle: String get() = if (collageShowFooter) frameText.trim() else ""

    val collageLook: CollageLook get() = CollageLook(collageStyle, occasion, collageColor, mosaicGrid.coerceIn(MOSAIC_COLUMNS_RANGE))

    val boomerangMs: Long get() = boomerangSec.coerceIn(BOOMERANG_SEC_RANGE) * 1000L

    /** Something else is chosen on the booth screen than the start the booth goes back to. Never with [guestResetSec] 0. */
    val hasGuestStyle: Boolean
        get() = guestResetSec > 0 && operatorStyle?.let { it.applyTo(this) != this } == true

    val powerSavingMinBrightness: Float
        get() = (powerSavingMinBrightnessPercent.coerceIn(0, 100)) / 100f
}

/** Seconds a boomerang is recorded unless somebody chooses. */
const val BOOMERANG_SEC = 2

/** On offer: a burst of a camera ends after 30 photos, which are 3 seconds. */
val BOOMERANG_SEC_RANGE = 1..3

/** What guests may change on the booth screen or their phone. */
@Serializable
data class BoothStyle(
    val captureMode: CaptureMode = CaptureMode.SINGLE,
    val mosaicGrid: Int = MOSAIC_COLUMNS,
    val selectedFrameId: String = "none",
    val photoLook: PhotoLook = PhotoLook.NONE,
    val cameraLook: CameraLook? = null,
    val skinSmoothing: SkinSmoothing? = null,
    /** null: stored before this belonged to the style. */
    val framesOnCollages: Boolean? = null,
    /** null: stored before there were styles. */
    val collageStyle: CollageStyle? = null,
    val collageColor: CollageColor? = null,
    val frameColor: CollageColor? = null,
    val boomerangSec: Int = BOOMERANG_SEC
) {
    fun applyTo(s: OptiboothSettings): OptiboothSettings = s.copy(
        captureMode = captureMode,
        mosaicGrid = mosaicGrid,
        selectedFrameId = selectedFrameId,
        photoLook = photoLook,
        // null: not touched by the operator. Once a guest changed the camera, its standard brings it back.
        cameraLook = cameraLook ?: s.cameraLook?.let { CameraLook.STANDARD },
        skinSmoothing = skinSmoothing ?: s.skinSmoothing?.let { SkinSmoothing.OFF },
        framesOnCollages = framesOnCollages ?: s.framesOnCollages,
        collageStyle = collageStyle ?: s.collageStyle,
        collageColor = if (collageStyle == null) s.collageColor else collageColor,
        frameColor = frameColor,
        boomerangSec = boomerangSec
    )

    companion object {
        fun of(s: OptiboothSettings) = BoothStyle(
            s.captureMode, s.mosaicGrid, s.selectedFrameId, s.photoLook, s.cameraLook, s.skinSmoothing,
            s.framesOnCollages, s.collageStyle, s.collageColor, s.frameColor, s.boomerangSec
        )
    }
}

interface SettingsRepository {
    val settingsFlow: Flow<OptiboothSettings>
    suspend fun load(): OptiboothSettings


    /** The loaded settings come from a version without [CollageStyle]: the active event decides. */
    val predatesStyles: Boolean get() = false
    suspend fun save(settings: OptiboothSettings)

    /** Camera that last reached Ready; own key, so the debounced settings save never touches it. */
    suspend fun loadLastConnectedCamera(): String?
    suspend fun saveLastConnectedCamera(providerId: String)

    /** Wrong admin-PIN backoff; own keys so restarts and dialog dismissals don't reset it. */
    suspend fun loadPinThrottle(): PinThrottle
    suspend fun savePinThrottle(throttle: PinThrottle)
}

class SettingsStore(private val dataStore: DataStore<Preferences>) : SettingsRepository {

    companion object {
        private val KEY_SETTINGS_JSON = stringPreferencesKey("settings_json")
        /** Prompts of the AI effect (removed after v1.6.0); only used to delete them. */
        private val KEY_REMOVED_AI_PRESETS = stringPreferencesKey("ai_presets_json")
        /** Raw settings JSON that failed to decode (see [SettingsCodec]); written once per distinct value. */
        internal val KEY_SETTINGS_BACKUP = stringPreferencesKey("settings_json_unreadable_backup")
        private val KEY_LAST_CONNECTED_CAMERA = stringPreferencesKey("last_connected_camera_id")
        private val KEY_PIN_FAILURES = intPreferencesKey("admin_pin_failures")
        private val KEY_PIN_LOCKED_UNTIL = longPreferencesKey("admin_pin_locked_until_ms")
        private const val TAG = "SettingsStore"

        internal val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }
    }

    override val settingsFlow: Flow<OptiboothSettings> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_SETTINGS_JSON]
        if (raw != null) {
            SettingsCodec.decode(raw).settings
        } else {
            OptiboothSettings()
        }
    }

    @Volatile
    override var predatesStyles: Boolean = false
        private set

    override suspend fun load(): OptiboothSettings {
        val prefs = dataStore.data.first()
        if (KEY_REMOVED_AI_PRESETS in prefs) removeAiPresets()
        val raw = prefs[KEY_SETTINGS_JSON]
        if (raw != null) {
            val decoded = SettingsCodec.decode(raw)
            if (decoded.corrupt) keepCorruptBackup(raw, decoded.droppedFields)
            predatesStyles = SettingsCodec.predatesStyles(raw)
            return decoded.settings
        }
        // Saved right away: the default event title keeps the language of the first start.
        return OptiboothSettings(setupPending = true).also { save(it) }
    }

    /** Cleanup only: a failure must not keep the settings from loading. */
    private suspend fun removeAiPresets() {
        runCatching { dataStore.edit { it.remove(KEY_REMOVED_AI_PRESETS) } }
            .onFailure { Log.w(TAG, "AI_PRESETS_REMOVE_FAIL", it) }
    }

    override suspend fun loadLastConnectedCamera(): String? =
        dataStore.data.first()[KEY_LAST_CONNECTED_CAMERA]?.takeIf { it.isNotBlank() }

    override suspend fun loadPinThrottle(): PinThrottle {
        val prefs = dataStore.data.first()
        return PinThrottle(prefs[KEY_PIN_FAILURES] ?: 0, prefs[KEY_PIN_LOCKED_UNTIL] ?: 0L)
    }

    override suspend fun savePinThrottle(throttle: PinThrottle) {
        dataStore.edit { prefs ->
            prefs[KEY_PIN_FAILURES] = throttle.failures
            prefs[KEY_PIN_LOCKED_UNTIL] = throttle.lockedUntilMs
        }
    }

    override suspend fun saveLastConnectedCamera(providerId: String) {
        dataStore.edit { prefs -> prefs[KEY_LAST_CONNECTED_CAMERA] = providerId }
    }

    /**
     * The unreadable original is kept under its own key (the next save overwrites the main one),
     * so an operator or a later app version can still recover what the fallback lost.
     */
    private suspend fun keepCorruptBackup(raw: String, dropped: Set<String>) {
        Log.w(TAG, "SETTINGS_DECODE_FAIL fields=$dropped; raw JSON kept under ${KEY_SETTINGS_BACKUP.name}")
        runCatching {
            dataStore.edit { prefs -> if (prefs[KEY_SETTINGS_BACKUP] != raw) prefs[KEY_SETTINGS_BACKUP] = raw }
        }.onFailure { Log.w(TAG, "SETTINGS_BACKUP_FAIL", it) }
    }

    override suspend fun save(settings: OptiboothSettings) {
        val encoded = SettingsCodec.encode(settings)
        dataStore.edit { prefs ->
            prefs[KEY_SETTINGS_JSON] = encoded
        }
    }
}
