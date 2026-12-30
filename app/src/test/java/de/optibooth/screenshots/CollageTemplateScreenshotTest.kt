package de.optibooth.screenshots

import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.render.OverlayRenderer
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.EventDate
import de.optibooth.settings.Occasion
import de.optibooth.settings.isComposite
import java.time.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every template with the sample photos; the styles take turns, and each style shows on the polaroids. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w1200dp-h768dp-land-xhdpi")
class CollageTemplateScreenshotTest {

    @Before
    fun fixedDay() {
        EventDate.today = { LocalDate.of(2026, 12, 31) }
    }

    @After
    fun realDay() {
        EventDate.today = LocalDate::now
    }

    private fun capture(mode: CaptureMode, look: CollageLook, name: String) =
        OverlayRenderer(RuntimeEnvironment.getApplication()).buildTemplatePreview(mode, look, "Anna & Ben", 400, 400).captureRoboImage("src/test/screenshots/$name.png")

    @Test
    fun allTemplates() {
        CaptureMode.entries.filter { it.isComposite && !it.isRetired }.forEachIndexed { i, mode ->
            val occasion = Occasion.entries.firstOrNull { mode in it.motifs } ?: Occasion.PARTY
            capture(mode, CollageLook(CollageStyle.entries[i % CollageStyle.entries.size], occasion), "template_${mode.name.lowercase()}")
        }
    }

    @Test
    fun allStyles() {
        for (style in CollageStyle.entries) capture(CaptureMode.POLAROID_FAN_3, CollageLook(style), "style_${style.name.lowercase()}")
    }
}
