package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import de.optibooth.settings.isComposite
import java.io.File
import java.time.LocalDate
import java.util.Locale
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

    private val everyLook = CollageStyle.entries.flatMap { style -> CollageColor.entries.map { CollageLook(style, color = it) } } + Occasion.entries.map { CollageLook(CollageStyle.FESTIVE, it) }

    @Test
    fun textIsReadableInEveryStyleAndColor() {
        for (look in everyLook) for ((label, spec) in listOf("" to CollageStyles.of(look), " film" to CollageStyles.of(CollageTemplates.of(CaptureMode.STRIP_3), look))) {
            val title = ColorMath.contrast(spec.title.color, spec.paper)
            assertTrue("$look$label: title contrast $title. Change the ink of the palette in CollageStyles.", title >= 4.5f)
            spec.date?.let { assertTrue("$look$label: date contrast ${ColorMath.contrast(it.color, spec.paper)}", ColorMath.contrast(it.color, spec.paper) >= 3.5f) }
            assertTrue("$look$label: the photo tree vanishes in the paper", ColorMath.contrast(spec.forest.of(spec.tree)[1], spec.paper) >= 1.3f)
        }
    }

    @Test
    fun aStyleBringsItsOwnColorUnlessOneIsChosen() {
        val festive = CollageLook(CollageStyle.FESTIVE, Occasion.WEDDING)
        assertEquals(CollageColor.BLUSH, festive.shownColor)
        assertEquals("nothing chosen: the next style brings its own", CollageColor.SAND, festive.copy(style = CollageStyle.ANALOG).shownColor)
        val chosen = festive.copy(color = festive.colorFor(CollageColor.NIGHT))
        assertEquals("chosen: stays with every style", CollageColor.NIGHT, chosen.copy(style = CollageStyle.FOREST).shownColor)
        assertNull("the own color of a style is no choice", festive.colorFor(CollageColor.BLUSH))
    }

    @Test
    fun theFilmStripIsAnAnalogLook() {
        val strip = CollageTemplates.of(CaptureMode.STRIP_3)
        val film = CollageStyles.of(strip, CollageLook(CollageStyle.ANALOG))
        assertEquals(DateLine.Format.STAMP, film.date?.format)
        assertTrue("a film is dark", ColorMath.lightness(film.paper) < 0.15f)
        assertEquals(DateLine.Format.NUMBERS, CollageStyles.of(strip, CollageLook(CollageStyle.MAGAZINE)).date?.format)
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
        fun live(mode: CaptureMode, sel: String = "custom_a.png", on: Boolean = true, photo: Int = 0, pool: Collection<String> = ids) = CollageTemplates.liveFrameId(mode, sel, on, ids, pool, seed = 7L, photo)
        assertEquals("custom_a.png", live(CaptureMode.SINGLE, on = false))
        assertEquals("custom_a.png", live(CaptureMode.STORY_3))
        assertNull(live(CaptureMode.STORY_3, on = false))
        assertNull(live(CaptureMode.SHAPE_STAR))
        assertEquals("the live image must show the frames the renderer draws with this seed",
            FrameAssignment.assign(3, "none", ids, 7L), List(3) { live(CaptureMode.STORY_3, sel = "random", photo = it) })
        assertEquals(FrameAssignment.assign(1, "none", ids, 7L).single(), live(CaptureMode.SINGLE, sel = "random"))
        assertNull(live(CaptureMode.STORY_3, sel = "random", on = false))
        assertNull("nothing to draw from", live(CaptureMode.SINGLE, sel = "random", pool = emptyList()))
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
