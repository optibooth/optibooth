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
 * Collage templates. Every entry is a self-contained, named design (layout + decoration +
 * typography); there is no separate theme. Enum names are persisted — never rename or remove
 * an entry (unknown names are coerced to the default on load). Declaration order = picker order.
 */
@Serializable
enum class CaptureMode(
    @param:StringRes val labelRes: Int,
    /**
     * Photos of the template's default layout. Private on purpose: mosaics take a grid-dependent
     * number of photos, so capture code must ask [photoCount] (or [OptiboothSettings.photoCount]).
     */
    private val fixedShotCount: Int
) {
    SINGLE(R.string.mode_single, 1),
    FILMSTRIP_3(R.string.mode_filmstrip_3, 3),
    GRID_4_GOLD(R.string.mode_grid_4_gold, 4),
    HERO_POLAROIDS_4(R.string.mode_hero_polaroids_4, 4),
    POLAROID_FAN_3(R.string.mode_polaroid_fan_3, 3),
    SHAPE_HEART(R.string.mode_shape_heart, 4),
    SHAPE_TREE(R.string.mode_shape_tree, 4),
    SHAPE_BAUBLE(R.string.mode_shape_bauble, 4),
    SHAPE_STAR(R.string.mode_shape_star, 4),
    COLLAGE_4(R.string.mode_collage_4, 4),
    POLAROID_4(R.string.mode_polaroid_4, 4),
    STRIP_3(R.string.mode_strip_3, 3),
    COLLAGE_2(R.string.mode_collage_2, 2),
    STORY_3(R.string.mode_story_3, 3),
    COLLAGE_3(R.string.mode_collage_3, 3),
    STRIP_DOUBLE(R.string.mode_strip_double, 3),
    COLLAGE_5(R.string.mode_collage_5, 5),
    NEW_YEAR_4(R.string.mode_new_year_4, 4),
    RECAP_HERO_4(R.string.mode_recap_hero_4, 4),
    RECAP_YEAR_6(R.string.mode_recap_year_6, 6),
    RECAP_GRID_9(R.string.mode_recap_grid_9, 9),
    /** Short looping clip (forward + backward) from the live view, saved as MP4. */
    BOOMERANG(R.string.mode_boomerang, 1);

    /**
     * Number of photos this template needs. Single source of truth for capture flow, viewfinder
     * counter, editor slots, thumbnails and renderer – mosaics derive it from the grid level.
     */
    fun photoCount(mosaicGrid: Int): Int =
        if (isMosaic) mosaicPhotosForGrid(mosaicGrid) else fixedShotCount
}

/**
 * Photo mosaics (heart, tree, bauble, star): grid level 1..5 = number of tile columns.
 * Level 3 matches the reference proportions (bauble 3×3, star/tree ~3 columns).
 */
const val MOSAIC_GRID_MIN = 1
const val MOSAIC_GRID_MAX = 5
const val MOSAIC_GRID_DEFAULT = 3

/** Pause between the photos of a collage: time to change places or props. */
val INTER_SHOT_RANGE_SEC = 1..20

const val ATTRACT_IDLE_MIN_SEC = 10
const val ATTRACT_IDLE_MAX_SEC = 300
const val ATTRACT_IDLE_DEFAULT_SEC = 30

/** Photos captured for a mosaic: grid 1 → one photo fills the shape; grid ≥ 2 → 4 photos. */
const val MOSAIC_PHOTOS = 4

/**
 * True for every template that renders a composed collage, independent of how many photos it needs.
 * A mosaic with grid 1 takes one photo but is still a mosaic. Branch on this, never on `photoCount == 1`.
 */
val CaptureMode.isComposite: Boolean
    get() = this != CaptureMode.SINGLE && this != CaptureMode.BOOMERANG

/** One full-frame picture (photo or clip): live overlay, previews and frames behave like [CaptureMode.SINGLE]. */
val CaptureMode.isSingleFrame: Boolean
    get() = this == CaptureMode.SINGLE || this == CaptureMode.BOOMERANG

/** Recorded from the viewfinder stream: impossible with a camera that has none. */
val CaptureMode.needsLiveView: Boolean
    get() = this == CaptureMode.BOOMERANG

val CaptureMode.isMosaic: Boolean
    get() = this == CaptureMode.SHAPE_HEART || this == CaptureMode.SHAPE_TREE ||
        this == CaptureMode.SHAPE_BAUBLE || this == CaptureMode.SHAPE_STAR

fun mosaicColumns(mosaicGrid: Int): Int = mosaicGrid.coerceIn(MOSAIC_GRID_MIN, MOSAIC_GRID_MAX)

