package de.optibooth.settings

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import java.time.LocalDate
import java.util.Locale
import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The part of [OptiboothSettings] that describes an *event* (look, templates, texts, timing,
 * attract screen). Everything else is a device setting ([DEVICE_FIELDS]: camera, quality, PIN,
 * kiosk, Wi-Fi, power saving, sharing and every switch that exposes photos to others such as the
 * guest gallery and the photo wall) and stays with the tablet: profiles can be exported and handed
 * to someone else, so applying or importing one never opens anything up.
 *
 * Profile files written before 2026-12 also carry `guestGalleryEnabled` / `photoWallEnabled`;
 * they still decode (unknown keys are ignored) and those values are dropped.
 */
@Serializable
data class EventSettings(
    val captureMode: CaptureMode = CaptureMode.SINGLE,
    val mosaicGrid: Int = MOSAIC_COLUMNS,
    val selectedFrameId: String = "none",
    val collageFramePool: Set<String> = emptySet(),
    val framesOnCollages: Boolean = false,
    val frameText: String = defaultFrameText(),
    val collageShowFooter: Boolean = true,
    val photoLook: PhotoLook = PhotoLook.NONE,
    val cameraLook: CameraLook? = null,
    val skinSmoothing: SkinSmoothing? = null,
    val smartCropEnabled: Boolean = false,
    val immersiveCollage: Boolean = false,
    val countdownSec: Int = 3,
    val reviewSec: Int = 5,
    val interShotSec: Int = 2,
    val soundEnabled: Boolean = true,
    val afBeforeShutter: Boolean = true,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val maxFileSizePreset: MaxFileSizePreset = MaxFileSizePreset.UNLIMITED,
    val attractModeEnabled: Boolean = true,
    val attractIdleSec: Int = ATTRACT_IDLE_DEFAULT_SEC,
    val attractShowPhotos: Boolean = true,
    val collageStyle: CollageStyle = CollageStyle.MAGAZINE,
    val occasion: Occasion = Occasion.PARTY,
    val collageColor: CollageColor? = null,
    val collageReviewSec: Int = COLLAGE_REVIEW_DEFAULT_SEC
) {
    fun applyTo(s: OptiboothSettings): OptiboothSettings = s.copy(
        captureMode = captureMode.offered,
        mosaicGrid = mosaicGrid,
        selectedFrameId = selectedFrameId,
        collageFramePool = collageFramePool,
        framesOnCollages = framesOnCollages,
        frameText = frameText,
        collageShowFooter = collageShowFooter,
        photoLook = photoLook,
        // Once the camera was changed from here, null would leave the look of the last event on it.
        cameraLook = cameraLook ?: s.cameraLook?.let { CameraLook.STANDARD },
        skinSmoothing = skinSmoothing ?: s.skinSmoothing?.let { SkinSmoothing.OFF },
        smartCropEnabled = smartCropEnabled,
        immersiveCollage = immersiveCollage,
        countdownSec = countdownSec.coerceIn(1, 10),
        reviewSec = reviewSec.coerceIn(2, 30),
        interShotSec = interShotSec.coerceIn(INTER_SHOT_RANGE_SEC),
        soundEnabled = soundEnabled,
        afBeforeShutter = afBeforeShutter,
        outputFormat = outputFormat,
        maxFileSizePreset = maxFileSizePreset,
        attractModeEnabled = attractModeEnabled,
        attractIdleSec = attractIdleSec.coerceIn(ATTRACT_IDLE_MIN_SEC, ATTRACT_IDLE_MAX_SEC),
        attractShowPhotos = attractShowPhotos,
        collageStyle = collageStyle,
        occasion = occasion,
        collageColor = collageColor,
        collageReviewSec = collageReviewSec.coerceIn(COLLAGE_REVIEW_RANGE_SEC)
    )

    /**
     * Same event: a look the camera was never asked for equals its standard, which [applyTo] writes
     * once the camera was changed from here; a template of an older version equals its successor.
     */
    fun sameAs(other: EventSettings): Boolean = normalized() == other.normalized()

    private fun normalized() = copy(captureMode = captureMode.offered, cameraLook = cameraLook ?: CameraLook.STANDARD, skinSmoothing = skinSmoothing ?: SkinSmoothing.OFF)

    /** Frame ids this event depends on (user uploads only; "none"/"random" are always there). */
    fun referencedFrameIds(): Set<String> =
        (collageFramePool + selectedFrameId).filterTo(linkedSetOf()) { it.startsWith(CUSTOM_FRAME_PREFIX) }

    /** With the frames of this version, see [RetiredFrames]. */
    fun withCurrentFrames(): EventSettings = copy(
        selectedFrameId = RetiredFrames.current(selectedFrameId),
        collageFramePool = collageFramePool.mapTo(linkedSetOf(), RetiredFrames::current)
    )

    fun remapFrames(ids: Map<String, String>): EventSettings {
        val s = withCurrentFrames()
        fun here(id: String) = ids[id] ?: id.takeUnless { it.startsWith(CUSTOM_FRAME_PREFIX) }
        return s.copy(selectedFrameId = here(s.selectedFrameId) ?: "none", collageFramePool = s.collageFramePool.mapNotNullTo(linkedSetOf(), ::here))
    }

    companion object {
        const val CUSTOM_FRAME_PREFIX = "custom_"

        fun of(s: OptiboothSettings) = EventSettings(
            captureMode = s.captureMode,
            mosaicGrid = s.mosaicGrid,
            selectedFrameId = s.selectedFrameId,
            collageFramePool = s.collageFramePool,
            framesOnCollages = s.framesOnCollages,
            frameText = s.frameText,
            collageShowFooter = s.collageShowFooter,
            photoLook = s.photoLook,
            cameraLook = s.cameraLook,
            skinSmoothing = s.skinSmoothing,
            smartCropEnabled = s.smartCropEnabled,
            immersiveCollage = s.immersiveCollage,
            countdownSec = s.countdownSec,
            reviewSec = s.reviewSec,
            interShotSec = s.interShotSec,
            soundEnabled = s.soundEnabled,
            afBeforeShutter = s.afBeforeShutter,
            outputFormat = s.outputFormat,
            maxFileSizePreset = s.maxFileSizePreset,
            attractModeEnabled = s.attractModeEnabled,
            attractIdleSec = s.attractIdleSec,
            attractShowPhotos = s.attractShowPhotos,
            collageStyle = s.collageStyle,
            occasion = s.occasion,
            collageColor = s.collageColor,
            collageReviewSec = s.collageReviewSec
        )

        /**
         * [OptiboothSettings] fields that belong to the tablet, not to an event. Every settings
         * field is either an [EventSettings] field or listed here (EventProfilesTest enforces it).
         */
        val DEVICE_FIELDS: Set<String> = setOf(
            "httpShareEnabled", "photoQuality", "liveViewQuality", "frameUploadWebEnabled",
            "shareOpenAccess",
            "cameraProviderId", "powerSavingEnabled", "powerSavingIdleSec",
            "powerSavingMinBrightnessPercent", "powerSavingDimBrightnessEnabled",
            "exportToSystemGallery", "galleryIndexEnabled", "guestGalleryEnabled",
            "kioskModeEnabled", "adminPinHash", "remoteShutterKeysEnabled", "remoteTriggerAccess",
            "remoteStyleEnabled",
            "guestWifiMode", "guestWifiSsid", "guestWifiPassword", "guestWifiSecurity",
            "photoWallEnabled", "burstBoomerang", "mirrorPhotos",
            "resetGuestStyle", "operatorStyle", "setupPending"
        )
    }
}

