package de.optibooth.ui

import de.optibooth.core.Log
import de.optibooth.core.DispatcherProvider
import de.optibooth.kiosk.PinThrottle
import de.optibooth.settings.AiPreset
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** A settings change, applied to the latest state (never to a stale copy held by the UI). */
typealias SettingsTransform = (OptiboothSettings) -> OptiboothSettings

/**
 * The only writer of [OptiboothSettings]: loads them once, applies [mutate] transforms to the
 * screen state and persists through ONE conflated, debounced save loop, so per-keystroke edits,
 * profile applies and server callbacks can never overwrite each other with stale snapshots.
 */
internal class SettingsController(
    private val store: SettingsRepository,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<OptiboothSettings>,
    /** Side effects of a change (camera, sharing, frames); runs synchronously after the state update. */
    private val onChanged: (prev: OptiboothSettings, next: OptiboothSettings) -> Unit,
    private val saveDebounceMs: Long = SAVE_DEBOUNCE_MS
) {
    val value: OptiboothSettings get() = state.value

    @Volatile
    var isLoaded: Boolean = false
        private set

    /** The stored settings could not be read: saving would replace them (PIN included) with defaults. */
    @Volatile
    private var saveBlocked = false
    private val loadedSignal = CompletableDeferred<Unit>()

    /** Suspends until [load] finished (decisions that depend on persisted settings, e.g. kiosk). */
    suspend fun awaitLoaded() = loadedSignal.await()

    /** Bumped on every effective change; the save loop persists the state current at that point. */
    private val revision = MutableStateFlow(0L)
    @Volatile
    private var savedRevision = 0L

    /** Camera that last reached Ready; written by its own loop, never by the settings save. */
    private val lastConnectedCamera = MutableStateFlow<String?>(null)
    @Volatile
    private var lastConnectedLoaded = false
    @Volatile
    private var persistedLastCamera: String? = null

    init {
        scope.launch {
            lastConnectedCamera
                .filter { lastConnectedLoaded && it != null }
                .distinctUntilChanged()
                .collect { id ->
                    if (id == persistedLastCamera) return@collect
                    runCatching { store.saveLastConnectedCamera(id!!) }
                        .onSuccess { persistedLastCamera = id }
                        .onFailure { Log.w(TAG, "LAST_CAMERA_SAVE_FAIL", it) }
                }
        }
        scope.launch {
            @OptIn(FlowPreview::class)
            revision
                .filter { isLoaded }
                .debounce(saveDebounceMs)
                .collect { rev -> if (rev > savedRevision) persist(rev) }
        }
    }

    /** Reads the persisted settings into the screen state; no change callbacks fire for the load. */
    suspend fun load(): OptiboothSettings {
        val loaded = loadRetrying() ?: OptiboothSettings().also { saveBlocked = true }
        state.update { loaded }
        savedRevision = revision.value
        isLoaded = true
        loadedSignal.complete(Unit)
        return loaded
    }

    /** A read error may pass; null once the retries are used up. */
    private suspend fun loadRetrying(): OptiboothSettings? {
        repeat(LOAD_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(LOAD_RETRY_MS)
            try {
                return store.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "SETTINGS_LOAD_FAIL attempt=$attempt", e)
            }
        }
        return null
    }

    suspend fun loadLastConnectedCamera(): String? {
        val id = runCatching { store.loadLastConnectedCamera() }.getOrNull()
        persistedLastCamera = id
        lastConnectedCamera.value = id
        lastConnectedLoaded = true
        return id
    }

    /** The active camera reached Ready: it becomes the "last connected" one for the next start. */
    fun rememberConnectedCamera(providerId: String) {
        if (lastConnectedLoaded) lastConnectedCamera.value = providerId
    }

    /** Fails closed: an unreadable throttle counts as one step into the backoff, never as reset. */
    suspend fun loadPinThrottle(): PinThrottle =
        runCatching { store.loadPinThrottle() }
            .onFailure { Log.w(TAG, "PIN_THROTTLE_LOAD_FAIL", it) }
            .getOrDefault(PinThrottle(failures = PinThrottle.FREE_ATTEMPTS))

    suspend fun savePinThrottle(throttle: PinThrottle) {
        runCatching { store.savePinThrottle(throttle) }.onFailure { Log.w(TAG, "PIN_THROTTLE_SAVE_FAIL", it) }
    }

    suspend fun loadPresets(): List<AiPreset> =
        runCatching { store.loadPresets() }.getOrElse { store.defaultPresets() }

    /** Applies [transform] to the current settings; no-op when nothing changes. */
    fun mutate(transform: SettingsTransform) {
        val prev = state.value
        val next = transform(prev)
        if (next == prev) return
        state.update { next }
        revision.value = revision.value + 1
        onChanged(prev, next)
    }

    /**
     * [kotlinx.coroutines.flow.debounce] dies with the ViewModel scope: a change made within the
     * debounce window is written on a scope that outlives it (the store is a process singleton).
     */
    fun flushDetached() {
        if (!isLoaded || saveBlocked || revision.value <= savedRevision) return
        val pending = state.value
        CoroutineScope(SupervisorJob() + dispatchers.io).launch {
            runCatching { store.save(pending) }.onFailure { Log.w(TAG, "SETTINGS_SAVE_FAIL", it) }
        }
    }

    private suspend fun persist(rev: Long) {
        if (saveBlocked) return
        runCatching { store.save(state.value) }
            .onSuccess { savedRevision = rev }
            .onFailure { Log.w(TAG, "SETTINGS_SAVE_FAIL", it) }
    }

    companion object {
        private const val TAG = "SettingsController"
        const val SAVE_DEBOUNCE_MS = 400L
        private const val LOAD_ATTEMPTS = 3
        private const val LOAD_RETRY_MS = 300L
    }
}