fun mosaicPhotosForGrid(mosaicGrid: Int): Int = if (mosaicColumns(mosaicGrid) <= 1) 1 else MOSAIC_PHOTOS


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
    /** Apply the selected frame to every collage photo (all templates except photo mosaics). */
    val framesOnCollages: Boolean = true,
    /** Mosaic grid level 1..5 (= tile columns); photo count follows ([mosaicPhotosForGrid]). */
    val mosaicGrid: Int = MOSAIC_GRID_DEFAULT,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val maxFileSizePreset: MaxFileSizePreset = MaxFileSizePreset.UNLIMITED,
    val interShotSec: Int = 2,
    val collageFramePool: Set<String> = emptySet(),
    val smartCropEnabled: Boolean = true,
    /** Experimental: collages are shot inside the template (live view in the current slot). */
    val immersiveCollage: Boolean = false,
    val photoLook: PhotoLook = PhotoLook.NONE,
    /** null: never touched here, the camera keeps what is set on its body. */
    val cameraLook: CameraLook? = null,
    /** Boomerangs of photos in quick succession instead of the live view, if the camera can. */
    val burstBoomerang: Boolean = true,
    /** Live view and photos like in a mirror; off: as others see it, text stays readable. */
    val mirrorPhotos: Boolean = true,
    /** An idle booth goes back to [operatorStyle], so that no guest starts with the choice of another. */
    val resetGuestStyle: Boolean = true,
    /** As the operator left the settings; null until they were closed once. */
    val operatorStyle: BoothStyle? = null,
    val skinSmoothing: SkinSmoothing? = null,
    val powerSavingEnabled: Boolean = false,
    val powerSavingIdleSec: Int = 120,
    val powerSavingMinBrightnessPercent: Int = 0,
    val powerSavingDimBrightnessEnabled: Boolean = false,
    /** Mirror photos into Pictures/Optibooth; deleting in the app also deletes the copy. */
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
    /** Idle live view turns into a slideshow with a "tap to start" call to action. */
    val attractModeEnabled: Boolean = true,
    val attractIdleSec: Int = ATTRACT_IDLE_DEFAULT_SEC,
    /** Attract slideshow shows recent guest photos; off = animated call to action only. */
    val attractShowPhotos: Boolean = true
) {
    /** Photos the given template needs with these settings (see [CaptureMode.photoCount]). */
    fun photoCount(mode: CaptureMode = captureMode): Int = mode.photoCount(mosaicGrid)

    /** Something else is chosen on the booth screen than the operator set up as the start. */
    val hasGuestStyle: Boolean
        get() = resetGuestStyle && operatorStyle?.let { it.applyTo(this) != this } == true

    val powerSavingMinBrightness: Float
        get() = (powerSavingMinBrightnessPercent.coerceIn(0, 100)) / 100f
}

/** What guests may change on the booth screen or their phone. */
@Serializable
data class BoothStyle(
    val captureMode: CaptureMode = CaptureMode.SINGLE,
    val mosaicGrid: Int = MOSAIC_GRID_DEFAULT,
    val selectedFrameId: String = "none",
    val photoLook: PhotoLook = PhotoLook.NONE,
    val cameraLook: CameraLook? = null,
    val skinSmoothing: SkinSmoothing? = null,
    /** null: stored before this belonged to the style. */
    val framesOnCollages: Boolean? = null
) {
    fun applyTo(s: OptiboothSettings): OptiboothSettings = s.copy(
        captureMode = captureMode,
        mosaicGrid = mosaicGrid,
        selectedFrameId = selectedFrameId,
        photoLook = photoLook,
        // null: not touched by the operator. Once a guest changed the camera, its standard brings it back.
        cameraLook = cameraLook ?: s.cameraLook?.let { CameraLook.STANDARD },
        skinSmoothing = skinSmoothing ?: s.skinSmoothing?.let { SkinSmoothing.OFF },
        framesOnCollages = framesOnCollages ?: s.framesOnCollages
    )

    /** Takes over what changed from [before] to [after], and nothing a guest had chosen earlier. */
    fun follow(before: BoothStyle, after: BoothStyle): BoothStyle = BoothStyle(
        captureMode = if (after.captureMode != before.captureMode) after.captureMode else captureMode,
        mosaicGrid = if (after.mosaicGrid != before.mosaicGrid) after.mosaicGrid else mosaicGrid,
        selectedFrameId = if (after.selectedFrameId != before.selectedFrameId) after.selectedFrameId else selectedFrameId,
        photoLook = if (after.photoLook != before.photoLook) after.photoLook else photoLook,
        cameraLook = if (after.cameraLook != before.cameraLook) after.cameraLook else cameraLook,
        skinSmoothing = if (after.skinSmoothing != before.skinSmoothing) after.skinSmoothing else skinSmoothing,
        framesOnCollages = if (after.framesOnCollages != before.framesOnCollages) after.framesOnCollages else framesOnCollages
    )

    companion object {
        fun of(s: OptiboothSettings) = BoothStyle(
            s.captureMode, s.mosaicGrid, s.selectedFrameId, s.photoLook, s.cameraLook, s.skinSmoothing,
            s.framesOnCollages
        )
    }
}

interface SettingsRepository {
    val settingsFlow: Flow<OptiboothSettings>
    suspend fun load(): OptiboothSettings

    /** The loaded settings come from a version in which "random" always included the Christmas frames. */
    val predatesFrameMix: Boolean get() = false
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
    override var predatesFrameMix: Boolean = false
        private set

    override suspend fun load(): OptiboothSettings {
        val prefs = dataStore.data.first()
        if (KEY_REMOVED_AI_PRESETS in prefs) removeAiPresets()
        val raw = prefs[KEY_SETTINGS_JSON]
        if (raw != null) {
            val decoded = SettingsCodec.decode(raw)
            if (decoded.corrupt) keepCorruptBackup(raw, decoded.droppedFields)
            predatesFrameMix = SettingsCodec.predatesFrameMix(raw)
            return decoded.settings
        }
        // Saved right away: the default event title keeps the language of the first start.
        return OptiboothSettings().also { save(it) }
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
