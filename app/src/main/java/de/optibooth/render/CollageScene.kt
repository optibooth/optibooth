package de.optibooth.render

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CollageStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.tan

/** What the parts of one render have in common. */
internal class CollageScene(
    val canvas: Canvas,
    val outW: Int,
    val outH: Int,
    val arrangement: Arrangement,
    val spec: StyleSpec,
    val slots: List<SlotRect>,
    val frame: CollageLayout.Frame,
    val style: CollageStyle
) {
    val w = outW.toFloat()
    val h = outH.toFloat()
    val isFilm = arrangement.isFilm(style)

    fun edgeOf(s: SlotRect): PhotoEdge = when {
        s.shape != PhotoShape.RECT -> spec.motif
        arrangement.photos.firstOrNull { it.shot == s.shotIndex }?.kind == Place.Kind.CARD && s.isCard -> spec.card
        else -> spec.print
    }
}

internal class CollageFonts(private val load: (String) -> Typeface?) {
    fun get(font: CollageFont): Typeface = load(font.asset) ?: Typeface.create(Typeface.SERIF, Typeface.NORMAL)
}

/** Title and date. */
internal class CollageLettering(private val fonts: CollageFonts) {

    class Line(val text: String, val x: Float, val baseline: Float, val paint: Paint)
    class Layout(val lines: List<Line>, val rotation: Float, val bounds: RectF)

    fun layout(scene: CollageScene, title: String, date: LocalDate, locale: Locale): Layout? {
        if (title.isEmpty()) return null
        val place = scene.arrangement.titleIn(scene.style)
        val spec = scene.spec.title
        val unit = scene.w / scene.arrangement.width
        val x = place.x * unit
        val maxW = place.maxWidth * unit
        val size = place.size * unit
        val paint = paint(spec.font, size * spec.size, spec.color)
        val full = paint.measureText(title)
        val halves = if (full * MIN_SHRINK > maxW) split(title, paint) else null
        val lines = ArrayList<Line>()
        var last = place.baseline * unit
        if (halves == null) {
            if (full > maxW) paint.textSize *= maxW / full
            lines += Line(title, x, last, paint)
        } else {
            paint.textSize *= TWO_LINES
            val widest = halves.maxOf(paint::measureText)
            if (widest > maxW) paint.textSize *= maxW / widest
            last += size * 0.32f
            lines += Line(halves[0], x, last - size * 0.72f, paint)
            lines += Line(halves[1], x, last, paint)
        }
        scene.spec.date?.let { d ->
            val datePaint = paint(d.font, size * d.size, d.color).apply { letterSpacing = d.tracking }
            val text = text(date, d.format, locale)
            val width = datePaint.measureText(text)
            if (width > maxW) datePaint.textSize *= maxW / width
            val usual = last + size * if (d.format == DateLine.Format.STAMP) 0.72f else 0.50f
            // Letters like g, p and y reach further down, and a tilted title does so on one side.
            val slope = tan(Math.toRadians(abs(spec.rotation).toDouble())).toFloat() * datePaint.measureText(text) / 2f
            val clear = last + ink(lines.last()).bottom + slope + size * DATE_GAP - ink(Line(text, x, 0f, datePaint)).top
            lines += Line(text, x, maxOf(usual, clear), datePaint)
        }
        val half = lines.maxOf { it.paint.measureText(it.text) } / 2f
        return Layout(lines, spec.rotation, RectF(x - half, lines.first().baseline - size, x + half, lines.last().baseline + size * 0.15f))
    }

    fun draw(canvas: Canvas, layout: Layout) = layout.lines.forEachIndexed { i, line ->
        canvas.save()
        if (i == 0 || line.paint === layout.lines[0].paint) canvas.rotate(layout.rotation, line.x, line.baseline)
        canvas.drawText(line.text, line.x, line.baseline, line.paint)
        canvas.restore()
    }

    /** What the letters cover, from the baseline: not rounded, or the date would jump in small previews. */
    private fun ink(line: Line): RectF {
        val path = Path().also { line.paint.getTextPath(line.text, 0, line.text.length, 0f, 0f, it) }
        return RectF().also { path.computeBounds(it, true) }
    }

    private fun paint(font: CollageFont, size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = fonts.get(font)
        textSize = size
        textAlign = Paint.Align.CENTER
        this.color = color
    }

    /** Two lines of about the same width; null for a single word. */
    private fun split(text: String, paint: Paint): List<String>? {
        val words = text.split(Regex("\\s+"))
        if (words.size < 2) return null
        return (1 until words.size).map { listOf(words.take(it).joinToString(" "), words.drop(it).joinToString(" ")) }
            .minBy { it.maxOf(paint::measureText) }
    }

