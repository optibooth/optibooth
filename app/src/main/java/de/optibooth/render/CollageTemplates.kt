package de.optibooth.render

import de.optibooth.settings.isSingleFrame

import de.optibooth.settings.CaptureMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import de.optibooth.render.frame.FrameStore

/** Title/footer typography of a template. */
internal enum class TitleFont { SCRIPT, BRUSH, SERIF_ITALIC }

/** Metallic gradient used for rules, borders and foil text. */
internal enum class Foil { GOLD, SILVER, PINE }

/**
 * Colors and typography of a template. Not user-selectable.
 * Colors are packed ARGB ints (pure Kotlin, JVM-testable).
 */
internal data class TemplateLook(
    val bgTop: Int,
    val bgBottom: Int,
    val light: Boolean,
    val titleFont: TitleFont,
    /** solid title color; ignored when [foilTitle] */
    val titleColor: Int,
    val foilTitle: Boolean,
    val foil: Foil,
    /** Christmas stickers (holly on polaroids, rust filmstrip, …) */
    val festive: Boolean,
    /** thin double foil border around the canvas */
    val foilBorder: Boolean,
    val roundedCorners: Boolean,
    /** diagonal light sheen (champagne/luxe) */
    val sheen: Boolean = false,
    val mottleAlpha: Int = 45,
    /** photo mosaics: gutters, contour and tips too small for a tile */
    val mosaicBase: Int = argb(246, 238, 220)
)

internal fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

internal object CollageTemplates {

    // ---- looks

    private val PINE = TemplateLook(argb(14, 46, 34), argb(10, 34, 25), false, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, true, true)
    private val CRIMSON = TemplateLook(argb(146, 22, 34), argb(116, 14, 26), false, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, true, true)
    private val ICE = TemplateLook(argb(24, 52, 86), argb(14, 33, 58), false, TitleFont.SCRIPT, 0, true, Foil.SILVER, true, true, true)
    private val PAPER = TemplateLook(argb(241, 235, 224), argb(232, 224, 210), true, TitleFont.BRUSH, argb(30, 77, 43), false, Foil.PINE, true, true, true, mottleAlpha = 70)
    private val CLASSIC = TemplateLook(argb(250, 248, 245), argb(242, 240, 236), true, TitleFont.SERIF_ITALIC, argb(42, 42, 46), false, Foil.GOLD, false, false, true)
    private val CHAMPAGNE = TemplateLook(argb(250, 238, 212), argb(214, 186, 138), true, TitleFont.SERIF_ITALIC, argb(96, 64, 32), false, Foil.GOLD, false, false, true, sheen = true)
    private val DARK = TemplateLook(argb(20, 22, 27), argb(12, 13, 17), false, TitleFont.SERIF_ITALIC, argb(235, 235, 240), false, Foil.GOLD, false, false, true)
    private val NIGHT_GOLD = TemplateLook(argb(18, 12, 10), argb(18, 12, 10), false, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, false, false)
    private val FOREST = TemplateLook(argb(20, 54, 40), argb(20, 54, 40), false, TitleFont.SCRIPT, argb(252, 246, 232), false, Foil.GOLD, true, false, false, mottleAlpha = 0)

    private val NIGHT_BLUE = TemplateLook(argb(30, 46, 82), argb(13, 20, 40), false, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, true, true)

    // ---- templates

    private val SHORT_SQUARE = CanvasShape(CanvasShape.Side.SHORT, ratio = CanvasShape.Ratio(1, 1))
    private val PORTRAIT_9_16 = CanvasShape(CanvasShape.Side.SHORT, ratio = CanvasShape.Ratio(9, 16))
    private val CARD_4_3 = CanvasShape(ratio = CanvasShape.Ratio(4, 3))
    private val SPREAD_16_11 = CanvasShape(ratio = CanvasShape.Ratio(16, 11))

