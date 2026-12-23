package de.optibooth.diagnostics

import de.optibooth.camera.LiveViewWatchdog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CrashLogTest {

    @Test
    fun writesReadableReportsAndKeepsOnlyTheNewest() {
        val dir = Files.createTempDirectory("crash").toFile()
        try {
            assertNull(CrashLog.latest(dir))
            for (i in 1..7) CrashLog.write(dir, "main", IllegalStateException("boom $i"), "1.2.0 (10200)", now = 1_000L * i)
            val latest = CrashLog.latest(dir)!!
            assertEquals(7_000L, latest.timeMillis)
            assertTrue(latest.summary, latest.summary.contains("IllegalStateException: boom 7"))
            assertTrue(latest.text.contains("Optibooth 1.2.0 (10200)"))
            assertEquals(5, dir.listFiles { f -> f.name.endsWith(".txt") }!!.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun watchdogOnlyFiresForARunningStream() {
        val stall = LiveViewWatchdog.STALL_MS
        assertTrue(LiveViewWatchdog.isStalled(stall, liveViewPaused = false, capturing = false, inBackground = false, hasLiveView = true))
        assertFalse(LiveViewWatchdog.isStalled(stall - 1, false, false, false, true))
        assertFalse("blackout/attract pause", LiveViewWatchdog.isStalled(stall * 5, true, false, false, true))
        assertFalse("never mid-shot", LiveViewWatchdog.isStalled(stall * 5, false, true, false, true))
        assertFalse(LiveViewWatchdog.isStalled(stall * 5, false, false, true, true))
        assertFalse(
            "a camera without live view never delivers frames: LIVE_VIEW_STALL would reconnect it every 12 s",
            LiveViewWatchdog.isStalled(stall * 5, liveViewPaused = false, capturing = false, inBackground = false, hasLiveView = false)
        )
    }
}