@Serializable
data class EventProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val settings: EventSettings,
    /** Shipped with the app: can be applied and exported, not renamed or deleted. */
    val builtIn: Boolean = false
)

/**
 * Up to version 1.13 the frames of the app were pictures, copied into the user's own. They are gone; settings,
 * profiles and recipes that name one get the design that took its place.
 */
object RetiredFrames {
    const val FILE_PREFIX = "custom_bundled_"

    private val SUCCESSORS = mapOf(
        "gingerbread" to "kugeln", "santa" to "weihnacht", "reindeer" to "winterwald", "penguin" to "eiskristall",
        "presents" to "geschenkband", "christmas_trees" to "winterwald", "fireworks" to "feuerwerk", "midnight" to "mitternacht",
        "leaves" to "hochzeit", "balloons" to "geburtstag"
    ).entries.associate { (old, new) -> "$FILE_PREFIX$old.png" to designId(new) }

    val ids: Set<String> get() = SUCCESSORS.keys

    fun current(id: String): String = SUCCESSORS[id] ?: id
}

/** Id of a frame that ships with the app, see `assets/frames/designs.json`. */
internal fun designId(name: String): String = "design_$name"

/**
 * Profiles that ship with the app, as plain data. The first one fits any event and equals the
 * default settings. Ids are persisted. "Random" takes the frames that suit the [Occasion].
 */
