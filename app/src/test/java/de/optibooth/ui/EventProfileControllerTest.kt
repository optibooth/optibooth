package de.optibooth.ui

import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.settings.BuiltInProfiles
import de.optibooth.settings.EventProfile
import de.optibooth.settings.EventProfileRepository
import de.optibooth.settings.EventProfilesState
import de.optibooth.settings.EventSettings
import de.optibooth.settings.LoadedProfiles
import de.optibooth.settings.NoDocumentIo
import de.optibooth.settings.OptiboothSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class EventProfileControllerTest {

    private val own = EventProfile(id = "own", name = "Anna", settings = EventSettings(frameText = "Anna turns 30"))

    private inner class Store(var loadFailures: Int = 0, var failSaves: Boolean = false) : EventProfileRepository {
        var stored = EventProfilesState(custom = listOf(own), activeId = "own")
        override suspend fun load() = if (loadFailures-- > 0) throw IOException("read error") else LoadedProfiles(stored)
        override suspend fun save(state: EventProfilesState) {
            if (failSaves) throw IOException("disk full")
            stored = state
        }
    }

    private val banners = mutableListOf<Int>()
    private var settings = OptiboothSettings()
    private var offeredFrames = emptyList<FrameOption>()

    private fun TestScope.controller(store: Store): EventProfileController {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        }
        // Only the list is needed; the rest is for import and export.
        val frames = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(FrameOverlayStore::class.java)) { _, _, _ -> offeredFrames }
        return EventProfileController(
            store, frames as FrameOverlayStore, NoDocumentIo, backgroundScope, dispatchers, SubState.detached(EventProfilesState()),
            settings = { settings }, updateSettings = { settings = it(settings) }, onFramesChanged = {}, onEvent = {},
            onBanner = { text, _ -> banners += (text as UiText.Res).id }
        )
    }

    @Test
    fun unreadableProfilesAreNeverReplaced() = runTest {
        val store = Store(loadFailures = 99)
        val controller = controller(store)
        controller.load()
        advanceTimeBy(5_000)
        controller.apply(BuiltInProfiles.WEDDING_ID)
        advanceTimeBy(5_000)
        assertEquals("own profiles must survive a read error", listOf(own), store.stored.custom)
        assertEquals(listOf(R.string.banner_profiles_load_failed, R.string.banner_profiles_not_saved), banners)
    }

    @Test
    fun aPassingReadErrorIsRetried() = runTest {
        val store = Store(loadFailures = 2)
        val controller = controller(store)
        controller.load()
        advanceTimeBy(5_000)
        controller.apply(BuiltInProfiles.WEDDING_ID)
        advanceTimeBy(5_000)
        assertEquals(BuiltInProfiles.WEDDING_ID, store.stored.activeId)
        assertEquals(listOf(own), store.stored.custom)
    }

    @Test
    fun savedIsOnlySaidWhenItIsTrue() = runTest {
        val controller = controller(Store(failSaves = true))
        controller.load()
        advanceTimeBy(5_000)
        controller.saveCurrentAs("New")
        advanceTimeBy(5_000)
        assertEquals(listOf(R.string.banner_profiles_not_saved), banners)
    }

    @Test
    fun profilesOfOlderVersionsKeepTheFramesOfRandom() = runTest {
        val santa = "custom_bundled_santa.png"
        offeredFrames = listOf(FrameOption(santa, "Santa", null, inRandom = false), FrameOption("custom_1.png", "Own", null))
        val random = own.copy(settings = own.settings.copy(selectedFrameId = "random", collageFramePool = emptySet()))
        val store = Store(failSaves = true).apply { stored = EventProfilesState(custom = listOf(random), activeId = "own") }
        controller(store).load()
        advanceTimeBy(5_000)
        store.failSaves = false
        controller(store).load()
        advanceTimeBy(5_000)
        assertEquals("tried again after a failed save", setOf(santa, "custom_1.png"), store.stored.custom.single().settings.collageFramePool)

        store.stored = store.stored.copy(custom = listOf(random))
        controller(store).load()
        advanceTimeBy(5_000)
        assertEquals("only once: later an empty mix is meant that way", listOf(random), store.stored.custom)
    }
}
