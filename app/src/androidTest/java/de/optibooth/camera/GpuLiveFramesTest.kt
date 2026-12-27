package de.optibooth.camera

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import de.optibooth.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/** Needs a real graphics driver. The expected picture comes from Android's own rotation. */
class GpuLiveFramesTest {

    @Before
    fun keepAppInForeground() {
        assumeTrue("Bitmap.getHardwareBuffer needs Android 12", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun everyRotationMatchesAndroid() = GpuLiveFrames().use { gpu ->
        for (rotation in listOf(0, 90, 180, 270)) {
            assertSame("rotation $rotation", rotated(picture(), rotation), convert(gpu, picture(), Rect(0, 0, WIDTH, HEIGHT), rotation))
        }
    }

    @Test
    fun onlyTheCropIsShown() = GpuLiveFrames().use { gpu ->
        val crop = Rect(80, 40, 240, 160)
        val expected = rotated(Bitmap.createBitmap(picture(), crop.left, crop.top, crop.width(), crop.height()), 90)
        assertSame("crop", expected, convert(gpu, picture(), crop, 90))
    }

    @Test
    fun framesStayReadableAfterClose() {
        val frame = GpuLiveFrames().use { gpu ->
            picture().copy(Bitmap.Config.HARDWARE, false).hardwareBuffer!!.use { gpu.convert(it, Rect(0, 0, WIDTH, HEIGHT), 0) }
        }
        assertSame("after close", picture(), frame.copy(Bitmap.Config.ARGB_8888, false))
    }

    private fun convert(gpu: GpuLiveFrames, picture: Bitmap, crop: Rect, rotation: Int): Bitmap =
        picture.copy(Bitmap.Config.HARDWARE, false).hardwareBuffer!!.use { gpu.convert(it, crop, rotation) }
            .copy(Bitmap.Config.ARGB_8888, false)

    /** Red grows to the right, green downwards, one corner is blue: every wrong turn or mirroring shows. */
    private fun picture(): Bitmap = Bitmap.createBitmap(
        IntArray(WIDTH * HEIGHT) { i ->
            val x = i % WIDTH
            val y = i / WIDTH
            Color.rgb(x * 255 / WIDTH, y * 255 / HEIGHT, if (x < WIDTH / 4 && y < HEIGHT / 4) 255 else 0)
        },
        WIDTH, HEIGHT, Bitmap.Config.ARGB_8888
    )

    private fun rotated(src: Bitmap, degrees: Int): Bitmap =
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees.toFloat()) }, false)

    private fun assertSame(what: String, expected: Bitmap, actual: Bitmap) {
        assertEquals("$what: size", expected.width to expected.height, actual.width to actual.height)
        for (y in 5 until expected.height step 10) for (x in 5 until expected.width step 10) {
            val e = expected.getPixel(x, y)
            val a = actual.getPixel(x, y)
            val off = maxOf(abs(Color.red(e) - Color.red(a)), abs(Color.green(e) - Color.green(a)), abs(Color.blue(e) - Color.blue(a)))
            assertTrue("$what: at $x,$y expected ${Integer.toHexString(e)}, was ${Integer.toHexString(a)}", off <= 4)
        }
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 200
    }
}