    private val SIDE_BY_SIDE = decorated(PINE, Deco.PINE_GARLAND, SlotLayout.Grid(columns = 2, rows = 1))
    private val GRID = decorated(PINE, Deco.PINE_GARLAND, SlotLayout.Grid(columns = 2, rows = 2))
    private val POLAROIDS = decorated(CRIMSON, Deco.STRING_LIGHTS, SlotLayout.CardGrid(rotations = listOf(-5.5f, 4.8f, 3.5f, -4.5f)))
    private val STRIP = decorated(
        ICE, Deco.SNOWFLAKES, SlotLayout.Grid(columns = 1, rows = 3),
        CanvasShape(CanvasShape.Side.SHORT, scale = 0.65f, minWidth = 720, ratio = CanvasShape.Ratio(4, 9)), dividers = true
    )
    private val STORY = decorated(ICE, Deco.SNOWFLAKES, SlotLayout.Grid(columns = 1, rows = 3), PORTRAIT_9_16, dividers = true)
    private val HERO_LEFT = CollageTemplate(CLASSIC, SlotLayout.HeroAndGrid(heroWidth = 0.56f, columns = 1, rows = 2))
    private val HERO_LEFT_LARGE = CollageTemplate(CHAMPAGNE, SlotLayout.HeroAndGrid(heroWidth = 0.45f, columns = 2, rows = 2))

    /** The same strip twice, to cut apart. */
    private val DOUBLE_STRIP = CollageTemplate(
        CLASSIC,
        SlotLayout.Grid(columns = 2, rows = 3, cells = List(6) { SlotLayout.Grid.Cell(column = it / 3, row = it % 3, shot = it % 3) }, columnGaps = 2),
        CanvasShape(ratio = CanvasShape.Ratio(25, 27))
    )

    private val FILMSTRIP = CollageTemplate(
        PAPER, SlotLayout.Filmstrip, PORTRAIT_9_16,
        behind = listOf(Layer.SparkleBands),
        front = listOf(
            stickers(
                Layer.Sticker.RUST_SNOWFLAKE, Layer.Spot(0.92f, 0.17f, 0.20f, 8f), Layer.Spot(0.07f, 0.62f, 0.15f, -6f)
            ).copy(alpha = 0.95f, yieldsToFrames = true),
            Layer.Sparkles(yieldsToFrames = true),
            stickers(
                Layer.Sticker.HOLLY, Layer.Spot(0.19f, 0.09f, 0.30f, -28f), Layer.Spot(0.81f, 0.90f, 0.30f, 152f)
            ).copy(shadow = Layer.Shadow.SOFT, yieldsToFrames = true)
        )
    )

    private val GOLD_GRID = CollageTemplate(
        NIGHT_GOLD, SlotLayout.FullBleed, CanvasShape(CanvasShape.Side.SHORT, ratio = CanvasShape.Ratio(3, 4)),
        front = listOf(
            Layer.Scrim,
            stickers(
                Layer.Sticker.BOW, Layer.Spot(0.13f, 0.075f, 0.36f, -32f), Layer.Spot(0.87f, 0.925f, 0.36f, 148f)
            ).copy(sizeOf = Layer.SizeOf.SHORT_SIDE, shadow = Layer.Shadow.DEEP),
            Layer.Title(0.06f, 0.38f, 0.94f, 0.62f, size = 0.46f, overPhoto = true)
        ),
        edge = PhotoEdge.NONE
    )

