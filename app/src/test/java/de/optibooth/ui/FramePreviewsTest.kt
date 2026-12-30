package de.optibooth.ui

import de.optibooth.core.DispatcherProvider
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.EventDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate

/** Previews of templates and frames show what will be printed: today's date, the latest layout. */
@OptIn(ExperimentalCoroutinesApi::class)
class FramePreviewsTest {
    private val calls = mutableListOf<String>()
    private val editor = SubState.detached<FrameEditorUiState?>(null)

    @After
    fun tearDown() {
        EventDate.today = LocalDate::now
    }

    private fun TestScope.coordinator(): FramePreviewCoordinator {
        val d = StandardTestDispatcher(testScheduler)
        val store = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(FramePreviewStore::class.java)) { _, method, args ->
            calls += method.name
            when (method.name) {
                "buildCollageBase" -> CollagePreviewResult(null, 100, 100, emptyList())
                "loadAdaptiveFrame", "redetectAdaptiveFrame" -> AdaptiveFrame(sourceW = 30, sourceH = 20, parts = emptyList(), sourceKey = args!![0] as String)
                else -> null
            }
        } as FramePreviewStore
        return FramePreviewCoordinator(store, object : DispatcherProvider {
            override val main = d
            override val mainImmediate = d
            override val io = d
            override val default = d
        })
    }

    @Test
    fun aTemplateOnShowIsDrawnAgainAfterMidnight() = runTest {
        val previews = coordinator()
        EventDate.today = { LocalDate.of(2026, 12, 31) }
        repeat(2) { previews.loadTemplateStage(CaptureMode.POLAROID_FAN_3, CollageLook(), "Party") }
        assertEquals("cached", 1, calls.count { it == "buildCollageBase" })
        EventDate.today = { LocalDate.of(2027, 1, 1) }
        previews.loadTemplateStage(CaptureMode.POLAROID_FAN_3, CollageLook(), "Party")
        assertEquals("it prints the day", 2, calls.count { it == "buildCollageBase" })
    }

    @Test
    fun whatIsFoundInOneFrameDoesNotEndUpInAnother() = runTest {
        val changed = mutableListOf<List<String>>()
        val controller = FrameEditorController(coordinator(), backgroundScope, editor, { "" }, { it }, { changed += calls.toList() }, { _, _ -> })
        controller.open("custom_a.png")
        runCurrent()
        controller.redetect()
        controller.close()
        controller.open("custom_b.png")
        runCurrent()
        assertEquals("custom_b.png", editor.value?.frameId)
        assertEquals("custom_b.png", editor.value?.frame?.sourceKey)
        assertEquals("the live image loads the frame as soon as it hears of the change", true, "redetectAdaptiveFrame" in changed.single())
    }
}
