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
