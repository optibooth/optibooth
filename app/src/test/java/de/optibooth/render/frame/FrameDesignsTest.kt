package de.optibooth.render.frame

import de.optibooth.settings.BuiltInProfiles
import de.optibooth.settings.Occasion
import de.optibooth.settings.RetiredFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** The frames that ship with the app: manifest, drawings and everything that names them. */
class FrameDesignsTest {

    private val assets = File("src/main/assets")
    private val designs by lazy { FrameDesigns.parse(File(assets, FrameDesigns.MANIFEST).readText()) }

    @Test
    fun everyDesignIsCompleteAndDrawable() {
        val undrawable = Regex("<(filter|mask|pattern|text|image|style|script|foreignObject)\\b|\\bfilter=|\\bstyle=")
        for (d in designs) {
            assertTrue("${d.id}: ids start with ${FrameDesigns.PREFIX}, custom_ is for uploads", d.id.startsWith(FrameDesigns.PREFIX))
            assertEquals("${d.id}: needs a label per app language", setOf("en", "de"), d.labels.keys)
            assertTrue("${d.id}: label too long for the tiles", d.labels.values.all { it.isNotBlank() && it.length <= 24 })
            assertEquals("${d.id}: draw it in every format", FrameFormat.entries.toSet(), d.layouts.keys)
            for ((format, art) in d.layouts) {
                val file = File(assets, d.file(format))
                assertTrue("Missing ${file.path}: rebuild with store/frames/build.py", file.isFile)
                assertTrue("${file.name}: AndroidSVG cannot draw ${undrawable.find(file.readText())?.value}", undrawable.find(file.readText()) == null)
                assertTrue("${file.name}: a frame without a title place", art.texts.any { it.kind == FrameText.Kind.TITLE || it.kind == FrameText.Kind.GREETING })
                val w = art.plan(format).window
                assertTrue("${file.name}: opening outside of the picture: $w", w.left >= 0f && w.top >= 0f && w.right <= 1.0001f && w.bottom <= 1.0001f)
                assertTrue("${file.name}: the photo is what matters, give it at least half of the picture", w.width * w.height >= 0.5f)
            }
        }
        assertEquals("ids are unique", designs.size, designs.map { it.id }.toSet().size)
        val drawings = designs.flatMap { d -> FrameFormat.entries.map { File(d.file(it)).name } }.toSet()
        assertEquals("drawings nobody uses", emptySet<String>(), File(assets, FrameDesigns.DIR).list().orEmpty().toSet() - drawings - "designs.json")
    }

    @Test
    fun everyEventHasAChoice() {
        for (o in Occasion.entries) {
            val n = designs.count { o in it.occasions }
            assertTrue("$o has $n frames: 10 to 15 keep the choice rich and quick", n in 10..15)
        }
    }

    @Test
    fun storedFramesKeepAFrame() {
        val ids = designs.map { it.id }.toSet()
        for (old in RetiredFrames.ids) assertTrue("$old leads to the missing ${RetiredFrames.current(old)}", RetiredFrames.current(old) in ids)
        for (p in BuiltInProfiles.all()) {
            val id = p.settings.selectedFrameId
            assertTrue("profile ${p.name} names the missing $id", id in setOf("none", "random") || id in ids)
        }
    }

    @Test
    fun textsFollowTheTitle() {
        fun text(kind: FrameText.Kind, caps: Boolean = false) = FrameText(kind, de.optibooth.render.CollageFont.SANS, 10f, "#000000", 0f, 0f, 100f, caps = caps)
        val day = LocalDate.of(2026, 12, 30)
        fun of(kind: FrameText.Kind, title: String, caps: Boolean = false) = text(kind, caps).content(title, day, Locale.GERMANY)
        assertEquals("Frohes neues Jahr", of(FrameText.Kind.GREETING, "Frohes neues Jahr 2027"))
        assertEquals("2027", of(FrameText.Kind.YEAR, "Frohes neues Jahr 2027"))
        assertEquals("a title without a year", "2026", of(FrameText.Kind.YEAR, "Anna & Ben"))
        assertEquals("ANNA & BEN", of(FrameText.Kind.TITLE, " Anna & Ben ", caps = true))
    }
}
