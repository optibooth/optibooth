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

/** Decoration set baked into a template (top/bottom bands around the photo grid). */
internal enum class Deco { NONE, PINE_GARLAND, STRING_LIGHTS, SNOWFLAKES, PAPER_BANDS }

/** Title/footer typography of a template. */
internal enum class TitleFont { SCRIPT, BRUSH, SERIF_ITALIC }

/** Metallic gradient used for rules, borders and foil text. */
internal enum class Foil { GOLD, SILVER, PINE }

/**
 * Fixed visual spec of one template. Not user-selectable — every [CaptureMode] owns exactly one.
 * Colors are packed ARGB ints (pure Kotlin, JVM-testable).
 */
internal data class TemplateLook(
    val bgTop: Int,
    val bgBottom: Int,
    val light: Boolean,
    val deco: Deco,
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

    val PINE = TemplateLook(argb(14, 46, 34), argb(10, 34, 25), false, Deco.PINE_GARLAND, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, true, true)
    val CRIMSON = TemplateLook(argb(146, 22, 34), argb(116, 14, 26), false, Deco.STRING_LIGHTS, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, true, true)
    val ICE = TemplateLook(argb(24, 52, 86), argb(14, 33, 58), false, Deco.SNOWFLAKES, TitleFont.SCRIPT, 0, true, Foil.SILVER, true, true, true)
    val PAPER = TemplateLook(argb(241, 235, 224), argb(232, 224, 210), true, Deco.PAPER_BANDS, TitleFont.BRUSH, argb(30, 77, 43), false, Foil.PINE, true, true, true, mottleAlpha = 70)
    val CLASSIC = TemplateLook(argb(250, 248, 245), argb(242, 240, 236), true, Deco.NONE, TitleFont.SERIF_ITALIC, argb(42, 42, 46), false, Foil.GOLD, false, false, true)
    val CHAMPAGNE = TemplateLook(argb(250, 238, 212), argb(214, 186, 138), true, Deco.NONE, TitleFont.SERIF_ITALIC, argb(96, 64, 32), false, Foil.GOLD, false, false, true, sheen = true)
    val DARK = TemplateLook(argb(20, 22, 27), argb(12, 13, 17), false, Deco.NONE, TitleFont.SERIF_ITALIC, argb(235, 235, 240), false, Foil.GOLD, false, false, true)
    val GRID_GOLD = TemplateLook(argb(18, 12, 10), argb(18, 12, 10), false, Deco.NONE, TitleFont.SCRIPT, 0, true, Foil.GOLD, true, false, false)
    val HERO_RED = CRIMSON.copy(deco = Deco.NONE, foilBorder = false, foilTitle = false, titleColor = argb(255, 252, 246))
    val FOREST = TemplateLook(argb(20, 54, 40), argb(20, 54, 40), false, Deco.NONE, TitleFont.SCRIPT, argb(252, 246, 232), false, Foil.GOLD, true, false, false, mottleAlpha = 0)
    val SHAPE_HEART = CRIMSON.copy(deco = Deco.NONE, foilTitle = false, titleColor = argb(250, 238, 220))
    val SHAPE_TREE = FOREST
    val SHAPE_BAUBLE = PAPER.copy(deco = Deco.NONE, titleFont = TitleFont.SCRIPT, titleColor = argb(164, 24, 36), mosaicBase = argb(196, 158, 88))
    val SHAPE_STAR = CRIMSON.copy(deco = Deco.NONE)

    fun look(mode: CaptureMode): TemplateLook = when (mode) {
        CaptureMode.SINGLE, CaptureMode.BOOMERANG, CaptureMode.COLLAGE_3, CaptureMode.STRIP_DOUBLE -> CLASSIC
        CaptureMode.FILMSTRIP_3 -> PAPER
        CaptureMode.COLLAGE_2, CaptureMode.COLLAGE_4 -> PINE
        CaptureMode.POLAROID_4 -> CRIMSON
        CaptureMode.STRIP_3, CaptureMode.STORY_3 -> ICE
        CaptureMode.COLLAGE_5 -> CHAMPAGNE
        CaptureMode.RECAP_HERO_4, CaptureMode.RECAP_YEAR_6, CaptureMode.RECAP_GRID_9 -> DARK
        CaptureMode.GRID_4_GOLD -> GRID_GOLD
        CaptureMode.HERO_POLAROIDS_4 -> HERO_RED
        CaptureMode.POLAROID_FAN_3 -> FOREST
        CaptureMode.SHAPE_HEART -> SHAPE_HEART
        CaptureMode.SHAPE_TREE -> SHAPE_TREE
        CaptureMode.SHAPE_BAUBLE -> SHAPE_BAUBLE
        CaptureMode.SHAPE_STAR -> SHAPE_STAR
    }

    fun isRecap(mode: CaptureMode): Boolean =
        mode == CaptureMode.RECAP_HERO_4 || mode == CaptureMode.RECAP_YEAR_6 || mode == CaptureMode.RECAP_GRID_9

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

    /** Templates that draw their own title/decoration instead of the generic footer + deco bands. */
    fun isComposed(mode: CaptureMode): Boolean = when (mode) {
        CaptureMode.GRID_4_GOLD, CaptureMode.HERO_POLAROIDS_4, CaptureMode.POLAROID_FAN_3 -> true
        else -> ShapeGeometry.shapeFor(mode) != null
    }
}

/**
 * Shape-mask mosaics (heart, tree, bauble, star). Polygons live in a normalized [0,1]² box;
 * tiles are square grid cells that intersect the shape — the renderer masks them with the
 * anti-aliased shape path, so partial edge tiles are clipped cleanly.
 */
internal object ShapeGeometry {

    enum class Shape { HEART, TREE, BAUBLE, STAR }


    fun shapeFor(mode: CaptureMode): Shape? = when (mode) {
        CaptureMode.SHAPE_HEART -> Shape.HEART
        CaptureMode.SHAPE_TREE -> Shape.TREE
        CaptureMode.SHAPE_BAUBLE -> Shape.BAUBLE
        CaptureMode.SHAPE_STAR -> Shape.STAR
        else -> null
    }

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
