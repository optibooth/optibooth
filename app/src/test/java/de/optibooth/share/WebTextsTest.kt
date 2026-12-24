package de.optibooth.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WebTextsTest {

    private val web = File("src/main/assets/web")
    private val languages = WebTexts.LANGUAGES.associateWith { lang ->
        kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(File(web, "i18n/$lang.json").readText())
    }

    @Test
    fun everyLanguageHasTheSameKeysAndPlaceholders() {
        val english = languages.getValue(WebTexts.DEFAULT_LANGUAGE)
        fun placeholders(s: String) = Regex("""\{\d+}""").findAll(s).map { it.value }.toSortedSet()
        for ((lang, texts) in languages) {
            assertEquals("assets/web/i18n/$lang.json: add or remove keys so it matches en.json", english.keys, texts.keys)
            val differing = texts.filter { (key, text) -> placeholders(text) != placeholders(english.getValue(key)) }.keys
            assertTrue("$lang.json: placeholders differ from en.json in $differing", differing.isEmpty())
        }
    }

    @Test
    fun everyKeyUsedByPagesAndScriptsExists() {
        val keys = languages.getValue(WebTexts.DEFAULT_LANGUAGE).keys
        val pages = File("src/main/java/de/optibooth/share/WebPages.kt").readText()
        val scripts = web.listFiles { f -> f.extension == "js" }!!.joinToString("\n") { it.readText() }
        val used = Regex("""\bt(?:\.html\(|\[)"([^"$]+)"""").findAll(pages).map { it.groupValues[1] } +
            Regex("""PB\.t\('(js\.[\w.]*\w)'\s*[,)]""").findAll(scripts).map { it.groupValues[1] }
        val missing = used.toSet() - keys
        assertTrue("Texts missing in assets/web/i18n: $missing", missing.isEmpty())
        assertTrue("no keys found, did the call syntax change?", used.count() > 40)
    }

    @Test
    fun everyCameraWarningHasAWebText() {
        val missing = de.optibooth.camera.CameraWarning.entries.map { "js.remote.warn_${it.wire}" } - languages.getValue("en").keys
        assertTrue("Texts missing in assets/web/i18n: $missing", missing.isEmpty())
    }

    @Test
    fun scriptsOnlyGetTheirOwnTexts() {
        val json = WebTexts("en", languages.getValue("en")).forScripts(listOf("viewer.js", "share.js"))
        assertTrue(json.contains("js.viewer.close") && json.contains("js.share.as_file"))
        assertFalse(json.contains("js.remote") || json.contains("js.frames") || json.contains("gallery"))
    }

    @Test
    fun picksTheBestSupportedLanguage() {
        assertEquals("en", WebTexts.pickLanguage(null))
        assertEquals("de", WebTexts.pickLanguage("de-AT"))
        assertEquals("de", WebTexts.pickLanguage("fr-FR,fr;q=0.9,de;q=0.7,en;q=0.5"))
        assertEquals("en", WebTexts.pickLanguage("de;q=0,en;q=0.1"))
        assertEquals("en", WebTexts.pickLanguage("*;garbage,,;q=x"))
    }

    @Test
    fun placeholdersAreFilledAndHtmlIsEscaped() {
        val texts = WebTexts("en", mapOf("k" to "{0} & {1}"))
        assertEquals("a & 2", texts["k", "a", 2])
        assertEquals("&lt;b&gt; &amp; 2", texts.html("k", "<b>", 2))
        assertEquals("unknown.key", texts["unknown.key"])
    }
}
