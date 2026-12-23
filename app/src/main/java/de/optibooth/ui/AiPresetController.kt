package de.optibooth.ui

import de.optibooth.settings.AiPreset
import de.optibooth.settings.SettingsRepository

import javax.inject.Inject

/**
 * Handles CRUD transformations and persistence for Gemini/NanoBanana AI presets.
 */
class AiPresetController @Inject constructor(
    private val settingsStore: SettingsRepository
) {
    suspend fun upsert(current: List<AiPreset>, preset: AiPreset): List<AiPreset> {
        val updated = current.toMutableList()
        val idx = updated.indexOfFirst { it.id == preset.id }
        if (idx >= 0) updated[idx] = preset else updated.add(preset)
        settingsStore.savePresets(updated)
        return updated
    }

    suspend fun delete(current: List<AiPreset>, presetId: String): List<AiPreset> {
        val updated = current.filterNot { it.id == presetId }
        settingsStore.savePresets(updated)
        return updated
    }

    suspend fun reset(): List<AiPreset> {
        val defaults = settingsStore.defaultPresets()
        settingsStore.savePresets(defaults)
        return defaults
    }
}
