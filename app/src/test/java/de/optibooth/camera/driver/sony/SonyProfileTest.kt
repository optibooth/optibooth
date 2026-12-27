package de.optibooth.camera.driver.sony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The shipped profiles without the waiting times of a real body. */
internal fun fastProfiles(afTimeoutMs: Long = 60): List<SonyProfile> = SonyProfiles.ALL.map {
    val hold = it.shutterHold
    it.copy(afTimeoutMs = afTimeoutMs, shutterHold = if (hold is SonyProfile.ShutterHold.Fixed) hold.copy(ms = 0) else hold)
}

class SonyProfileTest {

    @Test
    fun theReportedProtocolSelectsTheProfile() {
        val selected = listOf(100, 200, 299, 300, 310).associateWith { SonyProfiles.ALL.forProtocol(it).fromProtocol }
        assertEquals("bodies between two versions behave like the older one", mapOf(100 to 200, 200 to 200, 299 to 200, 300 to 300, 310 to 300), selected)
    }

    @Test
    fun profilesAreListedOldestFirst() {
        val versions = SonyProfiles.ALL.map { it.fromProtocol }
        assertEquals("SonyProfiles.ALL must be sorted by fromProtocol, or the wrong profile is selected", versions.distinct().sorted(), versions)
    }

    @Test
    fun holdingTheButtonUntilThePhotoNeedsASignalForIt() {
        assertThrows(IllegalArgumentException::class.java) {
            SonyProfiles.PROTOCOL_300.copy(shutterHold = SonyProfile.ShutterHold.UntilPhoto(maxMs = 1))
        }
    }

    @Test
    fun onlyProfilesKnowModelsAndVersions() {
        val root = File("src/main/java/de/optibooth/camera/driver")
        assertTrue("sources not found from ${File(".").absolutePath} (run the test from the app module)", root.isDirectory)
        val profileFiles = Regex("""\w+(Profile|Vendor)\.kt""")
        val decision = Regex("""\bprotocolVersion\s*(<|>|==|!=|in\b)|\bmodel\s*(==|!=|in\b)|\bmodel\.(startsWith|contains|equals)|\bisLegacy\b|"ILCE-""")
        val comment = Regex("""//.*|^\s*/?\*.*""")
        val hits = root.walkTopDown().filter { it.extension == "kt" && !profileFiles.matches(it.name) }.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                "${file.name}:${i + 1}: ${line.trim()}".takeIf { decision.containsMatchIn(line.replace(comment, "")) }
            }
        }.toList()
        assertTrue(
            "Driver code must not decide by model or protocol version. Add a field to the vendor's profile " +
                "(e.g. SonyProfile), set it in the profiles and ask for that instead:\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }
}
