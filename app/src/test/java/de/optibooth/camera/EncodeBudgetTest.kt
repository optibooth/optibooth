package de.optibooth.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EncodeBudgetTest {

    private var now = 0L
    private fun budget(timeoutMs: Long, checkpoint: () -> Unit = {}) = EncodeBudget(timeoutMs, checkpoint) { now }

    @Test
    fun passesWithinTheDeadline() {
        val b = budget(1_000)
        now += 999_000_000
        b.check()
    }

    @Test
    fun wedgedEncoderHitsTheDeadline() {
        val b = budget(1_000)
        now += 1_000_000_001
        try {
            b.check()
            fail("expected timeout")
        } catch (e: EncodeTimeoutException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test
    fun cancelledCaptureStopsTheEncoderAtTheNextStep() {
        val job = Job()
        val b = budget(60_000) { job.ensureActive() }
        b.check()
        job.cancel()
        try {
            b.check()
            fail("expected cancellation")
        } catch (_: CancellationException) {
            // the capture coroutine is gone: never finish (and publish) its clip
        }
    }
}
