package de.optibooth.render

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import de.optibooth.MainActivity
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.MOSAIC_COLUMNS_RANGE
import de.optibooth.settings.Occasion
import de.optibooth.settings.PhotoQuality
import de.optibooth.settings.isComposite
import java.io.File
import java.time.LocalDate
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import de.optibooth.render.frame.FrameFit

/**
 * On-device regression for the production collage print pipeline (real Canvas and fonts).
 * Renders every template through [OverlayRenderer.buildCollage] and checks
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
        for (mode in CaptureMode.entries.filter { it.isComposite }) {
            val t0 = SystemClock.elapsedRealtime()
            val bytes = renderer.buildCollage(
                shots = List(mode.photoCount) { photos[it % photos.size] },
                mode = mode,
                quality = PhotoQuality.LOW, // must be lifted to MEDIUM for print
                mirror = false,
                frameId = "none",
                frameText = "Merry Christmas",
                config = CollageConfig(
                    footerText = "Merry Christmas 2026", maxFileSizeBytes = 512 * 1024,
                    look = CollageLook(CollageStyle.entries[mode.ordinal % CollageStyle.entries.size], Occasion.CHRISTMAS)
                )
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

    private val everyTemplate = CollageChoice.forEditor(Occasion.PARTY).filter { it.isComposite }

    /** One picture per style with all templates side by side: to look at after a change. */
    private fun sheet(name: String, looks: List<CollageLook>, modes: List<CaptureMode>, title: String) {
        val renderer = OverlayRenderer(instr.targetContext)
        val cell = 420
        val sheet = Bitmap.createBitmap(modes.size.coerceAtMost(6) * cell, looks.size * ((modes.size + 5) / 6) * cell, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.rgb(150, 147, 142)) }
        looks.forEachIndexed { row, look ->
            modes.forEachIndexed { i, mode ->
                val picture = renderer.buildTemplatePreview(mode, look, title, cell - 20, cell - 20)
                assertTrue("$mode fits", picture.width <= cell - 20 && picture.height <= cell - 20)
                canvas.drawBitmap(picture, i % 6 * cell + (cell - picture.width) / 2f, (row * ((modes.size + 5) / 6) + i / 6) * cell + (cell - picture.height) / 2f, null)
                picture.recycle()
            }
        }
        File(outDir, "$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sheet.recycle()
    }

    @Test
    fun everyTemplateInEveryStyle() {
        for (style in CollageStyle.entries) sheet("style_${style.name.lowercase()}", listOf(CollageLook(style, Occasion.PARTY)), everyTemplate, "Anna & Ben")
    }

    @Test
    fun everyOccasionInItsColors() {
        for (occasion in Occasion.entries) {
            sheet("occasion_${occasion.name.lowercase()}", listOf(CollageLook(CollageStyle.FESTIVE, occasion)), occasion.motifs + CaptureMode.POLAROID_FAN_3 + CaptureMode.STRIP_3, "Anna & Ben")
        }
    }

    @Test
    fun everyStyleInEveryColor() {
        val modes = listOf(CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.SHAPE_TREE, CaptureMode.MOSAIC_HEART, CaptureMode.MOSAIC_BAUBLE, CaptureMode.MOSAIC_TREE)
        for (style in CollageStyle.entries) sheet("colors_${style.name.lowercase()}", CollageColor.entries.map { CollageLook(style, color = it) }, modes, "Anna & Ben")
    }

    @Test
    fun mosaicsWithEveryNumberOfTiles() {
        val modes = listOf(CaptureMode.MOSAIC_HEART, CaptureMode.MOSAIC_TREE, CaptureMode.MOSAIC_BAUBLE)
        sheet("tiles", MOSAIC_COLUMNS_RANGE.map { CollageLook(CollageStyle.MAGAZINE, mosaicColumns = it) }, modes, "Anna & Ben")
    }

    @Test
    fun titlesOfAnyLength() {
        val looks = CollageStyle.entries.map { CollageLook(it, Occasion.WEDDING) }
        val modes = listOf(CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.HERO_POLAROIDS_4, CaptureMode.SHAPE_RINGS, CaptureMode.SHAPE_BAUBLE, CaptureMode.STORY_3)
        sheet("title_none", looks, modes, "")
        sheet("title_long", looks, modes, "Goldene Hochzeit von Wilhelmine und Friedrich-Karl")
        sheet("templates_of_older_versions", looks.take(3), listOf(CaptureMode.COLLAGE_2, CaptureMode.COLLAGE_3, CaptureMode.COLLAGE_4, CaptureMode.COLLAGE_5, CaptureMode.RECAP_YEAR_6, CaptureMode.RECAP_GRID_9), "Anna & Ben")
    }

    /** Letters like g, p and y must not reach into the date, and the date must not slip onto a photo. */
    @Test
    fun theDateKeepsClearOfTheTitle() {
        val lettering = CollageLettering(CollageFonts { Typeface.createFromAsset(instr.targetContext.assets, it) })
        val day = LocalDate.of(2026, 12, 30)
        val problems = ArrayList<String>()
        for (mode in everyTemplate) for (style in CollageStyle.entries) {
            val arrangement = CollageTemplates.of(mode)
            val spec = CollageStyles.of(arrangement, CollageLook(style))
            if (spec.date == null) continue
            val (w, h) = CollageLayout.computeCanvasSize(mode, PhotoQuality.MEDIUM)
            val slots = CollageLayout.slots(mode, style, w, h, hasTitle = true)
            val scene = CollageScene(Canvas(), w, h, arrangement, spec, slots, CollageLayout.frame(arrangement, style, w, h, true), style)
            val unit = w / arrangement.width
            val size = arrangement.titleIn(style).size * unit
            for (title in listOf("Our party 2026", "Happy Birthday", "Jürgen & Peggy", "Goldene Hochzeit von Wilhelmine und Friedrich-Karl Jäger")) {
                val lines = checkNotNull(lettering.layout(scene, title, day, Locale.GERMANY)).lines
                val date = outline(lines.last(), 0f)
                // The title moved down a little: even then the two do not touch.
                val touches = lines.dropLast(1).any { line ->
                    outline(line, spec.title.rotation).run { offset(0f, size * 0.03f); op(date, Path.Op.INTERSECT) && !isEmpty }
                }
                if (touches) problems += "$mode/$style \"$title\": the date touches the title"
                val box = RectF().also { date.computeBounds(it, true) }
                if (box.bottom > h - size * 0.1f) problems += "$mode/$style \"$title\": the date leaves the paper"
                if (slots.any { it.shape == PhotoShape.RECT && RectF.intersects(box, RectF(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())) }) {
                    problems += "$mode/$style \"$title\": the date lies on a photo"
                }
            }
            val place = arrangement.titleIn(style)
            val plain = checkNotNull(lettering.layout(scene, "Lena & Tom", day, Locale.GERMANY)).lines.last()
            val usual = (place.baseline + place.size * if (arrangement.isFilm(style)) 0.72f else 0.50f) * unit
            if (kotlin.math.abs(plain.baseline - usual) > 1f) problems += "$mode/$style: the date moved although nothing of the title reaches down"
        }
        assertTrue("See CollageLettering.layout and the title places in CollageTemplates:\n" + problems.joinToString("\n"), problems.isEmpty())
        val looks = CollageStyle.entries.map { CollageLook(it, Occasion.PARTY) }
        sheet("title_descenders", looks, listOf(CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.HERO_POLAROIDS_4, CaptureMode.SHAPE_STAR, CaptureMode.POLAROID_4, CaptureMode.STORY_3), "Our party, July 2026")
    }

    private fun outline(line: CollageLettering.Line, rotation: Float) = Path().apply {
        val width = line.paint.measureText(line.text)
        val left = Paint(line.paint).apply { textAlign = Paint.Align.LEFT }
        left.getTextPath(line.text, 0, line.text.length, line.x - width / 2f, line.baseline, this)
        transform(Matrix().apply { setRotate(rotation, line.x, line.baseline) })
    }

    /** The live image shines through the holes: they must have the outline of the photo and nothing else. */
    @Test
    fun theStageHasAHoleForEveryPhoto() {
        val renderer = OverlayRenderer(instr.targetContext)
        for (mode in everyTemplate) for (style in CollageStyle.entries) {
            val stage = renderer.buildCollageBase(emptyList(), mode, 600, 600, false, "none", "Anna & Ben", CollageConfig(footerText = "Anna & Ben", look = CollageLook(style)))
            val bitmap = checkNotNull(stage.bitmap)
            assertEquals("$mode/$style", (0 until mode.photoCount).toSet(), stage.slotRects.map { it.shotIndex }.toSet())
            for (slot in stage.slotRects) {
                // Above the middle: cards of other photos may lie on the lower half.
                val y = slot.top + slot.height * 2 / 5
                // Tiles at the edge of a mosaic show only a part.
                if (!ShapeOutline.contains(slot.outline(), (slot.left + slot.right) / 2f, y.toFloat())) continue
                assertEquals("$mode/$style photo ${slot.shotIndex}", 0, Color.alpha(bitmap.getPixel((slot.left + slot.right) / 2, y)))
            }
            for ((x, y) in listOf(0 to 0, bitmap.width - 1 to bitmap.height - 1)) assertEquals("$mode/$style paper", 255, Color.alpha(bitmap.getPixel(x, y)))
            bitmap.recycle()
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
            for (mode in listOf(CaptureMode.POLAROID_4, CaptureMode.HERO_POLAROIDS_4, CaptureMode.STRIP_3)) {
                val bytes = renderer.buildCollage(
                    List(mode.photoCount) { photos[it % 4] }, mode, PhotoQuality.LOW, false, frame.id, "Merry Christmas",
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
}
