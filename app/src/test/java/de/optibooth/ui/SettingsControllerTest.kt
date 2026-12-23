package de.optibooth.ui

import de.optibooth.core.DispatcherProvider
import de.optibooth.kiosk.PinThrottle
import de.optibooth.settings.AiPreset
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsControllerTest {

    private class Store(private var failures: Int) : SettingsRepository {
        var stored = OptiboothSettings(adminPinHash = "hash", frameText = "Party")
        override val settingsFlow = emptyFlow<OptiboothSettings>()
        override val presetsFlow = emptyFlow<List<AiPreset>>()
        override suspend fun load(): OptiboothSettings = if (failures-- > 0) throw IOException("read error") else stored
        override suspend fun save(settings: OptiboothSettings) { stored = settings }
        override fun defaultPresets() = emptyList<AiPreset>()
        override suspend fun loadPresets() = emptyList<AiPreset>()
        override suspend fun savePresets(presets: List<AiPreset>) = Unit
        override suspend fun loadLastConnectedCamera(): String? = null
        override suspend fun saveLastConnectedCamera(providerId: String) = Unit
        override suspend fun loadPinThrottle() = PinThrottle()
        override suspend fun savePinThrottle(throttle: PinThrottle) = Unit
    }

    private fun TestScope.controller(store: Store): SettingsController {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        return SettingsController(store, backgroundScope, dispatchers, SubState.detached(OptiboothSettings()), { _, _ -> })
    }

    @Test
    fun aPassingReadErrorKeepsTheOperatorsSettings() = runTest {
        assertEquals("hash", controller(Store(failures = 2)).load().adminPinHash)
    }

    @Test
    fun unreadableSettingsAreNeverReplacedByDefaults() = runTest {
        val store = Store(failures = 99)
        val controller = controller(store)
        controller.load()
        controller.mutate { it.copy(frameText = "changed") }
        advanceTimeBy(5_000)
        controller.flushDetached()
        advanceTimeBy(5_000)
        assertEquals("the stored PIN and event must survive the session", "hash" to "Party", store.stored.adminPinHash to store.stored.frameText)
    }
}
