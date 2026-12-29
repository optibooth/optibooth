package de.optibooth.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun onlyAFreshInstallStartsWithTheSetup() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(folder.root, "setup.preferences_pb") }
        val store = SettingsStore(dataStore)
        assertTrue("first start: SettingsStore.load() has to set setupPending", store.load().setupPending)
        assertTrue("closed half-way: it comes again", store.load().setupPending)

        dataStore.edit { it[stringPreferencesKey("settings_json")] = """{"frameText":"Party"}""" }
        assertFalse("settings of an older version have no such field: an update must not show the setup", store.load().setupPending)
    }
}