    private val HERO_POLAROIDS = CollageTemplate(
        CRIMSON.copy(foilBorder = false, foilTitle = false, titleColor = argb(255, 252, 246), roundedCorners = false),
        SlotLayout.Placed(
            listOf(SlotLayout.Placed.Matted(0.13f, 0.19f, 0.87f, 0.80f)) +
                listOf(0.245f, 0.49f, 0.735f).map { SlotLayout.Placed.Card(it, 0.635f, width = 0.16f, hangs = true) }
        ),
        CARD_4_3,
        behind = listOf(
            Layer.StringLights(height = 0.15f),
            stickers(
                Layer.Sticker.WHITE_SNOWFLAKE,
                Layer.Spot(0.068f, 0.33f, 0.065f, 0f), Layer.Spot(0.105f, 0.64f, 0.042f, 12f), Layer.Spot(0.022f, 0.50f, 0.05f, 24f),
                Layer.Spot(0.062f, 0.88f, 0.05f, 36f), Layer.Spot(0.94f, 0.25f, 0.062f, 48f), Layer.Spot(0.915f, 0.44f, 0.04f, 60f),
                Layer.Spot(0.972f, 0.62f, 0.06f, 72f), Layer.Spot(0.905f, 0.90f, 0.042f, 84f)
            ),
            Layer.Title(0.2f, 0.035f, 0.8f, 0.175f, size = 0.78f)
        ),
        front = emptyList(),
        edge = PhotoEdge.MAT
    )

    /** Fanned like a hand of cards, in a winter forest. */
    private val POLAROID_FAN = CollageTemplate(
        FOREST,
        SlotLayout.Placed(
            listOf(
                SlotLayout.Placed.Card(0.271f, 0.479f, width = 0.224f, rotation = -8f),
                SlotLayout.Placed.Card(0.50f, 0.455f, width = 0.224f, rotation = 1.5f),
                SlotLayout.Placed.Card(0.729f, 0.479f, width = 0.224f, rotation = 8f)
            )
        ),
        CARD_4_3,
        behind = listOf(Layer.Forest(ForestScene.POLAROIDS)),
        front = listOf(Layer.Forest(ForestScene.POLAROIDS, front = true), Layer.Title(0.12f, 0.04f, 0.88f, 0.20f, size = 0.70f)),
        cardSticker = false,
        topSlot = 1,
        tiltsEmptySlots = true
    )

    /** Fireworks behind the photos, title between them. */
    private val NEW_YEAR = CollageTemplate(
        NIGHT_BLUE, SlotLayout.Grid(columns = 2, rows = 2), CARD_4_3, Bands(top = 0.21f, bottom = 0.045f),
        behind = listOf(
            stickers(Layer.Sticker.GOLD_FIREWORK, Layer.Spot(0.115f, 0.135f, 0.21f), Layer.Spot(0.885f, 0.135f, 0.21f, 11f)),
            stickers(Layer.Sticker.ROSE_FIREWORK, Layer.Spot(0.255f, 0.085f, 0.10f, 5f), Layer.Spot(0.50f, 0.60f, 0.17f, 8f)),
            stickers(Layer.Sticker.ICE_FIREWORK, Layer.Spot(0.745f, 0.085f, 0.10f), Layer.Spot(0.03f, 0.60f, 0.12f), Layer.Spot(0.97f, 0.60f, 0.12f, 9f)),
            Layer.Title(0.29f, 0.05f, 0.71f, 0.20f, size = 0.72f)
        ),
        front = emptyList()
    )

    private val HEART = mosaic(
        CRIMSON.copy(foilTitle = false, titleColor = argb(250, 238, 220)), ShapeGeometry.Shape.HEART,
        Layer.Sparkles(gold = true, alpha = 0.8f, below = 0.17f)
    )
    private val TREE = mosaic(FOREST, ShapeGeometry.Shape.TREE, Layer.ShapeStar, background = Layer.Forest(ForestScene.PHOTO_TREE))
    private val BAUBLE = mosaic(
        PAPER.copy(titleFont = TitleFont.SCRIPT, titleColor = argb(164, 24, 36), mosaicBase = argb(196, 158, 88)), ShapeGeometry.Shape.BAUBLE,
        Layer.ShapeCap
    )
    private val STAR = mosaic(
        CRIMSON, ShapeGeometry.Shape.STAR,
        stickers(
            Layer.Sticker.GOLD_SNOWFLAKE,
            Layer.Spot(0.16f, 0.30f, 0.05f, 0f), Layer.Spot(0.85f, 0.32f, 0.045f, 21f), Layer.Spot(0.12f, 0.70f, 0.04f, 42f),
            Layer.Spot(0.88f, 0.74f, 0.05f, 63f), Layer.Spot(0.30f, 0.90f, 0.035f, 84f), Layer.Spot(0.72f, 0.92f, 0.035f, 105f)
        ).copy(alpha = 0.9f),
        Layer.Sparkles(gold = true, below = 0.17f)
    )

