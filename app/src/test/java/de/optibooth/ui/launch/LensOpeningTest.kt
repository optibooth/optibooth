package de.optibooth.ui.launch

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class LensOpeningTest {

    @Test
    fun theOpeningGrowsFromNothingUntilItCoversTheScreen() {
        val size = Size(1080f, 2340f)
        val center = Offset(540f, 1200f)
        val full = LensGeometry.fullRadius(center, size)
        val radii = (0..100).map { LensGeometry.radius(it / 100f, lens = 56f, full = full) }
        assertEquals(0f, radii.first(), 0f)
        assertTrue("it must never close again on the way", radii.zipWithNext().all { (a, b) -> b > a })
        assertEquals("the view goes through the lens of the icon", 56f, LensGeometry.radius(LensGeometry.THROUGH, 56f, full), 0.1f)
        val corner = hypot(540f, 1200f)
        assertTrue("a corner stays dark at the end", radii.last() * 0.866f >= corner)
    }

    @Test
    fun theIconIsTheOneOfTheLaunchScreen() {
        for (name in listOf("ic_launcher_foreground", "ic_splash_animated")) {
            val xml = File("src/main/res/drawable/$name.xml").readText()
            assertTrue("BODY in LensOpening.kt differs from $name.xml: the icon would jump when the app takes over", BODY in xml)
        }
    }
}