object BuiltInProfiles {
    const val PARTY_ID = "builtin_party"
    const val CHRISTMAS_ID = "builtin_christmas"
    const val NEW_YEAR_ID = "builtin_new_year"
    const val WEDDING_ID = "builtin_wedding"
    const val BIRTHDAY_ID = "builtin_birthday"

    fun all(today: LocalDate = EventDate.today(), locale: Locale = Locale.getDefault()): List<EventProfile> {
        val texts = EventTexts.of(locale)
        return listOf(
            profile(PARTY_ID, texts.party, EventSettings(frameText = defaultFrameText(today.year, locale))),
            profile(
                CHRISTMAS_ID, texts.christmas,
                EventSettings(
                    selectedFrameId = "random",
                    frameText = texts.christmas.title(today.year),
                    photoLook = PhotoLook.WARM_GOLD,
                    collageStyle = CollageStyle.FOREST,
                    occasion = Occasion.CHRISTMAS
                )
            ),
            profile(
                NEW_YEAR_ID, texts.newYear,
                EventSettings(
                    selectedFrameId = "random",
                    frameText = texts.newYear.title(comingYear(today)),
                    collageStyle = CollageStyle.FESTIVE,
                    occasion = Occasion.NEW_YEAR
                )
            ),
            profile(
                WEDDING_ID, texts.wedding,
                EventSettings(
                    selectedFrameId = designId("hochzeit"),
                    frameText = texts.wedding.title(today.year),
                    photoLook = PhotoLook.SOFT_GLOW,
                    occasion = Occasion.WEDDING
                )
            ),
            profile(
                BIRTHDAY_ID, texts.birthday,
                EventSettings(
                    selectedFrameId = designId("geburtstag"),
                    frameText = texts.birthday.greeting,
                    collageStyle = CollageStyle.FESTIVE,
                    occasion = Occasion.BIRTHDAY
                )
            )
        )
    }

    private fun profile(id: String, texts: EventTexts.Event, settings: EventSettings) = EventProfile(id, texts.name, settings, builtIn = true)

    /** The year a New Year's party welcomes: set up in December for the next one, after midnight it is the current one. */
    internal fun comingYear(today: LocalDate): Int = if (today.monthValue >= 7) today.year + 1 else today.year
}

