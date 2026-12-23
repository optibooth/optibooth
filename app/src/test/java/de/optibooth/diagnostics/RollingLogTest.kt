package de.optibooth.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RollingLogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dir by lazy { File(tmp.root, "logs") }

    @Test
    fun entriesSurviveARestartInOrder() {
        RollingLog(dir).apply {
            write('I', "Optibooth", "CAM_SESSION_READY model=ILCE-7M4", null)
            write('W', "Optibooth", "LIVE_VIEW_STALL ms=405", IllegalStateException("slow"))
            flush()
        }
        val lines = RollingLog(dir).recent(100)
        assertTrue(lines[0], lines[0].matches(Regex("""\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} I Optibooth: CAM_SESSION_READY model=ILCE-7M4""")))
        assertTrue(lines[1].endsWith("W Optibooth: LIVE_VIEW_STALL ms=405"))
        assertTrue("the cause belongs to the entry", lines[2].contains("IllegalStateException: slow"))
        assertEquals(listOf(lines.last()), RollingLog(dir).recent(1))
    }

    @Test
    fun theLogStaysSmall() {
        val log = RollingLog(dir, maxBytes = 5_000)
        repeat(400) {
            log.write('I', "T", "entry $it ".padEnd(100, '.'), null)
            if (it % 50 == 0) log.flush() // slower than the disk
        }
        log.flush()
        val bytes = dir.listFiles()!!.sumOf { it.length() }
        assertTrue("a booth runs for days: $bytes bytes", bytes <= 2 * 5_200)
        assertTrue(log.recent(1).single().contains("entry 399"))
        assertTrue("the older file is read as well", log.recent(1_000).size > 5_000 / 130)
    }

    @Test
    fun accessTokensAreMasked() {
        val log = RollingLog(dir)
        log.write('W', "T", "GET /frames?token=abc123&x=1 failed, password=hunter2", null)
        assertTrue(log.recent(1).single().endsWith("GET /frames?token=***&x=1 failed, password=***"))
    }

    @Test
    fun clearingLeavesNothingBehind() {
        val log = RollingLog(dir)
        log.write('I', "T", "before", null)
        log.clear()
        assertTrue(log.recent(10).isEmpty())
        log.write('I', "T", "after", null)
        assertEquals(1, log.recent(10).size)
    }

    @Test
    fun allMessagesGoThroughTheAppLog() {
        val offenders = listOf("src/main/java", "src/debug/java").map(::File).flatMap { it.walkTopDown() }
            .filter { it.extension == "kt" && !it.invariantSeparatorsPath.endsWith("core/Log.kt") && it.readText().contains("android.util.Log") }
        assertFalse("sources not found", File("src/main/java").list().isNullOrEmpty())
        assertTrue("use de.optibooth.core.Log, or the operator's log misses these messages: $offenders", offenders.isEmpty())
    }
}