    companion object {
        /** A title is made smaller down to this before it takes two lines. */
        private const val MIN_SHRINK = 0.62f
        private const val TWO_LINES = 0.70f

        /** Paper between the lowest letter of the title and the date, relative to the size of the title. */
        private const val DATE_GAP = 0.06f

        fun text(date: LocalDate, format: DateLine.Format, locale: Locale): String = when (format) {
            DateLine.Format.NUMBERS -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date).uppercase(locale)
            DateLine.Format.WORDS -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(date)
            DateLine.Format.CAPITALS -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(date).uppercase(locale)
            DateLine.Format.STAMP -> "'%02d %02d %02d".format(Locale.ROOT, date.year % 100, date.monthValue, date.dayOfMonth)
        }
    }
}

/** Everything on a collage that is neither photo nor text. */
internal class MotifPainter(private val fonts: CollageFonts) {

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun stroke(color: Int, width: Float) = fill(color).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    /** [text]: kept free of confetti. */
    fun drawPaper(scene: CollageScene, text: RectF?) = with(scene) {
        when (spec.scene) {
            StyleSpec.Scene.FOREST -> ForestScene.drawBack(canvas, w, h, spec.forest)
            else -> canvas.drawColor(spec.paper)
        }
        if (spec.grain > 0) {
            PrintRender.texture(canvas, RectF(0f, 0f, w, h), 0f, PrintRender.grainTile(), (maxOf(w, h) / 3840f).coerceIn(0.2f, 2f), PrintRender.Blend.OVERLAY, spec.grain)
        }
        if (isFilm) drawSprockets(this)
        if (spec.scene == StyleSpec.Scene.CONFETTI) drawConfetti(this, text)
    }

    fun drawBehind(scene: CollageScene) = with(scene) {
        when (arrangement.motif) {
            Motif.MOSAIC -> drawSilhouette(this)
            Motif.TREE -> drawPhotoTree(this)
            Motif.BAUBLES -> slots.forEach { drawBaubleCap(this, it) }
            Motif.BALLOONS -> drawStrings(this)
            Motif.NONE, Motif.RINGS, Motif.COUNTDOWN -> Unit
        }
    }

    /** Right after the photo: covered by the photos on top of it. */
    fun drawOnPhoto(scene: CollageScene, s: SlotRect) {
        when (scene.arrangement.motif) {
            Motif.RINGS -> drawRing(scene, s)
            Motif.COUNTDOWN -> drawNumber(scene, s)
            else -> Unit
        }
    }

    fun drawFront(scene: CollageScene) = with(scene) {
        if (arrangement.motif == Motif.RINGS) linkRings(this)
        if (spec.scene == StyleSpec.Scene.FOREST) ForestScene.drawFront(canvas, outW, outH, arrangement.trees, slots, spec.forest)
    }

    // ------------------------------------------------------------------ edges

    /** Card, white border or outline under the photo in [s]; the canvas is rotated already. */
    fun drawEdge(scene: CollageScene, s: SlotRect, edge: PhotoEdge) = with(scene) {
        val color = edge.color(s.shotIndex)
        if (s.shape == PhotoShape.RECT) {
            if (!s.isCard) return@with
            val b = s.cardBounds()
            val rect = RectF(b[0], b[1], b[2], b[3])
            val radius = if (edge.radius > 0f) frame.len(edge.radius) + s.cardSide else frame.len(4f)
            if (edge.shadow) shadow(this) { canvas.drawRoundRect(rect, radius, radius, it) }
            canvas.drawRoundRect(rect, radius, radius, fill(color))
        } else {
            // The balloons need their skin, and rings bring an edge of their own.
            val side = when {
                arrangement.motif == Motif.RINGS || arrangement.motif == Motif.MOSAIC -> 0f
                arrangement.motif == Motif.BALLOONS && edge.side == 0f -> BALLOON_SKIN
                else -> edge.side
            }
            if (side == 0f) return@with
            val skin = if (edge.side == 0f) BARE_BALLOON else color
            val path = ShapeOutline.path(s.outline())
            outlined(this, path, skin, frame.len(side), edge.shadow)
        }
    }

    private fun outlined(scene: CollageScene, path: Path, color: Int, side: Float, shadow: Boolean) = with(scene) {
        if (shadow) shadow(this) { p ->
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = side * 2
            canvas.drawPath(path, p)
        }
        canvas.drawPath(path, fill(color))
        canvas.drawPath(path, stroke(color, side * 2))
    }

