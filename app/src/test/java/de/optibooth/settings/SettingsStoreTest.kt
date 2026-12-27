package de.optibooth.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun promptsOfTheRemovedAiEffectAreDeletedAndSettingsStay() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(folder.root, "test.preferences_pb")
        }
        val store = SettingsStore(dataStore)
        store.save(OptiboothSettings(frameText = "Party"))
        val prompts = stringPreferencesKey("ai_presets_json")
        dataStore.edit { it[prompts] = """[{"id":"1","name":"Own","prompt":"Own prompt"}]""" }

        assertEquals("Party", store.load().frameText)

        assertNull(
            "SettingsStore.load() must delete the prompts an older version stored under ai_presets_json",
            dataStore.data.first()[prompts]
        )
        assertEquals("Party", store.load().frameText)
    }
}
