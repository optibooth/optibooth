package de.optibooth.render.frame

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import com.caverock.androidsvg.PreserveAspectRatio
import com.caverock.androidsvg.SVG
import de.optibooth.render.CollageFont
import de.optibooth.render.CollageLettering
import de.optibooth.render.DateLine
import de.optibooth.settings.Occasion
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.Locale

/**
 * A frame that ships with the app, as plain data: `assets/frames/designs.json` and one drawing per
 * format. Built by `store/frames/build.py`; a new frame needs no code.
 */
@Serializable
internal data class FrameDesign(
    val id: String,
    /** Display name per language code; English is mandatory. */
    val labels: Map<String, String>,
    /** Events it suits, the one it was made for first. */
    val occasions: List<Occasion>,
    val layouts: Map<FrameFormat, FrameArtwork>
) {
    fun label(locale: Locale): String = labels[locale.language] ?: labels.getValue("en")
    fun file(format: FrameFormat): String = "${FrameDesigns.DIR}/${id.removePrefix(FrameDesigns.PREFIX)}_${format.name.lowercase()}.svg"
}

/** The formats every design is drawn in, in units of its drawing. */
@Serializable
internal enum class FrameFormat(val width: Float, val height: Float) {
    WIDE(1800f, 1200f), TALL(1200f, 1800f), SQUARE(1200f, 1200f);

    val aspect: Float get() = width / height

    companion object {
        fun closest(aspect: Float): FrameFormat = entries[FramePlan.closest(aspect, entries.map { it.aspect })]
    }
}

@Serializable
internal data class FrameArtwork(
    /** x, y, width, height of the opening for the photo; null: the photo fills the picture. */
    val window: List<Float>? = null,
    val texts: List<FrameText> = emptyList()
) {
    fun plan(format: FrameFormat) = FramePlan(
        format.aspect,
        window?.let { (x, y, w, h) -> FrameWindow(x / format.width, y / format.height, (x + w) / format.width, (y + h) / format.height) } ?: FrameWindow.FULL
    )
}

/** One line of live text: [x] and baseline [y] in units of the drawing; longer texts shrink to [width]. */
@Serializable
internal data class FrameText(
    val kind: Kind,
    val font: CollageFont,
    val size: Float,
    val color: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val anchor: Anchor = Anchor.middle,
    val tracking: Float = 0f,
    val rotate: Float = 0f,
    val caps: Boolean = false,
    val glow: String? = null,
    val format: DateLine.Format? = null
) {
    enum class Kind { TITLE, GREETING, YEAR, DATE }

    @Suppress("EnumEntryName", "ktlint:standard:enum-entry-name-case") // as in SVG
    enum class Anchor { start, middle, end }

    fun content(title: String, date: LocalDate, locale: Locale): String {
        val text = when (kind) {
            Kind.TITLE -> title.trim()
            Kind.GREETING -> title.trim().replace(YEAR_AT_END, "").trim()
            Kind.YEAR -> YEAR_AT_END.find(title.trim())?.value?.trim() ?: date.year.toString()
            Kind.DATE -> CollageLettering.text(date, format ?: DateLine.Format.WORDS, locale)
        }
        return if (caps) text.uppercase(locale) else text
    }

    private companion object {
        val YEAR_AT_END = Regex("""\s*\b(19|20)\d{2}$""")
    }
}

internal class FrameDesigns(private val assets: () -> AssetManager, private val typeface: (String) -> Typeface?) {

    val all: List<FrameDesign> by lazy { parse(assets().open(MANIFEST).use { it.reader().readText() }) }
    private val byId by lazy { all.associateBy { it.id } }

    /** Parsed drawings; only used under the lock of the entry, AndroidSVG keeps state while it renders. */
    private val drawings = object : LruCache<String, SVG>(DRAWINGS) {}

    fun find(id: String): FrameDesign? = byId[id]

    /** Draws paper, decoration and text of [design] into [dst]; the opening stays untouched. Blank [title]: no text at all. */
    fun draw(canvas: Canvas, design: FrameDesign, dst: RectF, title: String, date: LocalDate, locale: Locale = Locale.getDefault()) {
        val format = FrameFormat.closest(dst.width() / dst.height())
        val svg = drawing(design.file(format))
        canvas.save()
        canvas.clipRect(dst) // the drawings run over their edge
        synchronized(svg) { svg.renderToCanvas(canvas, dst) }
        if (title.isBlank()) return canvas.restore()
        canvas.translate(dst.left, dst.top)
        canvas.scale(dst.width() / format.width, dst.height() / format.height)
        for (t in design.layouts.getValue(format).texts) drawText(canvas, t, t.content(title, date, locale))
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, t: FrameText, text: String) {
        if (text.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = typeface(t.font.asset)
            textSize = t.size
            color = t.color.toArgb()
            letterSpacing = t.tracking
            textAlign = when (t.anchor) {
                FrameText.Anchor.start -> Paint.Align.LEFT
                FrameText.Anchor.middle -> Paint.Align.CENTER
                FrameText.Anchor.end -> Paint.Align.RIGHT
            }
        }
        val w = paint.measureText(text)
        if (w > t.width) paint.textSize *= t.width / w
        canvas.save()
        if (t.rotate != 0f) canvas.rotate(t.rotate, t.x, t.y)
        t.glow?.let { paint.setShadowLayer(paint.textSize * GLOW, 0f, 0f, it.toArgb()) }
        canvas.drawText(text, t.x, t.y, paint)
        canvas.restore()
    }

    private fun drawing(file: String): SVG = drawings.get(file) ?: assets().open(file).use(SVG::getFromInputStream).apply {
        setDocumentWidth("100%")
        setDocumentHeight("100%")
        // Slots and screens round to whole pixels: without this a hairline of the photo shows at the edge.
        setDocumentPreserveAspectRatio(PreserveAspectRatio.STRETCH)
    }.also { drawings.put(file, it) }

    companion object {
        const val DIR = "frames"
        const val MANIFEST = "$DIR/designs.json"

        /** Ids are stored in settings, profiles and recipes: never rename one. */
        const val PREFIX = "design_"
        private const val DRAWINGS = 6
        private const val GLOW = 0.13f

        fun parse(json: String): List<FrameDesign> = Json.decodeFromString(json)

        private fun String.toArgb(): Int = (0xFF shl 24) or removePrefix("#").toInt(16)
    }
}
