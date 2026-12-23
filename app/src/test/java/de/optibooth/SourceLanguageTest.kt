package de.optibooth

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** English is the repository language; German lives in translation files only. */
class SourceLanguageTest {

    /** German event texts that are data (stored, printed) and therefore cannot be string resources. */
    private val allowed = setOf("EventTexts.kt")

    @Test
    fun noGermanTextInMainSources() {
        val german = Regex("""[äöüÄÖÜß„]|\b(und|nicht|oder|wird|kein|keine|bitte|Kamera|Rahmen|Fotos|Bilder)\b""")
        val roots = listOf("src/main/java", "src/debug/java", "src/main/assets/web", "src/main/res/values").map(::File)
        assertTrue("sources not found from ${File(".").absolutePath} (run the test from the app module)", roots.all { it.isDirectory })
        val hits = roots.asSequence().flatMap { it.walkTopDown() }
            .filter { it.isFile && it.extension in setOf("kt", "js", "css", "xml") && it.name !in allowed }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line -> if (german.containsMatchIn(line)) "${file.path}:${i + 1}: ${line.trim()}" else null }
            }.toList()
        assertTrue(
            "German text in the sources. Put app texts into res/values (English) + res/values-de, web page texts into " +
                "assets/web/i18n/{en,de}.json:\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }
}
