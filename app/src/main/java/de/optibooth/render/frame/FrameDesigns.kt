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
import de.optibooth.render.CollageStyles
import de.optibooth.render.ColorMath
import de.optibooth.render.DateLine
import de.optibooth.render.Palette
import de.optibooth.settings.CollageColor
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
    val layouts: Map<FrameFormat, FrameArtwork>,
    /** Colors of the drawing that change with the palette it wears; empty: it lives from its own colors. */
    val tint: Map<String, ColorRole> = emptyMap()
) {
    /** Its own paper, if it can wear other colors. */
    val paper: Int? get() = tint.entries.firstOrNull { it.value == ColorRole.PAPER }?.key?.toArgb()

    /** [svg], a drawing of this frame, in the colors of [palette]. */
    fun dye(svg: String, palette: Palette): String =
        if (tint.isEmpty()) svg else HEX.replace(svg) { m -> tint[m.value.uppercase()]?.of(palette)?.toHex() ?: m.value }

    fun label(locale: Locale): String = labels[locale.language] ?: labels.getValue("en")
    fun file(format: FrameFormat): String = "${FrameDesigns.DIR}/${id.removePrefix(FrameDesigns.PREFIX)}_${format.name.lowercase()}.svg"
}

/** Part of a [Palette] that a color of a frame stands for. */
@Serializable
internal enum class ColorRole(private val pick: (Palette) -> Int) {
    PAPER({ it.paper }), INK({ it.ink }), DATE({ it.date }),

    /** The paper in the shade. */
    SHADE({ ColorMath.withLightness(it.paper, ColorMath.lightness(it.paper) * 0.72f, 1f) }),
    A0({ it.accents[0] }), A1({ it.accents[1] }), A2({ it.accents[2] }), A3({ it.accents[3] });

    fun of(palette: Palette): Int = pick(palette)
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
    val format: DateLine.Format? = null,
    /** Of a text that lies on paper which can change its color. */
    val role: ColorRole? = null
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

    /** [id] with or without a color, see [wear]. */
    fun find(id: String): FrameDesign? = byId[plain(id)]

    /**
     * Draws paper, decoration and text of the frame [id] into [dst]; the opening stays untouched. Blank [title]: no text at all.
     * False: there is no such frame.
     */
    fun draw(canvas: Canvas, id: String, dst: RectF, title: String, date: LocalDate, locale: Locale = Locale.getDefault()): Boolean {
        val design = find(id) ?: return false
        val palette = colorOf(id)?.takeIf { design.tint.isNotEmpty() }?.let(CollageStyles::palette)
        val format = FrameFormat.closest(dst.width() / dst.height())
        val svg = drawing(design, format, palette)
        canvas.save()
        canvas.clipRect(dst) // the drawings run over their edge
        synchronized(svg) { svg.renderToCanvas(canvas, dst) }
        if (title.isBlank()) {
            canvas.restore()
            return true
        }
        canvas.translate(dst.left, dst.top)
        canvas.scale(dst.width() / format.width, dst.height() / format.height)
        for (t in design.layouts.getValue(format).texts) drawText(canvas, t, t.content(title, date, locale), palette?.let { p -> t.role?.of(p) } ?: t.color.toArgb())
        canvas.restore()
        return true
    }

    private fun drawText(canvas: Canvas, t: FrameText, text: String, ink: Int) {
        if (text.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = typeface(t.font.asset)
            textSize = t.size
            color = ink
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

    private fun drawing(design: FrameDesign, format: FrameFormat, palette: Palette?): SVG {
        val file = design.file(format)
        val key = "$file|${palette?.paper}"
        return drawings.get(key) ?: load(file, design, palette).also { drawings.put(key, it) }
    }

    private fun load(file: String, design: FrameDesign, palette: Palette?): SVG = assets().open(file).use { stream ->
        if (palette == null) SVG.getFromInputStream(stream) else SVG.getFromString(design.dye(stream.reader().readText(), palette))
    }.apply {
        setDocumentWidth("100%")
        setDocumentHeight("100%")
        // Slots and screens round to whole pixels: without this a hairline of the photo shows at the edge.
        setDocumentPreserveAspectRatio(PreserveAspectRatio.STRETCH)
    }

    companion object {
        const val DIR = "frames"
        const val MANIFEST = "$DIR/designs.json"

        /** Ids are stored in settings, profiles and recipes: never rename one. */
        const val PREFIX = "design_"
        private const val DRAWINGS = 6
        private const val GLOW = 0.13f

        fun parse(json: String): List<FrameDesign> = Json.decodeFromString(json)

        /** Between a frame and the color it wears. Stored in recipes: never change it. */
        private const val WEARS = '@'

        /** Id of the frame [id] in [color]: every surface that gets it draws the same. Uploads and "random" stay as they are. */
        fun wear(id: String, color: CollageColor?): String =
            if (color == null || !id.startsWith(PREFIX)) plain(id) else "${plain(id)}$WEARS${color.name}"

        /** The frame without its color. */
        fun plain(id: String): String = if (id.startsWith(PREFIX)) id.substringBefore(WEARS) else id

        fun colorOf(id: String): CollageColor? =
            if (id.startsWith(PREFIX)) CollageColor.entries.firstOrNull { it.name == id.substringAfter(WEARS, "") } else null
    }
}

private val HEX = Regex("#[0-9A-Fa-f]{6}")
private fun String.toArgb(): Int = (0xFF shl 24) or removePrefix("#").toInt(16)
private fun Int.toHex(): String = "#%06X".format(Locale.ROOT, this and 0xFFFFFF)
