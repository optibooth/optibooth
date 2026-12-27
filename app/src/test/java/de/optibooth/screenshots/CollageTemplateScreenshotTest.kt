package de.optibooth.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.render.CollageConfig
import de.optibooth.render.OverlayRenderer
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_DEFAULT
import de.optibooth.settings.isSingleFrame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/** Every collage template with photos, title and decoration; the last photo is still missing. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w1200dp-h768dp-land-xhdpi")
class CollageTemplateScreenshotTest {

    private fun photo(index: Int): ByteArray {
        val bmp = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val hue = index * 47f % 360
        Canvas(bmp).drawRect(0f, 0f, 600f, 400f, Paint().apply {
            shader = LinearGradient(
                0f, 0f, 600f, 400f, Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.9f)), Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.4f)), Shader.TileMode.CLAMP
            )
        })
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    @Test
    fun allTemplates() {
        val renderer = OverlayRenderer(RuntimeEnvironment.getApplication())
        for (mode in CaptureMode.entries.filterNot { it.isSingleFrame }) {
            val photos = mode.photoCount(MOSAIC_GRID_DEFAULT)
            renderer.buildCollagePreview(
                shots = List(photos - 1, ::photo),
                mode = mode,
                maxW = 400,
                maxH = 400,
                mirror = false,
                frameId = "none",
                frameText = "",
                config = CollageConfig(footerText = "Merry Christmas", captureYear = 2026)
            ).captureRoboImage("src/test/screenshots/template_${mode.name.lowercase()}.png")
        }
    }
}
