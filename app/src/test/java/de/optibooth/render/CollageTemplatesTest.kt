package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import de.optibooth.settings.isComposite
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageTemplatesTest {

    @Test
    fun onlyTemplatesKnowTheModes() {
        val hits = listOf("CollageRenderer", "CollageLayout", "CollageScene", "CollageStyles", "Arrangement").flatMap { name ->
            val file = File("src/main/java/de/optibooth/render/$name.kt")
            assertTrue("${file.path} not found from ${File(".").absolutePath}", file.isFile)
            file.readLines().mapIndexedNotNull { i, line -> "${file.name}:${i + 1}: ${line.trim()}".takeIf { Regex("""\bCaptureMode\.[A-Z]""").containsMatchIn(line) } }
        }
        assertTrue(
            "Drawing and layout must not ask which template it is. Describe the difference in CollageTemplates (an Arrangement):\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }

    @Test
    fun everyFontIsShippedWithItsLicense() {
        val assets = File("src/main/assets")
        val licenses = File(assets, "licenses/ASSETS.md").readText()
        for (font in CollageFont.entries) {
            assertTrue("${font.asset} is missing", File(assets, font.asset).isFile)
            assertTrue("${font.asset} is not listed in licenses/ASSETS.md", font.asset in licenses)
        }
        for (i in 1..SamplePhotos.COUNT) assertTrue("sample photo $i is missing", File(assets, "samples/pose_$i.webp").isFile)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int) = ((color shr shift and 0xFF) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
        return (light + 0.05) / (dark + 0.05)
    }

    @Test
    fun textIsReadableOnItsPaper() {
        val specs = CollageStyle.entries.flatMap { style -> Occasion.entries.map { "$style/$it" to CollageStyles.of(style, it) } } + ("film" to CollageStyles.FILM)
        for ((label, spec) in specs) {
            assertTrue("$label: title contrast ${contrast(spec.title.color, spec.paper)}", contrast(spec.title.color, spec.paper) >= 4.5)
            spec.date?.let { assertTrue("$label: date contrast ${contrast(it.color, spec.paper)}", contrast(it.color, spec.paper) >= 3.5) }
        }
    }

    @Test
    fun theFilmStripIsAnAnalogLook() {
        val strip = CollageTemplates.of(CaptureMode.STRIP_3)
        assertEquals(CollageStyles.FILM, CollageStyles.of(strip, CollageLook(CollageStyle.ANALOG)))
        assertEquals(CollageStyles.of(CollageStyle.MAGAZINE, Occasion.PARTY), CollageStyles.of(strip, CollageLook(CollageStyle.MAGAZINE)))
    }

    @Test
    fun datesFollowTheLanguage() {
        val day = LocalDate.of(2026, 12, 31)
        assertEquals("31.12.2026", CollageLettering.text(day, DateLine.Format.NUMBERS, Locale.GERMANY))
        assertEquals("31. Dezember 2026", CollageLettering.text(day, DateLine.Format.WORDS, Locale.GERMANY))
        assertEquals("DECEMBER 31, 2026", CollageLettering.text(day, DateLine.Format.CAPITALS, Locale.US))
        assertEquals("'26 12 31", CollageLettering.text(day, DateLine.Format.STAMP, Locale.GERMANY))
    }

    @Test
    fun framesNeedARectangle() {
        assertTrue(CollageTemplates.framesApply(CaptureMode.SINGLE, framesOnCollages = false))
        assertTrue(CollageTemplates.framesApply(CaptureMode.HERO_POLAROIDS_4, framesOnCollages = true))
        assertTrue(!CollageTemplates.framesApply(CaptureMode.STRIP_3, framesOnCollages = false))
        assertTrue(!CollageTemplates.framesApply(CaptureMode.SHAPE_HEART, framesOnCollages = true))
    }

    @Test
    fun liveFrameMatchesWhatTheResultWillContain() {
        val ids = setOf("custom_a.png", "custom_b.png")
        fun live(mode: CaptureMode, sel: String = "custom_a.png", on: Boolean = true) = CollageTemplates.liveFrameId(mode, sel, on, ids)
        assertEquals("custom_a.png", live(CaptureMode.SINGLE, on = false))
        assertEquals("custom_a.png", live(CaptureMode.STORY_3))
        assertNull(live(CaptureMode.STORY_3, on = false))
        assertNull(live(CaptureMode.SHAPE_STAR))
        assertNull(live(CaptureMode.STORY_3, sel = "random"))
        assertNull(live(CaptureMode.SINGLE, sel = "random"))
        assertNull(live(CaptureMode.SINGLE, sel = "custom_gone.png"))
    }

    @Test
    fun onlyCurrentTemplatesAreOffered() {
        for (occasion in Occasion.entries) {
            val guests = CollageChoice.forGuests(occasion)
            assertEquals("$occasion: a template twice", guests.size, guests.toSet().size)
            assertTrue("$occasion offers ${guests.filter { it.isRetired }}", guests.none { it.isRetired })
            assertTrue("$occasion has no motif", occasion.motifs.isNotEmpty())
        }
        assertTrue("a template no guest can reach", CaptureMode.entries.filterNot { it.isRetired }.all { mode -> Occasion.entries.any { mode in CollageChoice.forGuests(it) } })
        assertTrue("what is chosen stays visible", CaptureMode.SHAPE_TREE in CollageChoice.forGuests(Occasion.WEDDING, CaptureMode.SHAPE_TREE))
        assertTrue(CaptureMode.RECAP_GRID_9 in CollageChoice.forEditor(Occasion.PARTY, CaptureMode.RECAP_GRID_9))
    }

    @Test
    fun retiredTemplatesHaveACurrentSuccessor() {
        for (mode in CaptureMode.entries) {
            assertTrue("$mode → ${mode.offered}", !mode.offered.isRetired)
            assertEquals("$mode must stay a collage", mode.isComposite, mode.offered.isComposite)
        }
    }
}
