package de.optibooth.render

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.Paint
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import de.optibooth.MainActivity
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.designId
import de.optibooth.settings.PhotoQuality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** The HDR part of a photo has to lie on the same spot of the picture after mirroring and turning. */
class UltraHdrPhotoTest {

    private val instr = InstrumentationRegistry.getInstrumentation()
    private var activity: android.app.Activity? = null
    private val renderer by lazy { OverlayRenderer(instr.targetContext) }

    @Before
    fun keepAppInForeground() {
        assumeTrue("Ultra HDR needs Android 14", Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        val intent = Intent(instr.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = runCatching { instr.startActivitySync(intent) }.getOrNull()
    }

    @After
    fun tearDown() {
        activity?.finish()
    }

    /** Red and shining at the top left, gray everywhere else. */
    private fun photo(orientation: Int = ExifInterface.ORIENTATION_NORMAL): ByteArray {
        val spot = Paint()
        val picture = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).run { drawColor(Color.GRAY); drawRect(0f, 0f, W / 4f, H / 4f, spot.apply { color = Color.RED }) }
        }
        val map = Bitmap.createBitmap(W / 4, H / 4, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).run { drawColor(Color.BLACK); drawRect(0f, 0f, W / 16f, H / 16f, spot.apply { color = Color.WHITE }) }
        }
        picture.gainmap = Gainmap(map).apply { setRatioMax(4f, 4f, 4f); displayRatioForFullHdr = 4f }
        val bytes = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        if (orientation == ExifInterface.ORIENTATION_NORMAL) return bytes
        val file = File(instr.targetContext.cacheDir, "ultra_hdr_test.jpg").apply { writeBytes(bytes) }
        ExifInterface(file).run { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation"); saveAttributes() }
        return file.readBytes().also { file.delete() }
    }

    private fun process(bytes: ByteArray, mirror: Boolean, frame: String = "none", look: PhotoLook = PhotoLook.NONE): Bitmap {
        val out = renderer.processSinglePhoto(bytes, mirror, frame, PhotoQuality.MEDIUM, "", photoLook = look)
        return BitmapFactory.decodeByteArray(out, 0, out.size)
    }

    private fun Bitmap.at(x: Float, y: Float) = getPixel((x * (width - 1)).toInt(), (y * (height - 1)).toInt())

    private fun assertShinesWhereItIsRed(name: String, out: Bitmap) {
        val map = out.gainmap?.gainmapContents
        assertNotNull("$name: the HDR part got lost", map)
        var red = 0
        for (x in listOf(0.1f, 0.9f)) for (y in listOf(0.1f, 0.9f)) {
            val isRed = Color.red(out.at(x, y)) > 200 && Color.green(out.at(x, y)) < 80
            if (isRed) red++
            val gain = map!!.at(x, y).let { if (map.config == Bitmap.Config.ALPHA_8) Color.alpha(it) else Color.green(it) }
            assertTrue("$name: at $x/$y red=$isRed but gain=$gain", if (isRed) gain > 200 else gain < 60)
        }
        assertEquals("$name: the red spot is in one corner", 1, red)
        assertEquals("$name: brightness", 4f, out.gainmap!!.ratioMax[0], 0.2f)
    }

    @Test
    fun theBrightSpotFollowsThePicture() {
        assertShinesWhereItIsRed("as taken", process(photo(), mirror = false))
        assertShinesWhereItIsRed("mirrored", process(photo(), mirror = true))
        for (o in listOf(ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_ROTATE_270)) {
            assertShinesWhereItIsRed("turned ($o)", process(photo(o), mirror = false))
            assertShinesWhereItIsRed("turned ($o), mirrored", process(photo(o), mirror = true))
        }
    }

    @Test
    fun aFrameDoesNotShine() {
        val frame = designId("winterwald")
        assertTrue("$frame is gone, take another one that covers the lower edge", renderer.listFrames().any { it.id == frame })
        fun gains(frameId: String) = process(photo(ExifInterface.ORIENTATION_ROTATE_180), mirror = false, frame = frameId).gainmap!!.gainmapContents
            .let { map -> (0 until map.width).sumOf { x -> Color.green(map.getPixel(x, map.height - map.height / 12)) } }
        assertTrue("trees in front of a light must darken it", gains(frame) < gains("none") * 0.95)
    }

    @Test
    fun aLookOfTheAppHasNoHdrPart() {
        assertNull(process(photo(), mirror = true, look = PhotoLook.BW_HIGH_CONTRAST).gainmap)
    }

    private companion object {
        const val W = 1600
        const val H = 1200
    }
}