    private fun shadow(scene: CollageScene, draw: (Paint) -> Unit) = with(scene) {
        canvas.save()
        canvas.translate(0f, frame.len(12f))
        draw(fill(Color.argb(77, 0, 0, 0)).apply { maskFilter = BlurMaskFilter(frame.len(26f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL) })
        canvas.restore()
    }

    fun drawTape(scene: CollageScene, s: SlotRect, edge: PhotoEdge) {
        val color = edge.tape ?: return
        if (!s.isCard) return
        val canvas = scene.canvas
        val b = s.cardBounds()
        val cx = (b[0] + b[2]) / 2f
        val len = s.width * 0.34f
        canvas.save()
        canvas.rotate(if (s.rotationDeg >= 0f) -3f else 4f, cx, b[1])
        canvas.drawRect(cx - len / 2f, b[1] - len * 0.16f, cx + len / 2f, b[1] + len * 0.14f, fill(color))
        canvas.restore()
    }

    // ------------------------------------------------------------------ paper

    private fun drawSprockets(scene: CollageScene) = with(scene) {
        val hole = fill(argb(239, 228, 208))
        val u = w / arrangement.width
        var y = 24f * u
        while (y < h) {
            for (x in floatArrayOf(16f, arrangement.width - 46f)) {
                canvas.drawRoundRect(x * u, y, (x + 30f) * u, y + 38f * u, 7f * u, 7f * u, hole)
            }
            y += 62f * u
        }
    }

    /** Large flat pieces with room between them; none is cut by a photo or runs into the text. */
    private fun drawConfetti(scene: CollageScene, text: RectF?) = with(scene) {
        val u = min(w, h) / 1000f
        val rnd = Random(11L)
        val placed = ArrayList<FloatArray>()
        val wanted = (CONFETTI_PER_SQUARE * (w * h) / (u * u * 1_000_000f)).toInt()
        val box = arrangement.motifBox?.let { RectF(frame.x(it.left), frame.y(it.top), frame.x(it.right), frame.y(it.bottom)) }
        repeat(wanted * 60) {
            if (placed.size >= wanted) return@repeat
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val margin = 36f * u
            if (text != null && x > text.left - margin && x < text.right + margin && y > text.top - margin && y < text.bottom + margin) return@repeat
            if (box != null && box.contains(x, y)) return@repeat
            if (slots.any { CollageLayout.covers(it, x, y, margin) }) return@repeat
            if (placed.any { hypot(x - it[0], y - it[1]) < 100f * u }) return@repeat
            placed += floatArrayOf(x, y)
            val color = spec.confetti[rnd.nextInt(spec.confetti.size)]
            val r = (15f + rnd.nextFloat() * 14f) * u
            canvas.save()
            canvas.rotate(rnd.nextFloat() * 360f, x, y)
            when (placed.size % 4) {
                0 -> canvas.drawCircle(x, y, r * 0.7f, fill(color))
                1 -> canvas.drawArc(x - r, y - r, x + r, y + r, 180f, 180f, true, fill(color))
                2 -> canvas.drawRoundRect(x - r * 1.1f, y - r * 0.28f, x + r * 1.1f, y + r * 0.28f, r * 0.28f, r * 0.28f, fill(color))
                else -> canvas.drawPath(Path().apply {
                    moveTo(x - r * 1.3f, y)
                    rQuadTo(r * 0.65f, -r, r * 1.3f, 0f)
                    rQuadTo(r * 0.65f, r, r * 1.3f, 0f)
                }, stroke(color, r * 0.42f))
            }
            canvas.restore()
        }
    }

    // ------------------------------------------------------------------ motifs

    /** What holds the tiles of a mosaic together, with what makes it a bauble or a Christmas tree. */
    private fun drawSilhouette(scene: CollageScene) = with(scene) {
        val s = slots.first()
        val m = s.mosaic ?: return@with
        val (l, t, r, b) = m.map(Int::toFloat)
        val edge = spec.motif
        if (edge.side > 0f) outlined(this, ShapeOutline.path(ShapeOutline.of(s.shape, l, t, r, b)), spec.print.color(0), frame.len(edge.side), edge.shadow)
        when (s.shape) {
            PhotoShape.CIRCLE -> drawCap(this, (l + r) / 2f, t, 1.5f)
            PhotoShape.TREE -> drawTreeTop(this, (l + r) / 2f, t)
            else -> Unit
        }
    }

    private fun drawTreeTop(scene: CollageScene, x: Float, y: Float) = with(scene) {
        val r = frame.len(62f)
        canvas.drawPath(ShapeOutline.path(ShapeOutline.of(PhotoShape.STAR, x - r, y - r, x + r, y + r)), fill(argb(210, 175, 106)))
    }

    private fun drawPhotoTree(scene: CollageScene) = with(scene) {
        val top = frame.y(250f)
        val base = frame.y(1440f)
        val tree = ForestScene.Tree(spec.tree, frame.x(600f) / w, base / h, (base - top) / h, slim = 0.84f)
        ForestScene.drawTree(canvas, w, h, tree, shadowAlpha = if (spec.motif.shadow) 60 else 0, snow = spec.snowyTree, colors = spec.forest)
        drawTreeTop(this, frame.x(600f), frame.y(262f))
    }

    private fun drawBaubleCap(scene: CollageScene, s: SlotRect) = drawCap(scene, (s.left + s.right) / 2f, s.top.toFloat(), 1f)

    /** Cap, ring and thread of a bauble whose photo begins at [y]. */
    private fun drawCap(scene: CollageScene, x: Float, y: Float, size: Float) = with(scene) {
        fun len(units: Float) = frame.len(units * size)
        val top = y - len(40f)
        canvas.drawLine(x, 0f, x, top - len(27f), stroke(spec.line, len(4f)))
        canvas.drawCircle(x, top - len(12f), len(15f), stroke(spec.line, len(6f)))
        canvas.drawRoundRect(x - len(34f), top, x + len(34f), top + len(48f), len(8f), len(8f), fill(spec.line))
    }

    private fun drawStrings(scene: CollageScene) = with(scene) {
        val knotX = frame.x(600f)
        val knotY = frame.y(1470f)
        for (s in slots) {
            val x = (s.left + s.right) / 2f
            val skin = if (spec.motif.side == 0f) BARE_BALLOON else spec.motif.color(s.shotIndex)
            canvas.drawPath(Path().apply {
                moveTo(x, s.bottom + frame.len(30f))
                quadTo(x, s.bottom + frame.len(260f), knotX, knotY)
            }, stroke(if (spec.motif.side == 0f) BARE_BALLOON else spec.line, frame.len(4f)))
            val knot = Path().apply {
                moveTo(x, s.bottom.toFloat())
                rLineTo(-frame.len(26f), frame.len(40f))
                rQuadTo(frame.len(26f), -frame.len(12f), frame.len(52f), 0f)
                close()
            }
            canvas.drawPath(knot, fill(skin))
            canvas.drawPath(knot, stroke(skin, frame.len(8f)))
        }
    }

    private fun drawRing(scene: CollageScene, s: SlotRect) = with(scene) {
        val x = (s.left + s.right) / 2f
        val y = (s.top + s.bottom) / 2f
        canvas.drawCircle(x, y, s.width / 2f, stroke(argb(210, 175, 106), frame.len(RING)))
        canvas.drawCircle(x, y, s.width / 2f + frame.len(9f), stroke(argb(241, 221, 174), frame.len(5f)))
    }

    /** At the lower crossing the first ring lies on top: they hold each other. */
    private fun linkRings(scene: CollageScene) = with(scene) {
        val (first, second) = slots.sortedBy { it.left }
        val x = (second.left + second.right) / 2f
        val y = (second.top + second.bottom) / 2f
        val r = second.width / 2f
        val band = frame.len(RING / 2f + 2f)
        canvas.save()
        canvas.clipRect(0f, y, w, h)
        canvas.clipPath(Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addCircle(x, y, r + band, Path.Direction.CW)
            addCircle(x, y, r - band, Path.Direction.CW)
        })
        drawRing(this, first)
        canvas.restore()
    }

    private fun drawNumber(scene: CollageScene, s: SlotRect) = with(scene) {
        val x = s.left + s.width * 0.16f
        val y = s.top + s.height * 0.87f
        canvas.drawCircle(x, y, frame.len(88f), fill(spec.paper))
        val paint = fill(if (spec.confetti.isEmpty()) spec.title.color else spec.motif.color(s.shotIndex)).apply {
            typeface = fonts.get(spec.title.font)
            textSize = frame.len(185f)
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "lnum"
        }
        canvas.drawText("${slots.size - s.shotIndex}", x, y - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    private companion object {
        const val RING = 30f
        const val BALLOON_SKIN = 13f
        const val CONFETTI_PER_SQUARE = 34f
        val BARE_BALLOON = argb(201, 187, 168)
    }
}