    private val RECAP_HERO = recap(SlotLayout.HeroAndCards(heroWidth = 0.56f, rotations = listOf(-4.5f, 3.2f, -2.4f)), SPREAD_16_11, top = 0.10f, HeadlineKind.BADGE)
    private val RECAP_YEAR = recap(SlotLayout.HeroAndRow(heroWidth = 0.64f, heroHeight = 0.60f, tiles = 4), SPREAD_16_11, top = 0.18f, HeadlineKind.ISSUE)

    /** 2x2 hero, two photos next to it, two rows of three below. */
    private val RECAP_GRID = recap(
        SlotLayout.Grid(
            columns = 3, rows = 4,
            cells = listOf(SlotLayout.Grid.Cell(0, 0, 0, columnSpan = 2, rowSpan = 2), SlotLayout.Grid.Cell(2, 0, 1), SlotLayout.Grid.Cell(2, 1, 2)) +
                List(6) { SlotLayout.Grid.Cell(column = it % 3, row = 2 + it / 3, shot = 3 + it) }
        ),
        CanvasShape(CanvasShape.Side.SHORT, scale = 0.95f, minWidth = 900, ratio = CanvasShape.Ratio(13, 16)), top = 0.095f, HeadlineKind.YEAR
    )

    fun of(mode: CaptureMode): CollageTemplate = when (mode) {
        // single photos only use the look, as background of an empty preview
        CaptureMode.SINGLE, CaptureMode.BOOMERANG, CaptureMode.COLLAGE_3 -> HERO_LEFT
        CaptureMode.FILMSTRIP_3 -> FILMSTRIP
        CaptureMode.GRID_4_GOLD -> GOLD_GRID
        CaptureMode.HERO_POLAROIDS_4 -> HERO_POLAROIDS
        CaptureMode.POLAROID_FAN_3 -> POLAROID_FAN
        CaptureMode.SHAPE_HEART -> HEART
        CaptureMode.SHAPE_TREE -> TREE
        CaptureMode.SHAPE_BAUBLE -> BAUBLE
        CaptureMode.SHAPE_STAR -> STAR
        CaptureMode.COLLAGE_2 -> SIDE_BY_SIDE
        CaptureMode.COLLAGE_4 -> GRID
        CaptureMode.COLLAGE_5 -> HERO_LEFT_LARGE
        CaptureMode.POLAROID_4 -> POLAROIDS
        CaptureMode.STRIP_3 -> STRIP
        CaptureMode.STORY_3 -> STORY
        CaptureMode.STRIP_DOUBLE -> DOUBLE_STRIP
        CaptureMode.NEW_YEAR_4 -> NEW_YEAR
        CaptureMode.RECAP_HERO_4 -> RECAP_HERO
        CaptureMode.RECAP_YEAR_6 -> RECAP_YEAR
        CaptureMode.RECAP_GRID_9 -> RECAP_GRID
    }

    private fun decorated(look: TemplateLook, deco: Deco, slots: SlotLayout, canvas: CanvasShape = CanvasShape(), dividers: Boolean = false) =
        CollageTemplate(look, slots, canvas, deco.bands, front = listOfNotNull(Layer.Decoration(deco), Layer.Dividers.takeIf { dividers }, Layer.Footer))

    private fun mosaic(look: TemplateLook, shape: ShapeGeometry.Shape, vararg front: Layer, background: Layer? = null) = CollageTemplate(
        look, SlotLayout.Mosaic(shape), SHORT_SQUARE,
        behind = listOfNotNull(background, Layer.Title(0.10f, 0.035f, 0.90f, 0.15f, size = 0.8f)),
        front = front.toList()
    )

