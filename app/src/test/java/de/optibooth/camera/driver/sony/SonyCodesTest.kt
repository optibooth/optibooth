package de.optibooth.camera.driver.sony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** SonyCodes.tsv is the reference for later features; it must stay readable and complete. */
class SonyCodesTest {
    private val dir = File("src/main/java/de/optibooth/camera/driver/sony")
    private val rows = File(dir, "SonyCodes.tsv").readLines().drop(1).map { it.split('\t') }

    @Test
    fun everyRowIsWellFormed() {
        val broken = rows.filter { it.size != 9 || !it[0].matches(Regex("0x[0-9A-F]{4}")) || it[1] !in setOf("property", "control", "operation", "event") || it[7] !in setOf("high", "medium", "low") }
        assertTrue("SonyCodes.tsv needs 9 tab-separated columns (see SonyCodes.md): $broken", broken.isEmpty())
        assertEquals("SonyCodes.tsv: a code is listed twice", rows.size, rows.distinctBy { it[0] to it[1] }.size)
    }

    @Test
    fun everyCodeOfTheDriverIsDocumented() {
        val documented = rows.map { it[0].removePrefix("0x").toInt(16) }.toSet()
        val used = dir.listFiles { f -> f.extension == "kt" }!!.flatMap { file ->
            Regex("""const val ((?:PROP|CTRL|OP)_\w+) = 0x([0-9A-Fa-f]{4})\b""").findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2].toInt(16) }
        }
        assertTrue("no codes found, did the constants change their names?", used.size > 25)
        val missing = used.filter { it.second !in documented }.map { it.first }
        assertTrue("Add these codes with their meaning to SonyCodes.tsv: $missing", missing.isEmpty())
    }
}
