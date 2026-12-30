package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isComposite
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForestSceneTest {

    /** One that did would silently be left out, and the scene would look bare. */
    @Test
    fun treesInFrontNeverHideAPhoto() {
        for (mode in CaptureMode.entries.filter { it.isComposite && !it.isRetired }) {
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val slots = CollageLayout.slots(mode, CollageStyle.FOREST, w, h, hasTitle = true)
            for (tree in CollageTemplates.of(mode).trees) {
                val hidden = slots.firstOrNull { ForestScene.hides(tree, w, h, it) }
                assertTrue("$mode: $tree covers photo ${hidden?.shotIndex}. Move or shrink it in CollageTemplates; the white card may be touched.", hidden == null)
            }
        }
    }

    @Test
    fun coversMatchesTheTreeSilhouette() {
        val tree = ForestScene.Tree(ForestScene.Palette.GREEN, x = 0.5f, base = 1f, height = 1f, slim = 1f)
        assertTrue(ForestScene.covers(tree, 1000, 1000, 500f, 100f))
        assertTrue(ForestScene.covers(tree, 1000, 1000, 80f, 860f))
        assertFalse(ForestScene.covers(tree, 1000, 1000, 80f, 300f))
    }
}