    private fun recap(slots: SlotLayout, canvas: CanvasShape, top: Float, headline: HeadlineKind) =
        CollageTemplate(DARK, slots, canvas, Bands(top, 0.02f), front = listOf(Layer.Headline(headline), Layer.Footer))

    private fun stickers(sticker: Layer.Sticker, vararg spots: Layer.Spot) = Layer.Stickers(sticker, spots.toList())

    /**
     * Whether the selected frame is drawn on the photos of [mode]. Single photos always; collages
     * per photo when enabled; photo mosaics never (tiles too small). Renderer and live viewfinder
     * both use this, so the viewfinder shows exactly what the result will contain.
     */
    fun framesApply(mode: CaptureMode, framesOnCollages: Boolean): Boolean = when {
        mode.isSingleFrame -> true
        ShapeGeometry.shapeFor(mode) != null -> false
        else -> framesOnCollages
    }

    /**
     * Frame the live viewfinder shows for [mode]: null when no frame will be on the captured photo,
     * or when the frame is not predictable (random pick / random mix per collage photo).
     */
    fun liveFrameId(
        mode: CaptureMode,
        selectedFrameId: String,
        framesOnCollages: Boolean,
        collageFramePool: Set<String>,
        availableFrameIds: Set<String>
    ): String? {
        if (selectedFrameId == "none" || selectedFrameId == "random") return null
        if (selectedFrameId !in availableFrameIds) return null
        if (!framesApply(mode, framesOnCollages)) return null
        if (!mode.isSingleFrame && collageFramePool.count { it in availableFrameIds } >= 2) return null
        return selectedFrameId
    }
}

/**
 * Shape-mask mosaics (heart, tree, bauble, star). Polygons live in a normalized [0,1]² box;
 * tiles are square grid cells that intersect the shape — the renderer masks them with the
 * anti-aliased shape path, so partial edge tiles are clipped cleanly.
 */
internal object ShapeGeometry {

    enum class Shape { HEART, TREE, BAUBLE, STAR }

    fun shapeFor(mode: CaptureMode): Shape? = (CollageTemplates.of(mode).slots as? SlotLayout.Mosaic)?.shape

    /** Polygon as interleaved x,y pairs in the unit box. */
    fun polygon(shape: Shape): FloatArray = when (shape) {
        Shape.HEART -> heart()
        Shape.TREE -> floatArrayOf(
            0.50f, 0.00f, 0.68f, 0.20f, 0.61f, 0.20f, 0.79f, 0.42f, 0.70f, 0.42f, 0.90f, 0.66f, 0.80f, 0.66f,
            1.00f, 0.90f, 0.58f, 0.90f, 0.58f, 1.00f, 0.42f, 1.00f, 0.42f, 0.90f, 0.00f, 0.90f, 0.20f, 0.66f,
            0.10f, 0.66f, 0.30f, 0.42f, 0.21f, 0.42f, 0.39f, 0.20f, 0.32f, 0.20f
        )
        Shape.BAUBLE -> circle(0.5f, 0.56f, 0.44f, 240) // top 12% left free for cap + bow
        Shape.STAR -> star()
    }