@Serializable
data class EventProfilesState(
    val custom: List<EventProfile> = emptyList(),
    val activeId: String? = BuiltInProfiles.PARTY_ID,
    /**
     * Unsaved changes of the profiles that are not active, by profile id: switching to another
     * event and back must not lose them. Those of the active profile are the current settings.
     */
    val edited: Map<String, EventSettings> = emptyMap(),
    /** Of versions 1.9 to 1.13; still written for them. */
    val hasFrameMixes: Boolean = true
) {
    val all: List<EventProfile> get() = BuiltInProfiles.all() + custom
    val active: EventProfile? get() = all.firstOrNull { it.id == activeId }

    fun withCurrentFrames() = copy(
        custom = custom.map { it.copy(settings = it.settings.withCurrentFrames()) },
        edited = edited.mapValues { (_, s) -> s.withCurrentFrames() }
    )

    /** Titles of the app in unsaved changes follow the calendar; otherwise every event would count as changed from January on. */
    fun withCurrentYear() = copy(
        edited = edited.mapValues { (id, s) -> if (custom.any { it.id == id }) s else s.copy(frameText = EventTexts.renewed(s.frameText)) }
    )

    /** [profile] as the booth would run it, unsaved changes included; [current]: the settings in use. */
    fun settingsOf(profile: EventProfile, current: EventSettings): EventSettings =
        if (profile.id == activeId) current else edited[profile.id] ?: profile.settings

    fun isModified(profile: EventProfile, current: EventSettings): Boolean =
        !settingsOf(profile, current).sameAs(profile.settings)

    /** Makes [id] active and keeps what was changed in the profile left behind. */
    fun switchTo(id: String, current: EventSettings): EventProfilesState {
        val left = active ?: return copy(activeId = id, edited = edited - id)
        val kept = if (isModified(left, current)) edited + (left.id to current) else edited - left.id
        return copy(activeId = id, edited = kept - id)
    }
}

/** [incomplete]: some profiles could not be read; the original is kept as a backup. */
data class LoadedProfiles(val state: EventProfilesState, val incomplete: Boolean = false)

interface EventProfileRepository {
    /** Throws if the stored profiles cannot be read right now: saving would then replace them. */
    suspend fun load(): LoadedProfiles
    suspend fun save(state: EventProfilesState)
}

class InMemoryEventProfiles(private var state: EventProfilesState = EventProfilesState()) : EventProfileRepository {
    override suspend fun load() = LoadedProfiles(state)
    override suspend fun save(state: EventProfilesState) {
        this.state = state
    }
}

class EventProfileStore(private val context: Context) : EventProfileRepository {
    override suspend fun load(): LoadedProfiles {
        val raw = context.optiboothDataStore.data.first()[KEY] ?: return LoadedProfiles(EventProfilesState())
        val loaded = decode(raw)
        // Before anything can overwrite the original; a failure counts as unreadable.
        if (loaded.incomplete) context.optiboothDataStore.edit { it[KEY_BACKUP] = raw }
        return loaded
    }

    override suspend fun save(state: EventProfilesState) {
        val encoded = SettingsStore.json.encodeToString(state)
        context.optiboothDataStore.edit { it[KEY] = encoded }
    }

    internal companion object {
        private val KEY = stringPreferencesKey("event_profiles_json")
        /** Original of profiles that could only be read in part. */
        private val KEY_BACKUP = stringPreferencesKey("event_profiles_json_unreadable_backup")

        /** One damaged profile must not take the others with it. */
        fun decode(raw: String): LoadedProfiles {
            val json = SettingsStore.json
            runCatching { json.decodeFromString<EventProfilesState>(raw) }.onSuccess { return LoadedProfiles(it.withCurrentFrames()) }
            val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return LoadedProfiles(EventProfilesState(), incomplete = true)
            val custom = (root["custom"] as? JsonArray).orEmpty()
                .mapNotNull { runCatching { json.decodeFromJsonElement<EventProfile>(it) }.getOrNull() }
            val edited = (root["edited"] as? JsonObject).orEmpty()
                .mapNotNull { (id, s) -> runCatching { id to json.decodeFromJsonElement<EventSettings>(s) }.getOrNull() }.toMap()
            val activeId = (root["activeId"] as? JsonPrimitive)?.contentOrNull
            val hasFrameMixes = (root["hasFrameMixes"] as? JsonPrimitive)?.contentOrNull == "true"
            return LoadedProfiles(EventProfilesState(custom, activeId, edited, hasFrameMixes).withCurrentFrames(), incomplete = true)
        }
    }
}

/** One user frame inside a profile archive. */
class ArchiveFrame(val id: String, val label: String, val extension: String, val bytes: ByteArray)

/**
 * Portable profile file (`.optibooth.zip`): `profile.json` plus the user frames it references
 * under `frames/`. Reading is defensive: unknown entries are ignored, sizes are bounded, and entry
 * names never become paths.
 */
