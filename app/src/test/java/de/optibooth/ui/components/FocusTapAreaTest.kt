package de.optibooth.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTapAreaTest {

    @Test
    fun aTapNextToAControlIsNotATapOnThePicture() {
        for ((w, h) in listOf(360f to 780f, 780f to 360f, 1200f to 768f, 800f to 1280f)) {
            fun focuses(x: Float, y: Float) = FocusTapArea.contains(x, y, w, h)
            assertFalse("$w x $h: just below the buttons at the top", focuses(w - 40, 72f))
            assertFalse("$w x $h: just above the look pill", focuses(40f, h - 80))
            assertFalse("$w x $h: beside the shutter", focuses(w / 2 + 70, h - 70))
            assertFalse("$w x $h: just above the template pill", focuses(w / 2, h - 195))
            assertTrue("$w x $h: the picture beside the controls stays usable", focuses(20f, h / 2))
        }
        assertTrue("faces in the middle of a tablet", FocusTapArea.contains(600f, 300f, 1200f, 768f))
        assertTrue("faces in the middle of a phone", FocusTapArea.contains(180f, 350f, 360f, 780f))
    }
}