    private fun heart(): FloatArray {
        val n = 360
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val t = 2.0 * PI * i / n
            xs[i] = (16.0 * sin(t).pow(3)).toFloat()
            ys[i] = -(13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t)).toFloat()
        }
        return normalize(xs, ys)
    }

    private fun star(): FloatArray {
        val xs = FloatArray(10)
        val ys = FloatArray(10)
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 1.0 else 0.47
            val a = -PI / 2 + i * PI / 5
            xs[i] = (r * cos(a)).toFloat()
            ys[i] = (r * sin(a)).toFloat()
        }
        return normalize(xs, ys)
    }

    private fun circle(cx: Float, cy: Float, r: Float, n: Int): FloatArray {
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = 2.0 * PI * i / n
            out[2 * i] = cx + r * cos(a).toFloat()
            out[2 * i + 1] = cy + r * sin(a).toFloat()
        }
        return out
    }

    private fun normalize(xs: FloatArray, ys: FloatArray): FloatArray {
        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()
        val out = FloatArray(xs.size * 2)
        for (i in xs.indices) {
            out[2 * i] = (xs[i] - minX) / (maxX - minX)
            out[2 * i + 1] = (ys[i] - minY) / (maxY - minY)
        }
        return out
    }

    /** Even-odd point-in-polygon on interleaved coordinates. */
    fun contains(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = poly.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = poly[2 * i]
            val yi = poly[2 * i + 1]
            val xj = poly[2 * j]
            val yj = poly[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** Shape box (canvas px) on a square-ish canvas: below the title band. */
    fun shapeBox(outW: Int, outH: Int): FloatArray {
        val size = min(outW * 0.78f, outH * 0.74f)
        val cx = outW / 2f
        val cy = outH * 0.57f
        return floatArrayOf(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
    }

    /**
     * Square tiles covering the shape, photos assigned by [tileShot] so that horizontal and
     * vertical neighbours never show the same photo (for 2..5 photos; 1 photo fills every tile).
     */
    fun tiles(shape: Shape, outW: Int, outH: Int, columns: Int, shotCount: Int): List<OverlayRenderer.SlotRect> {
        val cols = columns.coerceAtLeast(1)
        val box = shapeBox(outW, outH)
        val boxW = box[2] - box[0]
        val boxH = box[3] - box[1]
        val cell = boxW / cols
        val gutter = max(1f, min(outW, outH) * 0.006f)
        val rows = kotlin.math.ceil(boxH / cell).toInt()
        val poly = polygon(shape)
        val out = ArrayList<OverlayRenderer.SlotRect>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x0 = c * cell
                val y0 = r * cell
                if (!cellTouchesShape(poly, x0 / boxW, y0 / boxH, cell / boxW, cell / boxH)) continue
                val left = box[0] + x0 + gutter / 2f
                val top = box[1] + y0 + gutter / 2f
                val size = cell - gutter
                out += OverlayRenderer.SlotRect(
                    left = left.toInt(),
                    top = top.toInt(),
                    right = (left + size).toInt(),
                    bottom = (top + size).toInt(),
                    shotIndex = tileShot(c, r, shotCount)
                )
            }
        }
        return out
    }

    /**
     * Photo index for grid cell ([col], [row]) with [photos] distinct photos:
     * - 1 → always 0
     * - 2 → checkerboard, (c + r) mod 2: every edge neighbour differs
     * - 3..5 → (c + 2r) mod n: horizontal neighbours differ by 1, vertical by 2 (≠ 0 mod n)
     */
    fun tileShot(col: Int, row: Int, photos: Int): Int = when {
        photos <= 1 -> 0
        photos == 2 -> (col + row) % 2
        else -> (col + 2 * row) % photos
    }

    /** Outline of [shape] in canvas px for its [box] (renderer mask, immersive spotlight). */
    fun path(shape: Shape, box: FloatArray): android.graphics.Path {
        val poly = polygon(shape)
        val bw = box[2] - box[0]
        val bh = box[3] - box[1]
        return android.graphics.Path().apply {
            for (i in 0 until poly.size / 2) {
                val px = box[0] + poly[2 * i] * bw
                val py = box[1] + poly[2 * i + 1] * bh
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
    }

    /** Whether a decoration of [radius] around canvas point ([x], [y]) would touch the shape in [box]. */
    fun near(shape: Shape, box: FloatArray, x: Float, y: Float, radius: Float): Boolean {
        val poly = polygon(shape)
        return (-1..1).any { i -> (-1..1).any { j ->
            contains(poly, (x + i * radius - box[0]) / (box[2] - box[0]), (y + j * radius - box[1]) / (box[3] - box[1]))
        } }
    }

    /** Share (0..1) of [tile] (canvas px of an [outW]x[outH] render) that lies inside [shape]. */
    fun coverage(shape: Shape, outW: Int, outH: Int, tile: OverlayRenderer.SlotRect): Float {
        val box = shapeBox(outW, outH)
        val bw = box[2] - box[0]
        val bh = box[3] - box[1]
        val poly = polygon(shape)
        val n = 7
        var hits = 0
        for (i in 0 until n) for (j in 0 until n) {
            val x = tile.left + tile.width * (i + 0.5f) / n
            val y = tile.top + tile.height * (j + 0.5f) / n
            if (contains(poly, (x - box[0]) / bw, (y - box[1]) / bh)) hits++
        }
        return hits / (n * n).toFloat()
    }

    private fun cellTouchesShape(poly: FloatArray, x: Float, y: Float, w: Float, h: Float): Boolean {
        // 5x5 sample grid incl. edges; ≥ 2 hits avoids hair-thin slivers at the outline
        var hits = 0
        for (i in 0..4) for (j in 0..4) {
            if (contains(poly, x + w * i / 4f, y + h * j / 4f)) hits++
        }
        if (hits >= 2) return true
        // narrow tips slip through the coarse grid: keep a cell once a visible part of it is inside
        val n = 20
        var inside = 0
        for (i in 0 until n) for (j in 0 until n) if (contains(poly, x + w * (i + 0.5f) / n, y + h * (j + 0.5f) / n)) inside++
        return inside >= n * n * MIN_TIP_SHARE
    }

    /** Smallest share of a grid cell inside the shape that still gets its own photo tile. */
    private const val MIN_TIP_SHARE = 0.015f
}

/**
 * Per-photo frame assignment for collages with a frame pool. Deterministic for a seed, so the
 * live/intermediate previews, the editor preview, the final render and a later re-edit (seed is
 * persisted in the recipe) all show the same frame on the same photo.
 */
object FrameAssignment {

    /** Seed derived from the first photo (identical for preview, final render and recipe). */
    fun seedFor(firstShotBytes: ByteArray): Long = ImageMath.fingerprint(firstShotBytes)

    fun assign(shotCount: Int, defaultFrameId: String, framePool: Collection<String>, seed: Long): List<String> {
        if (shotCount <= 0) return emptyList()
        val pool = framePool.filter { it.isNotBlank() }.distinct().sorted()
        if (pool.isEmpty()) return List(shotCount) { defaultFrameId }
        if (pool.size == 1) return List(shotCount) { pool.first() }
        val rnd = java.util.Random(seed)
        val out = ArrayList<String>(shotCount)
        val cycle = pool.toMutableList()
        while (out.size < shotCount) {
            java.util.Collections.shuffle(cycle, rnd)
            // no identical neighbours across cycle boundaries
            if (out.isNotEmpty() && cycle.first() == out.last()) java.util.Collections.swap(cycle, 0, cycle.size - 1)
            for (f in cycle) {
                if (out.size == shotCount) break
                out += f
            }
        }
        return out
    }

    /**
     * Frames for [shotCount] photos: [fixed] per photo when given (missing entries fall back to
     * [defaultFrameId]), otherwise the seeded pool assignment of [assign].
     */
    fun resolve(shotCount: Int, defaultFrameId: String, framePool: Collection<String>, seed: Long, fixed: List<String>?): List<String> =
        if (fixed != null) List(shotCount) { fixed.getOrNull(it) ?: defaultFrameId } else assign(shotCount, defaultFrameId, framePool, seed)

    /** A concrete frame id: the random pseudo option resolves to no frame outside of a capture. */
    fun fixed(frameId: String): String = if (frameId == FrameStore.RANDOM_FRAME_ID || frameId.isBlank()) "none" else frameId

    /** Decoration alpha: festive stickers step back when any photo carries a user frame. */
    fun decorationFade(shotFrames: List<String>): Float =
        if (shotFrames.any { it != "none" && it != FrameStore.RANDOM_FRAME_ID }) 0.75f else 1f
}