object EventProfileArchive {
    const val MIME = "application/zip"
    const val FORMAT = 1
    private const val PROFILE_ENTRY = "profile.json"
    private const val FRAME_DIR = "frames/"
    const val MAX_ARCHIVE_BYTES = 60 * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 25 * 1024 * 1024
    private const val MAX_FRAMES = 40
    /** Room for `profile.json`. */
    private const val MAX_PROFILE_BYTES = 1024 * 1024

    @Serializable
    internal data class Manifest(
        val format: Int = FORMAT,
        val name: String,
        val settings: EventSettings,
        val frames: List<FrameRef> = emptyList()
    )

    @Serializable
    internal data class FrameRef(val id: String, val label: String, val file: String)

    class Parsed(val name: String, val settings: EventSettings, val frames: List<ArchiveFrame>)

    fun write(out: OutputStream, profile: EventProfile, frames: List<ArchiveFrame>) {
        // The limits of [read]: better no file than one that cannot be opened at the party.
        require(frames.size <= MAX_FRAMES) { "too many frames: ${frames.size}" }
        require(frames.sumOf { it.bytes.size.toLong() } < MAX_ARCHIVE_BYTES - MAX_PROFILE_BYTES) { "frames too large" }
        ZipOutputStream(out).use { zip ->
            val refs = frames.mapIndexed { i, f -> FrameRef(f.id, f.label, "${FRAME_DIR}frame_$i.${safeExt(f.extension)}") }
            val manifest = Manifest(name = profile.name, settings = profile.settings, frames = refs)
            zip.putNextEntry(ZipEntry(PROFILE_ENTRY))
            zip.write(SettingsStore.json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            frames.forEachIndexed { i, f ->
                zip.putNextEntry(ZipEntry(refs[i].file))
                zip.write(f.bytes)
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream): Parsed {
        var manifest: Manifest? = null
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name
                val wanted = name == PROFILE_ENTRY ||
                    (name.startsWith(FRAME_DIR) && name.count { it == '/' } == 1 && ".." !in name && files.size < MAX_FRAMES)
                if (!wanted) continue
                val bytes = readBounded(zip, MAX_ENTRY_BYTES)
                total += bytes.size
                require(total <= MAX_ARCHIVE_BYTES) { "archive too large" }
                if (name == PROFILE_ENTRY) {
                    manifest = SettingsStore.json.decodeFromString<Manifest>(bytes.toString(Charsets.UTF_8))
                } else {
                    files[name] = bytes
                }
            }
        }
        val m = requireNotNull(manifest) { "no profile.json" }
        require(m.format <= FORMAT) { "unsupported format ${m.format}" }
        val frames = m.frames.mapNotNull { ref ->
            val bytes = files[ref.file] ?: return@mapNotNull null
            ArchiveFrame(ref.id, ref.label.take(40), ref.file.substringAfterLast('.', "png"), bytes)
        }
        return Parsed(m.name.trim().take(MAX_NAME).ifBlank { "Import" }, m.settings, frames)
    }

    const val MAX_NAME = 40

    private fun safeExt(ext: String): String = if (ext.equals("svg", true)) "svg" else "png"

    private fun readBounded(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            require(out.size() + n <= max) { "entry too large" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

/** SAF document access for profile export/import (fake in JVM tests). */
interface DocumentIo {
    suspend fun write(uri: Uri, block: (OutputStream) -> Unit)
    suspend fun <T> read(uri: Uri, block: (InputStream) -> T): T
}

class ContentResolverDocumentIo(private val context: Context) : DocumentIo {
    override suspend fun write(uri: Uri, block: (OutputStream) -> Unit) {
        val out = requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "cannot open $uri" }
        out.use(block)
    }

    override suspend fun <T> read(uri: Uri, block: (InputStream) -> T): T {
        val input = requireNotNull(context.contentResolver.openInputStream(uri)) { "cannot open $uri" }
        return input.use(block)
    }
}

object NoDocumentIo : DocumentIo {
    override suspend fun write(uri: Uri, block: (OutputStream) -> Unit) = error("no document access")
    override suspend fun <T> read(uri: Uri, block: (InputStream) -> T): T = error("no document access")
}
