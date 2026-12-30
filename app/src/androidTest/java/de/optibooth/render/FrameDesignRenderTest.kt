package de.optibooth.render

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.optibooth.MainActivity
import de.optibooth.render.frame.FramePlan
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

/** The app's frames through the real renderer; sheets for a look at them go to `print_test/`. */
@RunWith(AndroidJUnit4::class)
class FrameDesignRenderTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val outDir = File(instr.targetContext.getExternalFilesDir(null), "print_test").apply { mkdirs() }
    private val renderer = OverlayRenderer(instr.targetContext)
    private val designs by lazy { renderer.listFrames().filter { it.isDesign } }

    private var activity: Activity? = null

    @Before
    fun keepAppInForeground() {
        // Honor PowerGenie freezes the target process during instrumentation unless an activity is visible.
        activity = runCatching { instr.startActivitySync(Intent(instr.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.getOrNull()
    }

    @After
    fun tearDown() {
        activity?.finish()
    }

    private fun jpeg(w: Int, h: Int): ByteArray {
        val bmp = SamplePhotos { instr.targetContext.assets }.photo(0, w, h)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    private fun framed(id: String, photo: ByteArray, title: String): Bitmap =
        renderer.processSinglePhoto(photo, mirror = false, frameId = id, quality = PhotoQuality.LOW, frameText = title).let { BitmapFactory.decodeByteArray(it, 0, it.size) }

    @Test
    fun everyDesignInEveryFormat() {
        val cell = 480
        designs.chunked(12).forEachIndexed { page, some ->
            val sheet = Bitmap.createBitmap(cell * 6, 330 * some.size.let { (it + 1) / 2 }, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet).apply { drawColor(Color.rgb(200, 196, 190)) }
            some.forEachIndexed { i, d ->
                var x = i % 2 * cell * 3f
                for ((w, h) in listOf(1500 to 1000, 1000 to 1500, 1000 to 1000)) {
                    val bmp = framed(d.id, jpeg(w, h), "Unsere Hochzeit 2026")
                    assertEquals("${d.id}: format", w / h.toFloat(), bmp.width / bmp.height.toFloat(), 0.01f)
                    val s = 320f / bmp.height
                    canvas.drawBitmap(bmp, null, RectF(x, i / 2 * 330f, x + bmp.width * s, i / 2 * 330f + 320f), Paint(Paint.FILTER_BITMAP_FLAG))
                    x += bmp.width * s + 10f
                    bmp.recycle()
                }
            }
            File(outDir, "designs_$page.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            sheet.recycle()
        }
    }

    @Test
    fun theOpeningShowsThePhotoAndNothingElse() {
        for (d in designs) for (aspect in listOf(1.5f, 0.667f, 1f)) {
            val plan = renderer.framePlan(d.id, aspect, "")
            val w = if (plan.aspect >= 1f) 600 else (600 * plan.aspect).toInt()
            val h = (w / plan.aspect).toInt()
            val overlay = renderer.renderFrameOverlay(d.id, w, h, "Anna & Ben") ?: error("${d.id} was not drawn")
            val x = ((plan.window.left + plan.window.right) / 2f * w).toInt()
            val y = ((plan.window.top + plan.window.bottom) / 2f * h).toInt()
            assertEquals("${d.id} at $aspect covers the middle of the photo", 0, Color.alpha(overlay.getPixel(x, y)))
            if (!plan.window.isFull) {
                val (l, t, r, b) = plan.photoRect(0f, 0f, w.toFloat(), h.toFloat())
                val outside = (0 until w).flatMap { i -> listOf(i to 1, i to h - 2) }.filter { (px, py) -> px < l - 2 || px > r + 2 || py < t - 2 || py > b + 2 }
                assertTrue("${d.id} at $aspect: paper with holes", outside.all { (px, py) -> Color.alpha(overlay.getPixel(px, py)) > 250 })
            }
            overlay.recycle()
        }
    }

    @Test
    fun framedPhotosLieInCollages() {
        val photos = List(4) { i ->
            val bmp = SamplePhotos { instr.targetContext.assets }.photo(i, 1500, 1000)
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        }
        for (mode in listOf(CaptureMode.POLAROID_4, CaptureMode.HERO_POLAROIDS_4, CaptureMode.STRIP_3)) for (style in listOf(CollageStyle.MAGAZINE, CollageStyle.ANALOG)) {
            for (id in listOf("design_party", "design_hochzeit", "design_silvester")) {
                val bytes = renderer.buildCollage(
                    List(mode.photoCount) { photos[it % 4] }, mode, PhotoQuality.LOW, false, id, "Anna & Ben",
                    CollageConfig(footerText = "Anna & Ben", framesOnCollages = true, look = CollageLook(style))
                )
                File(outDir, "in_${mode.name.lowercase()}_${style.name.lowercase()}_${id.removePrefix("design_")}.jpg").writeBytes(bytes)
            }
        }
    }

    @Test
    fun anUploadedFrameWithAnOpeningTakesThePhotoIntoIt() {
        val png = Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888)
        Canvas(png).apply {
            drawColor(Color.rgb(30, 80, 60))
            drawRect(150f, 100f, 1350f, 760f, Paint().apply { blendMode = android.graphics.BlendMode.CLEAR })
            drawText("Our party", 750f, 920f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 110f; textAlign = Paint.Align.CENTER })
        }
        val id = renderer.importCustomOverlayBytes(ByteArrayOutputStream().also { png.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), "Karte")!!.id
        try {
            val plan = renderer.framePlan(id, 1.5f, "")
            assertTrue("opening found: $plan", abs(plan.window.left - 0.1f) < 0.01f && abs(plan.window.bottom - 0.76f) < 0.01f)
            assertEquals("a tall photo would lose too much", FramePlan.over(0.667f), renderer.framePlan(id, 0.667f, ""))
            val out = framed(id, jpeg(1500, 1000), "")
            File(outDir, "custom_opening.jpg").outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            assertTrue("paper stays", Color.green(out.getPixel(out.width / 2, out.height - 20)) in 60..100)

            val tall = framed(id, jpeg(1000, 1500), "")
            File(outDir, "custom_opening_tall.jpg").outputStream().use { tall.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            fun isPaper(x: Int, y: Int) = tall.getPixel(x, y).let { Color.green(it) in 60..100 && Color.red(it) < 60 }
            for (i in 1..19) {
                val x = tall.width * i / 20
                val y = tall.height * i / 20
                assertTrue("closed all around at $i/20", isPaper(x, 12) && isPaper(x, tall.height - 12) && isPaper(12, y) && isPaper(tall.width - 12, y))
            }
            assertTrue("the photo is seen, not the border", !isPaper(tall.width / 2, tall.height / 2))
        } finally {
            renderer.deleteCustomOverlay(id)
        }
    }

    @Test
    fun aPictureThatWouldHideEveryPhotoIsNoFrame() {
        val opaque = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        for (format in listOf(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG)) {
            assertEquals(null, renderer.importCustomOverlayBytes(ByteArrayOutputStream().also { opaque.compress(format, 100, it) }.toByteArray(), "Opaque"))
        }
    }

    @Test
    fun drawingIsFastEnoughForTheViewfinder() {
        val slow = designs.associate { d ->
            renderer.renderFrameOverlay(d.id, 1600, 1066, "Anna & Ben")?.recycle()
            val t = System.nanoTime()
            renderer.renderFrameOverlay(d.id, 1600, 1066, "Anna & Ben")?.recycle()
            d.id to (System.nanoTime() - t) / 1_000_000
        }.filterValues { it > 400 }
        android.util.Log.i("FrameDesignRenderTest", "slow=$slow")
        assertTrue("ms per overlay: $slow", slow.isEmpty())
    }
}
