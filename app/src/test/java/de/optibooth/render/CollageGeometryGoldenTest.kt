package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isMosaic
import de.optibooth.settings.isSingleFrame
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Photo positions of every template, to the pixel. A saved collage is rendered again from its
 * recipe when it is edited, so moving a photo changes collages guests already have.
 */
class CollageGeometryGoldenTest {

    private val golden = File("src/test/resources/collage_geometry.txt")

    private fun geometry(): String = buildString {
        for (mode in CaptureMode.entries.filterNot { it.isSingleFrame }) for (quality in PhotoQuality.entries) for (title in listOf(false, true)) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, quality)
            val footer = CollageLayout.footerHeight(mode, h, hasTitle = title, final = true)
            val reserves = CollageLayout.computeDecorationReserves(mode, w, h - footer)
            for (grid in if (mode.isMosaic) 1..5 else 3..3) {
                append("$mode $quality title=$title grid=$grid ${w}x$h footer=$footer bands=${reserves.top}/${reserves.bottom}:")
                val slots = CollageLayout.computeCollageSlots(mode, w, h - footer, reserves, grid)
                for (s in CollageLayout.paintOrder(mode, slots)) {
                    append(" ${s.shotIndex}@${s.left},${s.top},${s.right},${s.bottom}")
                    if (s.rotationDeg != 0f) append("r${s.rotationDeg}")
                    if (s.polaroidStyle) append("p")
                }
                appendLine()
            }
        }
    }

    @Test
    fun photosStayWhereTheyAre() {
        val now = geometry()
        val actual = File("build/collage_geometry.txt").apply { parentFile?.mkdirs(); writeText(now) }
        val expected = (if (golden.exists()) golden.readText() else "").lines()
        val moved = now.lines().zip(expected).filter { (a, b) -> a != b }
        assertEquals(
            "Photos moved. If intended, copy app/${actual.path} to app/${golden.path}\n" +
                moved.take(5).joinToString("\n") { (a, b) -> "now  $a\nwas  $b" },
            expected.joinToString("\n"), now
        )
    }
}
