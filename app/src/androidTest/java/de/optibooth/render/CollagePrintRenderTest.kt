package de.optibooth.render

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import de.optibooth.MainActivity
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_DEFAULT
import de.optibooth.settings.PhotoQuality
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import de.optibooth.render.frame.FrameFit

/**
 * On-device regression for the production collage print pipeline (real Canvas/AndroidSVG/fonts).
 * Renders representative mode/theme combos through [OverlayRenderer.buildCollage] and checks
 * print resolution (≥ MEDIUM), 300 DPI JFIF and decodability. Outputs land in
 * `<external files>/print_test/` for visual review.
 */
class CollagePrintRenderTest {

    private val instr = InstrumentationRegistry.getInstrumentation()
    private val outDir = File(instr.targetContext.getExternalFilesDir(null), "print_test").apply { mkdirs() }
    private var activity: android.app.Activity? = null

    @Before
    fun keepAppInForeground() {
        // Honor PowerGenie freezes the target process during instrumentation unless an activity is visible.
        val intent = Intent(instr.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = runCatching { instr.startActivitySync(intent) }.getOrNull()
    }

    @After
    fun tearDown() {
        activity?.finish()
    }

    private fun photo(name: String): ByteArray = instr.context.assets.open("print_test/$name").use { it.readBytes() }

    @Test
    fun rendersPrintGradeCollagesForAllTemplates() {
        val renderer = OverlayRenderer(instr.targetContext)
        val photos = listOf(photo("photo_a.jpg"), photo("photo_b.jpg"), photo("photo_c.jpg"), photo("photo_d.jpg"))
        val report = StringBuilder()
        for (mode in CaptureMode.entries.filter { it != CaptureMode.SINGLE }) {
            val t0 = SystemClock.elapsedRealtime()
            val bytes = renderer.buildCollage(
                shots = List(mode.photoCount(MOSAIC_GRID_DEFAULT)) { photos[it % photos.size] },
                mode = mode,
                quality = PhotoQuality.LOW, // must be lifted to MEDIUM for print
                mirror = false,
                frameId = "none",
                frameText = "Merry Christmas",
                config = CollageConfig(footerText = "Merry Christmas 2026", maxFileSizeBytes = 512 * 1024)
            )
            val ms = SystemClock.elapsedRealtime() - t0
            val (expW, expH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
            assertEquals("$mode width", expW, b.outWidth)
            assertEquals("$mode height", expH, b.outHeight)
            // JFIF density: units=1 (dpi), 300x300
            assertEquals(1, bytes[13].toInt())
            assertEquals(300, ((bytes[14].toInt() and 0xFF) shl 8) or (bytes[15].toInt() and 0xFF))
            assertEquals(300, ((bytes[16].toInt() and 0xFF) shl 8) or (bytes[17].toInt() and 0xFF))
            // size cap from config is ignored for print masters
            assertTrue("$mode print master must not be size-capped", bytes.size > 512 * 1024)
            val name = "print_${mode.name.lowercase()}.jpg"
            File(outDir, name).writeBytes(bytes)
            val line = "PRINT $name ${b.outWidth}x${b.outHeight} bytes=${bytes.size} ms=$ms"
            Log.i("CollagePrintRenderTest", line)
            report.appendLine(line)
        }
        File(outDir, "report.txt").writeText(report.toString())
    }

    @Test
    fun rendersTemplateThumbnailsForEveryTemplate() {
        val renderer = OverlayRenderer(instr.targetContext)
        for (mode in CaptureMode.entries) {
            val thumb = renderer.buildTemplatePreview(mode, "Merry Christmas", 360, 270)
            assertTrue("$mode thumb fits", thumb.width <= 360 && thumb.height <= 270 && thumb.width >= 64 && thumb.height >= 64)
            File(outDir, "thumb_${mode.ordinal.toString().padStart(2, '0')}_${mode.name.lowercase()}.png").outputStream().use {
                thumb.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            thumb.recycle()
        }
    }

    /** Synthetic transparent 3:2 frame: garland band, corner figure, strip with attached figure, motif row. */
    private fun syntheticFrame(): ByteArray {
        val w = 3000
        val h = 2000
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = android.graphics.Color.rgb(30, 110, 60); c.drawRect(0f, 0f, w - 160f, 90f, p)                  // garland band (separate from the strip)
        p.color = android.graphics.Color.rgb(200, 40, 50); c.drawCircle(300f, 1750f, 160f, p)                  // corner figure
        p.color = android.graphics.Color.rgb(235, 220, 190); c.drawRect(w - 110f, 0f, w.toFloat(), h.toFloat(), p) // right strip
        p.color = android.graphics.Color.rgb(220, 60, 60); c.drawRect(w - 520f, 1300f, w.toFloat(), h.toFloat(), p) // figure on strip
        p.color = android.graphics.Color.rgb(20, 90, 50)
        for (i in 0 until 6) c.drawRect(700f + i * 260f, h - 220f, 860f + i * 260f, h.toFloat(), p)            // motif row
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun adaptiveFramesFitEveryFormatWithoutDistortion() {
        val renderer = OverlayRenderer(instr.targetContext)
        val frame = renderer.importCustomOverlayBytes(syntheticFrame(), "Testrahmen") ?: error("import failed")
        try {
            val adaptive = renderer.loadAdaptiveFrame(frame.id, "") ?: error("decomposition failed")
            val fits = adaptive.parts.map { it.fit }.toSet()
            assertTrue("band detected: $fits", fits.any { it == FrameFit.STRETCH || it == FrameFit.REPEAT })
            assertTrue("row detected: $fits", FrameFit.DISTRIBUTE in fits)
            assertTrue("figures fixed: $fits", FrameFit.FIXED in fits)
            for ((label, w, h) in listOf(Triple("3x2", 1500, 1000), Triple("1x1", 1000, 1000), Triple("3x4", 750, 1000), Triple("9x16", 562, 1000))) {
                val bmp = renderer.renderFrameOverlay(frame.id, w, h, "") ?: error("render $label failed")
                assertEquals(w, bmp.width)
                assertEquals(h, bmp.height)
                // garland reaches both top corners, row reaches the bottom, nothing in the middle
                assertTrue("$label top-left", android.graphics.Color.alpha(bmp.getPixel(2, 2)) > 200)
                assertTrue("$label top-right", android.graphics.Color.alpha(bmp.getPixel(w - 3, 2)) > 200)
                assertEquals("$label center empty", 0, android.graphics.Color.alpha(bmp.getPixel(w / 2, h / 2)))
                File(outDir, "frame_synthetic_$label.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            // collages with frames on every photo (incl. composed templates)
            val photos = listOf(photo("photo_a.jpg"), photo("photo_b.jpg"), photo("photo_c.jpg"), photo("photo_d.jpg"))
            for (mode in listOf(CaptureMode.GRID_4_GOLD, CaptureMode.HERO_POLAROIDS_4, CaptureMode.FILMSTRIP_3)) {
                val bytes = renderer.buildCollage(
                    List(mode.photoCount(MOSAIC_GRID_DEFAULT)) { photos[it % 4] }, mode, PhotoQuality.LOW, false, frame.id, "Merry Christmas",
                    CollageConfig(footerText = "Merry Christmas 2026", framesOnCollages = true)
                )
                File(outDir, "framed_${mode.name.lowercase()}.jpg").writeBytes(bytes)
            }
        } finally {
            renderer.deleteCustomOverlay(frame.id)
        }
    }

    @Test
    fun previewsUserFramesInAllFormats() {
        val renderer = OverlayRenderer(instr.targetContext)
        val frames = renderer.listFrames().filter { it.file != null }
        for (f in frames) {
            val adaptive = renderer.loadAdaptiveFrame(f.id, "") ?: continue
            Log.i("CollagePrintRenderTest", "FRAME ${f.label}: " + adaptive.parts.joinToString { "${it.label}=${it.anchor}/${it.fit}" })
            for ((label, aspect) in listOf("3x2" to 1.5f, "1x1" to 1f, "3x4" to 0.75f, "9x16" to 9f / 16f)) {
                val bmp = renderer.renderFramePreview(f.id, aspect, 600, "", null) ?: continue
                File(outDir, "user_${f.label.replace(Regex("[^\\p{L}\\p{N}]"), "_")}_$label.jpg").outputStream().use {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
                }
                bmp.recycle()
            }
        }
    }

    @Test
    fun rendersMosaicGridLevelsOneToFive() {
        val renderer = OverlayRenderer(instr.targetContext)
        val photos = listOf(photo("photo_a.jpg"), photo("photo_b.jpg"), photo("photo_c.jpg"), photo("photo_d.jpg"))
        for (mode in listOf(CaptureMode.SHAPE_HEART, CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR)) {
            for (grid in 1..5) {
                val needed = mode.photoCount(grid)
                assertEquals(if (grid == 1) 1 else 4, needed)
                val bytes = renderer.buildCollage(
                    photos.take(needed), mode, PhotoQuality.LOW, false, "none", "Merry Christmas",
                    CollageConfig(footerText = "Merry Christmas 2026", mosaicGrid = grid)
                )
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
                val (expW, expH) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
                assertEquals(expW, b.outWidth)
                assertEquals(expH, b.outHeight)
                File(outDir, "mosaic_${mode.name.lowercase()}_raster$grid.jpg").writeBytes(bytes)
            }
        }
    }
}
