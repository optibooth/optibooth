package de.optibooth.ui.powersave

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PowerSaveState { AWAKE, BLACKOUT }

class PowerSaverController(
    /** Not the time of day: that jumps when the tablet sets its clock. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val _state = MutableStateFlow(PowerSaveState.AWAKE)
    val state: StateFlow<PowerSaveState> = _state.asStateFlow()

    private var lastActivityAt: Long = clock()
    private var idleMs: Long = Long.MAX_VALUE
    private var enabled: Boolean = false
    private var held: Boolean = false

    val isBlackout: Boolean get() = _state.value == PowerSaveState.BLACKOUT
    val isEnabled: Boolean get() = enabled
    val isHeld: Boolean get() = held

    /**
     * Keeps the screen awake while the app is busy without touch input (countdown, capture,
     * processing, review, editors). Holding wakes a blackout immediately; releasing starts a
     * fresh idle window so the screen never goes dark right after a session ends.
     */
    fun setHold(hold: Boolean) {
        if (held == hold) return
        held = hold
        lastActivityAt = clock()
        if (hold && _state.value == PowerSaveState.BLACKOUT) {
            _state.value = PowerSaveState.AWAKE
        }
    }

    fun configure(enabled: Boolean, idleMs: Long) {
        this.enabled = enabled
        this.idleMs = idleMs.coerceAtLeast(MIN_IDLE_MS)
        lastActivityAt = clock()
        if (!enabled && _state.value != PowerSaveState.AWAKE) {
            _state.value = PowerSaveState.AWAKE
        }
    }

    fun onInteraction() {
        lastActivityAt = clock()
        if (_state.value == PowerSaveState.BLACKOUT) {
            _state.value = PowerSaveState.AWAKE
        }
    }

    fun tick() {
        if (!enabled || held || _state.value == PowerSaveState.BLACKOUT) return
        if (clock() - lastActivityAt >= idleMs) {
            _state.value = PowerSaveState.BLACKOUT
        }
    }

    fun forceBlackout() {
        if (!enabled || held) return
        _state.value = PowerSaveState.BLACKOUT
    }

    fun wake() {
        onInteraction()
    }

    fun remainingMs(): Long {
        if (!enabled || held) return Long.MAX_VALUE
        if (_state.value == PowerSaveState.BLACKOUT) return 0L
        return (idleMs - (clock() - lastActivityAt)).coerceAtLeast(0L)
    }

    companion object {
        const val MIN_IDLE_MS: Long = 1_000L
    }
}
