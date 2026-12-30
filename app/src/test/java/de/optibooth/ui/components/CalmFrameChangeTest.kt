package de.optibooth.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.MonotonicFrameClock
import de.optibooth.render.frame.FramePlan
import de.optibooth.render.frame.FrameWindow
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OptiboothSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CalmFrameChangeTest {

    /** Frames whose drawing is finished when the test says so. */
    private class SlowFrames : LiveFrames {
        val drawn = mutableMapOf<String, CompletableDeferred<Bitmap?>>()
        val sizes = mutableListOf<Pair<Int, Int>>()

        override suspend fun plan(frameId: String, photoAspect: Float, text: String) =
            if (frameId == "upload") FramePlan.over(photoAspect) else FramePlan(1.5f, FrameWindow(0.1f, 0.1f, 0.9f, 0.7f))

        override suspend fun overlay(frameId: String, width: Int, height: Int, text: String): Bitmap? {
            sizes += width to height
            return drawn.getOrPut(frameId) { CompletableDeferred() }.await()
        }
    }

    private fun request(id: String, aspect: Float = 1.5f, single: Boolean = true) = FrameRequest(id, aspect, "Anna & Ben", 0, single)
    private val size: (FramePicture) -> Pair<Float, Float> = { 3000f to 3000f / it.plan.aspect }

    @Test
    fun theOldFrameStaysUntilTheNextIsComplete() = runTest {
        val frames = SlowFrames()
        val state = FramePictureState()
        launch { state.show(frames, request("a"), size) }
        runCurrent()
        assertNull("the opening must not come before the frame", state.current)
        frames.drawn.getValue("a").complete(null)
        runCurrent()
        val first = state.current
        assertEquals("a", first?.request?.frameId)

        launch { state.show(frames, request("b"), size) }
        runCurrent()
        assertSame("the live image jumps if the old frame goes before the next one is drawn", first, state.current)
        frames.drawn.getValue("b").complete(null)
        runCurrent()
        assertEquals("b", state.current?.request?.frameId)
        assertEquals("every frame is drawn once, in its final size", listOf(1600 to 1067, 1600 to 1067), frames.sizes)

        state.show(frames, null, size)
        assertNull("without a frame there is nothing to wait for", state.current)
    }

    @Test
    fun onlyAnAdaptingFrameInACollageLiesOnTheLiveImage() {
        fun whole(plan: FramePlan, single: Boolean) = FramePicture(request("x", 1f, single), plan, null).whole
        assertEquals(true, whole(FramePlan.over(1f), single = true))
        assertEquals(true, whole(FramePlan(1f, FrameWindow(0.1f, 0.1f, 0.9f, 0.7f)), single = false))
        assertEquals(false, whole(FramePlan.over(1f), single = false))
    }

    @Test
    fun theTitleOfACollageIsNotRepeatedOnItsPhotos() {
        val s = OptiboothSettings(captureMode = CaptureMode.STORY_3, frameText = "Anna & Ben", collageShowFooter = true)
        assertEquals("", s.textOnFrame("design_party"))
        assertEquals("the live frame must follow the switch", "Anna & Ben", s.copy(collageShowFooter = false).textOnFrame("design_party"))
        assertEquals("Anna & Ben", s.copy(captureMode = CaptureMode.SINGLE).textOnFrame("design_party"))
        assertEquals("Anna & Ben", s.textOnFrame("custom_own.svg"))
    }

    @Test
    fun aDissolveNeverGetsDarkerOrBrighter() = runTest {
        val dissolve = Dissolve("a")
        val seen = mutableListOf<Map<String, Float>>()
        fun look() = buildMap { dissolve.each { value, alpha, _ -> put(value, alpha) } }.also { seen += it }
        var now = 0L
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                yield()
                look()
                now += 16_000_000
                return onFrame(now)
            }
        }
        withContext(clock) { dissolve.to("b") }
        assertEquals(mapOf("b" to 1f), look())
        seen.forEach { assertEquals("the shares must add up to one, else the picture flickers: $it", 1f, it.values.sum(), 0.001f) }
        assertEquals("both are seen on the way", true, seen.any { (it["a"] ?: 0f) > 0.2f && (it["b"] ?: 0f) > 0.2f })
    }
}
