package de.optibooth.render.frame

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Shipped frames: manifest, files and license entries stay in sync. */
class BundledFramesTest {

    private val assets = File("src/main/assets")
    private val entries by lazy { BundledFrames.parse(File(assets, BundledFrames.MANIFEST).readText()) }

    @Test
    fun parsesManifestInOrder() {
        val parsed = BundledFrames.parse("""[{"file":"a.png","labels":{"en":"A","de":"Ä"}},{"file":"b.png","labels":{"en":"B"}}]""")
        assertEquals(listOf(BundledFrames.Entry("a.png", mapOf("en" to "A", "de" to "Ä")), BundledFrames.Entry("b.png", mapOf("en" to "B"))), parsed)
        assertEquals(listOf("Ä", "B"), parsed.map { it.label(Locale.GERMANY) })
        assertEquals("other languages fall back to English", listOf("A", "B"), parsed.map { it.label(Locale.FRANCE) })
    }

    @Test
    fun framesOfAnEventComeInTheirOwnSet() {
        val parsed = BundledFrames.parse("""[{"file":"a.png","set":2,"inRandom":false,"labels":{"en":"A"}}]""").single()
        assertEquals(2 to false, parsed.set to parsed.inRandom)
        assertEquals("the marker of the first set is on every install", "frames_bundled_v1", BundledFrames.marker(1))
        val first = entries.filter { it.set == 1 }.map { it.file }
        assertEquals(
            "Set 1 is closed: installs that have it never get later additions. Give new frames the next set number",
            listOf("gingerbread.png", "santa.png", "reindeer.png", "penguin.png", "presents.png", "christmas_trees.png"), first
        )
    }

    @Test
    fun everyManifestEntryIsAStorableTransparentPng() {
        assertTrue("assets/${BundledFrames.MANIFEST} lists no frames", entries.isNotEmpty())
        for (e in entries) {
            val file = File(assets, "${BundledFrames.DIR}/${e.file}")
            assertTrue("Missing ${file.path} (listed in ${BundledFrames.MANIFEST})", file.isFile)
            val img = ImageIO.read(file)
            assertTrue("${e.file}: frames need an alpha channel (transparent photo area)", img.colorModel.hasAlpha())
            assertEquals(
                "${e.file}: bundled frames are copied unchecked, keep them within ImportLimits (rebuild with store/frames/build.py)",
                1, ImportLimits.sampleSize(img.width, img.height)
            )
            assertEquals("${e.file}: needs a label per app language", setOf("en", "de"), e.labels.keys)
            assertTrue("${e.file}: labels must fit the 40-char frame label limit", e.labels.values.all { it.isNotBlank() && it.length <= 40 })
        }
    }

    @Test
    fun framesStayInTheirMotifs() {
        for (e in entries) {
            val img = ImageIO.read(File(assets, "${BundledFrames.DIR}/${e.file}"))
            // like FrameStore: alpha averaged on a grid of 600 cells
            val step = img.width / 600
            val gw = img.width / step
            val gh = img.height / step
            val alpha = img.alphaRaster
            val row = IntArray(img.width)
            val grid = IntArray(gw * gh)
            for (y in 0 until gh * step) {
                alpha.getPixels(0, y, img.width, 1, row)
                for (x in 0 until gw * step) grid[y / step * gw + x / step] += row[x]
            }
            for (i in grid.indices) grid[i] /= step * step
            val parts = FrameDecomposer.decompose(grid, gw, gh, img.width, img.height).parts
            val pieces = parts.flatMap { it.pieces }
            val visible = grid.indices.filter { grid[it] > 60 }
            val lost = visible.count { i -> pieces.none { (i % gw) * step in it.srcL until it.srcR && (i / gw) * step in it.srcT until it.srcB } }
            assertTrue("${e.file}: ${100 * lost / visible.size} % of the picture gets lost; connect loose bits to a motif", lost * 200 < visible.size)
            assertTrue(
                "${e.file} falls apart into ${parts.size} parts ${parts.map { it.label }}, which drift apart in other formats. " +
                    "Connect what belongs together with lines of at least LINE in store/frames/decor.py", parts.size <= 6
            )
        }
    }

    @Test
    fun everyShippedFrameHasALicenseEntry() {
        val licenses = File(assets, "licenses/ASSETS.md").readText()
        val missing = entries.filter { "frames/${it.file}" !in licenses }
        assertTrue(
            "Shipped frames without source/license in assets/licenses/ASSETS.md: ${missing.map { it.file }}. " +
                "Only ship frames whose redistribution rights are documented there.",
            missing.isEmpty()
        )
    }
}
