package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality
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
        for (mode in CaptureMode.entries.filterNot { it.isSingleFrame }) for (style in CollageStyle.entries) for (title in listOf(false, true)) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            append("$mode $style title=$title ${w}x$h:")
            for (s in CollageLayout.slots(mode, style, w, h, title)) {
                append(" ${s.shotIndex}@${s.left},${s.top},${s.right},${s.bottom}")
                if (s.rotationDeg != 0f) append("r${s.rotationDeg}")
                if (s.shape != PhotoShape.RECT) append(s.shape.name.lowercase())
                if (s.isCard) append("+${s.cardSide}/${s.cardBottom}")
            }
            appendLine()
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
