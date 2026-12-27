package de.optibooth.settings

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
    val mosaicGrid: Int = MOSAIC_GRID_DEFAULT,
    val selectedFrameId: String = "none",
    val collageFramePool: Set<String> = emptySet(),
    val framesOnCollages: Boolean = true,
    val frameText: String = defaultFrameText(),
    val collageShowFooter: Boolean = true,
    val photoLook: PhotoLook = PhotoLook.NONE,
    val cameraLook: CameraLook? = null,
    val skinSmoothing: SkinSmoothing? = null,
    val smartCropEnabled: Boolean = true,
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
    val attractShowPhotos: Boolean = true
) {
    fun applyTo(s: OptiboothSettings): OptiboothSettings = s.copy(
        captureMode = captureMode,
        mosaicGrid = mosaicGrid.coerceIn(MOSAIC_GRID_MIN, MOSAIC_GRID_MAX),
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
        attractShowPhotos = attractShowPhotos
    )

    /** Frame ids this event depends on (user uploads only; "none"/"random" are always there). */
    fun referencedFrameIds(): Set<String> =
        (collageFramePool + selectedFrameId).filterTo(linkedSetOf()) { it.startsWith(CUSTOM_FRAME_PREFIX) }

    fun remapFrames(ids: Map<String, String>): EventSettings = copy(
        selectedFrameId = ids[selectedFrameId] ?: selectedFrameId.takeUnless { it.startsWith(CUSTOM_FRAME_PREFIX) } ?: "none",
        collageFramePool = collageFramePool.mapNotNullTo(linkedSetOf()) { id ->
            ids[id] ?: id.takeUnless { it.startsWith(CUSTOM_FRAME_PREFIX) }
        }
    )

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
            attractShowPhotos = s.attractShowPhotos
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
            "photoWallEnabled", "burstBoomerang"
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

/** Profiles that ship with the app. The first one fits any event and equals the default settings. */
object BuiltInProfiles {
    const val PARTY_ID = "builtin_party"
    const val CHRISTMAS_ID = "builtin_christmas"

    fun party(year: Int = java.time.Year.now().value, locale: Locale = Locale.getDefault()) = EventProfile(
        id = PARTY_ID,
        name = EventTexts.of(locale).partyName,
        builtIn = true,
        settings = EventSettings(frameText = defaultFrameText(year, locale))
    )

    /** Warm look, random frame per photo, the calendar year in the title. */
    fun christmas(year: Int = java.time.Year.now().value, locale: Locale = Locale.getDefault()) = EventProfile(
        id = CHRISTMAS_ID,
        name = EventTexts.of(locale).christmasName,
        builtIn = true,
        settings = EventSettings(
            captureMode = CaptureMode.SINGLE,
            selectedFrameId = "random",
            frameText = EventTexts.of(locale).christmasTitle(year),
            photoLook = PhotoLook.WARM_GOLD,
            attractModeEnabled = true
        )
    )

    fun all(): List<EventProfile> = listOf(party(), christmas())
}

@Serializable
data class EventProfilesState(
    val custom: List<EventProfile> = emptyList(),
    val activeId: String? = BuiltInProfiles.PARTY_ID
) {
    val all: List<EventProfile> get() = BuiltInProfiles.all() + custom
    val active: EventProfile? get() = all.firstOrNull { it.id == activeId }
}

interface EventProfileRepository {
    suspend fun load(): EventProfilesState
    suspend fun save(state: EventProfilesState)
}

class InMemoryEventProfiles(private var state: EventProfilesState = EventProfilesState()) : EventProfileRepository {
    override suspend fun load() = state
    override suspend fun save(state: EventProfilesState) {
        this.state = state
    }
}

class EventProfileStore(private val context: Context) : EventProfileRepository {
    override suspend fun load(): EventProfilesState {
        val raw = context.optiboothDataStore.data.first()[KEY] ?: return EventProfilesState()
        return runCatching { SettingsStore.json.decodeFromString<EventProfilesState>(raw) }.getOrDefault(EventProfilesState())
    }

    override suspend fun save(state: EventProfilesState) {
        val encoded = SettingsStore.json.encodeToString(state)
        context.optiboothDataStore.edit { it[KEY] = encoded }
    }

    private companion object {
        val KEY = stringPreferencesKey("event_profiles_json")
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
