package de.optibooth.ui

import de.optibooth.settings.ChristmasFrames
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import de.optibooth.settings.LoadedProfiles
import android.net.Uri
import de.optibooth.core.Log
import de.optibooth.R
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.ArchiveFrame
import de.optibooth.settings.DocumentIo
import de.optibooth.settings.EventProfile
import de.optibooth.settings.EventProfileArchive
import de.optibooth.settings.EventProfileRepository
import de.optibooth.settings.EventProfilesState
import de.optibooth.settings.EventSettings
import de.optibooth.settings.OptiboothSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Event profiles: named snapshots of the event part of the settings ([EventSettings]). Applying a
 * profile rewrites only those fields and keeps unsaved changes of the one left; export/import
 * carries the user frames it references.
 */
internal class EventProfileController(
    private val store: EventProfileRepository,
    private val frames: FrameOverlayStore,
    private val documents: DocumentIo,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<EventProfilesState>,
    private val settings: () -> OptiboothSettings,
    private val updateSettings: (SettingsTransform) -> Unit,
    private val onFramesChanged: () -> Unit,
    private val onEvent: (OptiboothEvent) -> Unit,
    private val onBanner: (UiText, Boolean) -> Unit
) {
    private var pendingExportId: String? = null

    /** False until the stored profiles were read: saving before would replace them. */
    @Volatile
    private var canSave = false
    private val saveMutex = Mutex()

    /** [takeStyleOfEvent]: the settings are from a version without collage styles. */
    fun load(takeStyleOfEvent: Boolean = false) {
        scope.launch {
            val loaded = loadRetrying()
            if (loaded == null) {
                onBanner(UiText.Res(R.string.banner_profiles_load_failed), true)
                return@launch
            }
            // Not from this version yet: see [ChristmasFrames]. Repeated until it was saved.
            val kept = if (loaded.state.hasFrameMixes) loaded.state else withFramesOfRandom(loaded.state)
            state.update { kept }
            canSave = true
            if (takeStyleOfEvent) kept.active?.takeIf { it.builtIn }?.settings?.let { event ->
                updateSettings { it.copy(collageStyle = event.collageStyle, occasion = event.occasion) }
            }
            if (kept.custom != loaded.state.custom || kept.edited != loaded.state.edited) persist(kept)
            if (loaded.incomplete) onBanner(UiText.Res(R.string.banner_profiles_incomplete), true)
        }
    }

    private suspend fun withFramesOfRandom(stored: EventProfilesState): EventProfilesState {
        val former = CaptureSessionController.formerRandomFrames(withContext(dispatchers.io) { frames.listFrames() })
        fun EventSettings.filled() = copy(collageFramePool = ChristmasFrames.mixFor(selectedFrameId, collageFramePool, former))
        return stored.copy(
            custom = stored.custom.map { it.copy(settings = it.settings.filled()) },
            edited = stored.edited.mapValues { (_, s) -> s.filled() },
            hasFrameMixes = true
        )
    }

    /** A read error may pass; null once the retries are used up. */
    private suspend fun loadRetrying(): LoadedProfiles? {
        repeat(LOAD_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(LOAD_RETRY_MS)
            try {
                return store.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "PROFILE_LOAD_FAIL attempt=$attempt", e)
            }
        }
        return null
    }

    fun apply(id: String) {
        val before = state.value
        if (id == before.activeId) return
        val profile = before.all.firstOrNull { it.id == id } ?: return
        val current = EventSettings.of(settings())
        val left = before.active?.takeIf { before.isModified(it, current) }
        val next = before.settingsOf(profile, current)
        updateSettings { next.applyTo(it) }
        persist(
            before.switchTo(id, current),
            if (left != null) UiText.Res(R.string.banner_profile_applied_kept, profile.name, left.name)
            else UiText.Res(R.string.banner_profile_applied, profile.name)
        )
    }

    /** Back to the saved state of a profile. */
    fun discardChanges(id: String) {
        val profile = state.value.all.firstOrNull { it.id == id } ?: return
        if (id == state.value.activeId) updateSettings { profile.settings.applyTo(it) }
        persist(state.value.copy(edited = state.value.edited - id), UiText.Res(R.string.banner_profile_discarded, profile.name))
    }

    fun saveCurrentAs(name: String) {
        val clean = name.trim().take(EventProfileArchive.MAX_NAME)
        if (clean.isEmpty()) return
        val profile = EventProfile(name = uniqueName(clean), settings = EventSettings.of(settings()))
        persist(
            state.value.copy(custom = state.value.custom + profile, activeId = profile.id),
            UiText.Res(R.string.banner_profile_saved, profile.name)
        )
    }

    /** Writes the current settings into the active (user) profile. */
    fun updateActive() {
        val active = state.value.active ?: return
        if (active.builtIn) return
        val updated = active.copy(settings = EventSettings.of(settings()))
        persist(
            state.value.copy(custom = state.value.custom.map { if (it.id == active.id) updated else it }),
            UiText.Res(R.string.banner_profile_updated, active.name)
        )
    }

    fun rename(id: String, name: String) {
        val clean = name.trim().take(EventProfileArchive.MAX_NAME)
        if (clean.isEmpty()) return
        persist(state.value.copy(custom = state.value.custom.map { if (it.id == id) it.copy(name = clean) else it }))
    }

    fun delete(id: String) {
        val s = state.value
        persist(s.copy(custom = s.custom.filterNot { it.id == id }, activeId = s.activeId.takeUnless { it == id }, edited = s.edited - id))
    }

    fun requestExport(id: String) {
        val profile = state.value.all.firstOrNull { it.id == id } ?: return
        pendingExportId = id
        onEvent(OptiboothEvent.CreateProfileDocument(fileNameFor(profile.name)))
    }

    fun exportTo(uri: Uri) {
        val id = pendingExportId ?: return
        pendingExportId = null
        // as listed, unsaved changes included
        val profile = state.value.all.firstOrNull { it.id == id }
            ?.let { it.copy(settings = state.value.settingsOf(it, EventSettings.of(settings()))) } ?: return
        scope.launch {
            val ok = runCatching {
                withContext(dispatchers.io) {
                    val wanted = profile.settings.referencedFrameIds()
                    val archived = frames.listFrames()
                        .filter { it.id in wanted && it.file?.isFile == true }
                        .map { ArchiveFrame(it.id, it.label, it.file!!.extension, it.file.readBytes()) }
                    documents.write(uri) { out -> EventProfileArchive.write(out, profile, archived) }
                }
            }.onFailure { Log.w(TAG, "PROFILE_EXPORT_FAIL", it) }.isSuccess
            onBanner(
                if (ok) UiText.Res(R.string.banner_profile_exported, profile.name) else UiText.Res(R.string.banner_profile_export_failed),
                !ok
            )
        }
    }

    fun requestImport() = onEvent(OptiboothEvent.OpenProfileDocument)

    fun importFrom(uri: Uri) {
        scope.launch {
            val imported = runCatching {
                withContext(dispatchers.io) {
                    val parsed = documents.read(uri) { EventProfileArchive.read(it) }
                    val ids = HashMap<String, String>()
                    // Frames already on this tablet (e.g. re-importing an own export) are reused, not duplicated.
                    val existing = frames.listFrames()
                        .mapNotNull { opt -> opt.file?.takeIf { it.isFile }?.let { sha256(it.readBytes()) to opt.id } }
                        .toMap()
                    for (f in parsed.frames) {
                        val known = existing[sha256(f.bytes)]
                        val id = known ?: frames.importCustomOverlayBytes(f.bytes, f.label)?.id
                        if (id != null) ids[f.id] = id
                    }
                    EventProfile(name = uniqueName(parsed.name), settings = parsed.settings.remapFrames(ids))
                }
            }.onFailure { Log.w(TAG, "PROFILE_IMPORT_FAIL", it) }.getOrNull()
            if (imported == null) {
                onBanner(UiText.Res(R.string.banner_profile_import_failed), true)
                return@launch
            }
            onFramesChanged()
            persist(state.value.copy(custom = state.value.custom + imported))
            apply(imported.id)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun uniqueName(base: String): String {
        val taken = state.value.all.map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in taken) return base
        var n = 2
        while ("$base ($n)".lowercase() in taken) n++
        return "$base ($n)"
    }

    /** [done] is only announced once it is true. */
    private fun persist(next: EventProfilesState, done: UiText? = null) {
        state.update { next }
        scope.launch {
            val saved = canSave && saveMutex.withLock {
                try {
                    store.save(state.value) // the latest: an older save must not finish last
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "PROFILE_SAVE_FAIL", e)
                    false
                }
            }
            if (!saved) onBanner(UiText.Res(R.string.banner_profiles_not_saved), true) else done?.let { onBanner(it, false) }
        }
    }

    companion object {
        private const val TAG = "EventProfiles"
        private const val LOAD_ATTEMPTS = 3
        private const val LOAD_RETRY_MS = 300L

        internal fun fileNameFor(name: String): String {
            val slug = name.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
                .replace(Regex("-+"), "-").trim('-').ifEmpty { "profile" }
            return "$slug.optibooth.zip"
        }
    }
}
