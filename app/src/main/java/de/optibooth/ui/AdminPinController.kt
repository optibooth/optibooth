package de.optibooth.ui

import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.kiosk.AdminPin
import de.optibooth.kiosk.PinThrottle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Operator PIN in front of the settings and of [OptiboothViewModel.operatorOnly] actions: prompt state, PBKDF2 verify/hash off the main thread,
 * persisted exponential backoff after wrong attempts, and upgrade of legacy hashes on unlock.
 */
internal class AdminPinController(
    private val settings: SettingsController,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<PinPromptState?>,
    private val onBanner: (UiText, Boolean) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private var throttle: PinThrottle? = null

    /** What the open prompt was asked for; runs once, after the right PIN. */
    private var pending: (() -> Unit)? = null

    private suspend fun throttle(): PinThrottle = throttle ?: settings.loadPinThrottle().also { throttle = it }

    /** Runs [action] right away without a PIN; once one is set, guests get the PIN prompt instead. */
    fun request(action: () -> Unit) {
        if (settings.value.adminPinHash == null) {
            action()
            return
        }
        pending = action
        state.update { PinPromptState() }
        scope.launch {
            val t = mutex.withLock { throttle() }
            val now = clock()
            if (t.isLocked(now)) state.update { it?.copy(lockedUntilMs = now + t.remainingMs(now)) }
        }
    }

    fun dismiss() {
        pending = null
        state.update { null }
    }

    fun submit(pin: String) {
        val prompt = state.value ?: return
        if (prompt.verifying || !AdminPin.isValidFormat(pin)) return
        state.update { it?.copy(verifying = true) }
        scope.launch {
            mutex.withLock {
                val now = clock()
                val current = throttle()
                if (current.isLocked(now)) {
                    state.update { it?.copy(verifying = false, lockedUntilMs = now + current.remainingMs(now)) }
                    return@withLock
                }
                val stored = settings.value.adminPinHash
                val ok = withContext(dispatchers.default) { AdminPin.matches(pin, stored) }
                if (ok) {
                    if (current != PinThrottle()) save(PinThrottle())
                    // null if the prompt was dismissed while the PIN was being checked
                    val action = pending
                    dismiss()
                    action?.invoke()
                } else {
                    val next = current.afterFailure(clock())
                    save(next)
                    val after = clock()
                    state.update {
                        it?.copy(
                            wrongAttempts = it.wrongAttempts + 1,
                            verifying = false,
                            lockedUntilMs = if (next.isLocked(after)) after + next.remainingMs(after) else null
                        )
                    }
                }
            }
        }
    }

    /** null removes the PIN. PINs must satisfy [AdminPin.isValidFormat]. */
    fun setPin(pin: String?) {
        if (pin != null && !AdminPin.isValidFormat(pin)) return
        scope.launch {
            val hash = pin?.let { withContext(dispatchers.default) { AdminPin.hash(it) } }
            settings.mutate { it.copy(adminPinHash = hash) }
            mutex.withLock { save(PinThrottle()) }
            onBanner(
                UiText.Res(if (pin == null) R.string.banner_admin_pin_removed else R.string.banner_admin_pin_saved),
                false
            )
        }
    }

    private suspend fun save(next: PinThrottle) {
        throttle = next
        settings.savePinThrottle(next)
    }
}
