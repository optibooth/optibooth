package de.optibooth.ui

import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertFalse
import de.optibooth.settings.BoothStyle
import de.optibooth.settings.EventDate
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
    fun anUntouchedEventIsNotChangedInTheNewYear() = runTest {
        val year = EventDate.today().year
        settings = OptiboothSettings(frameText = "Our party ${year - 1}")
        val store = Store().apply { stored = EventProfilesState() }
        controller(store).load()
        runCurrent()
        assertEquals("Our party $year", settings.frameText)

        settings = OptiboothSettings(frameText = "Our party ${year - 1}")
        controller(Store()).load()
        runCurrent()
        assertEquals("an event saved by the operator keeps its title", "Our party ${year - 1}", settings.frameText)
    }

    @Test
    fun anEventAppliedAfterTheSettingsClosedIsWhatTheBoothStartsWith() = runTest {
        settings = OptiboothSettings(guestResetSec = 30).let { it.copy(operatorStyle = BoothStyle.of(it)) }
        val controller = controller(Store())
        controller.load()
        runCurrent()
        controller.apply(BuiltInProfiles.CHRISTMAS_ID)
        assertEquals("the idle booth would go back to the look of the old event", BoothStyle.of(settings), settings.operatorStyle)
        assertFalse(settings.hasGuestStyle)
    }
}
