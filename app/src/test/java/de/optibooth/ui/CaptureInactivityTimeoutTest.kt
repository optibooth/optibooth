package de.optibooth.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/** Real-time watchdog (wall clock by design), so these use short real delays. */
class CaptureInactivityTimeoutTest {

    @Test
    fun steadyProgressNeverTimesOut() = runBlocking {
        val events = flow {
            repeat(5) {
                delay(60)
                emit(it)
            }
        }.withInactivityTimeout(timeoutMs = 200, tickMs = 10) { false }.toList()

        assertEquals(listOf(0, 1, 2, 3, 4), events)
    }

    @Test
    fun wedgedCaptureIsAbortedAndUpstreamCancelled() = runBlocking {
        val upstreamCancelled = CompletableDeferred<Unit>()
        val wedged = flow<Int> {
            emit(1)
            try {
                awaitCancellation()
            } finally {
                upstreamCancelled.complete(Unit) // the repository releases captureBusy here
            }
        }
        val seen = mutableListOf<Int>()
        try {
            wedged.withInactivityTimeout(timeoutMs = 100, tickMs = 10) { false }.collect { seen += it }
            fail("expected timeout")
        } catch (_: CaptureTimeoutException) {
            // expected
        }
        assertEquals(listOf(1), seen)
        assertTrue(upstreamCancelled.isCompleted)
    }

    @Test
    fun pausedTimeDoesNotCount() = runBlocking {
        val paused = AtomicBoolean(true)
        val events = flow {
            delay(400) // guest paused the collage for a while
            paused.set(false)
            emit(1)
        }.withInactivityTimeout(timeoutMs = 150, tickMs = 10) { paused.get() }.toList()

        assertEquals(listOf(1), events)
    }
}
