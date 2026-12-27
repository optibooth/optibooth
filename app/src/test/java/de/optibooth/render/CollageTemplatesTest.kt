package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_MAX
import de.optibooth.settings.MOSAIC_GRID_MIN
import de.optibooth.settings.isMosaic
import de.optibooth.settings.isSingleFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CollageTemplatesTest {

    private val collages = CaptureMode.entries.filterNot { it.isSingleFrame }

    @Test
    fun theLayoutHasAPlaceForEveryPhoto() {
        for (mode in collages) for (grid in MOSAIC_GRID_MIN..MOSAIC_GRID_MAX) {
            assertEquals(
                "$mode grid=$grid: the photo count in CaptureMode and the slots in CollageTemplates must match",
                (0 until mode.photoCount(grid)).toSet(),
                CollageLayout.computeCollageSlots(mode, 1920, 1280, grid).map { it.shotIndex }.toSet()
            )
        }
    }

    @Test
    fun mosaicsAreMarkedAsSuch() {
        for (mode in CaptureMode.entries) {
            assertEquals("$mode: CaptureMode.isMosaic and SlotLayout.Mosaic must match", mode.isMosaic, ShapeGeometry.shapeFor(mode) != null)
        }
    }

    @Test
    fun everyCollageShowsItsText() {
        for (mode in collages) {
            val template = CollageTemplates.of(mode)
            val shown = template.slots is SlotLayout.Filmstrip || (template.behind + template.front).any { it is Layer.Title || it == Layer.Footer }
            assertTrue("$mode has no place for the operator's text: add Layer.Title or Layer.Footer", shown)
        }
    }

    @Test
    fun onlyTemplatesKnowTheModes() {
        val hits = listOf("CollageRenderer", "CollageLayout", "SlotLayout", "CollageTemplate").flatMap { name ->
            val file = File("src/main/java/de/optibooth/render/$name.kt")
            assertTrue("${file.path} not found from ${File(".").absolutePath}", file.isFile)
            file.readLines().mapIndexedNotNull { i, line -> "${file.name}:${i + 1}: ${line.trim()}".takeIf { Regex("""\bCaptureMode\.[A-Z]""").containsMatchIn(line) } }
        }
        assertTrue(
            "Drawing and layout must not ask which template it is. Describe the difference in CollageTemplates " +
                "(a field, a Layer or a SlotLayout):\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }
}
