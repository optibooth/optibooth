package de.optibooth.render

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.min

/**
 * Flat, layered winter forest (own vector artwork, no assets): hazy trees far behind, lit ones close
 * to the viewer. All geometry is relative to the canvas, so it is sharp at any print size.
 */
internal object ForestScene {

    /** Four tiers from top to bottom plus the trunk (packed ARGB). */
    enum class Palette(val top: Int, val upper: Int, val lower: Int, val bottom: Int, val trunk: Int) {
        FAR(argb(31, 77, 56), argb(27, 70, 50), argb(24, 63, 45), argb(21, 56, 40), argb(21, 56, 40)),
        MID(argb(47, 107, 79), argb(41, 96, 70), argb(35, 85, 61), argb(30, 74, 53), argb(23, 59, 42)),
        GREEN(argb(74, 130, 100), argb(63, 114, 87), argb(52, 98, 74), argb(42, 84, 62), argb(93, 74, 54)),
        DARK(argb(29, 74, 55), argb(25, 66, 49), argb(21, 58, 42), argb(17, 49, 36), argb(58, 47, 34)),
        CREAM(argb(246, 238, 220), argb(235, 224, 201), argb(221, 208, 180), argb(205, 191, 159), argb(168, 138, 94)),
        GOLD(argb(223, 191, 128), argb(210, 175, 106), argb(196, 158, 88), argb(180, 139, 74), argb(138, 106, 76)),

        // the tree that carries photos: must stand out from the paper of its style
        LIGHT(argb(141, 184, 154), argb(125, 171, 140), argb(109, 157, 125), argb(94, 142, 111), argb(107, 86, 64)),
        SAGE(argb(201, 210, 195), argb(187, 198, 180), argb(172, 185, 165), argb(157, 172, 150), argb(168, 155, 136)),
        FESTIVE(argb(62, 142, 107), argb(53, 127, 95), argb(44, 112, 83), argb(36, 97, 71), argb(138, 106, 76))
    }

    /** Colors of the whole scene; [of] a kind of tree: four tiers from top to bottom and the trunk. */
    class Colors(val skyEdge: Int, val sky: Int, val ground: Int, private val tint: ((Palette) -> IntArray?)? = null) {
        fun of(p: Palette): IntArray = tint?.invoke(p) ?: intArrayOf(p.top, p.upper, p.lower, p.bottom, p.trunk)
    }

    val GREEN_FOREST = Colors(argb(20, 54, 40), argb(36, 82, 60), argb(214, 226, 217))

    /** The same forest in another light: the trees keep their distances in brightness from [paper]. */
    fun forestOf(paper: Int): Colors {
        val isDark = ColorMath.lightness(paper) < 0.5f
        // Distant trees get no trunk of their own color: it would stand out behind the text.
        fun tiers(vararg shift: Float, trunk: Float = if (isDark) -0.04f else shift.last()) =
            IntArray(5) { i -> ColorMath.shifted(paper, if (i < 4) shift[i] else trunk) }
        return if (isDark) {
            Colors(ColorMath.shifted(paper, -0.05f), ColorMath.shifted(paper, 0.04f), ColorMath.withLightness(paper, 0.88f, 0.35f)) { p ->
                when (p) {
                    Palette.FAR -> tiers(0.04f, 0.02f, 0f, -0.02f)
                    Palette.MID -> tiers(0.12f, 0.09f, 0.06f, 0.03f)
                    Palette.GREEN -> tiers(0.24f, 0.19f, 0.14f, 0.09f)
                    Palette.DARK -> tiers(0.02f, 0f, -0.03f, -0.05f)
                    Palette.LIGHT -> tiers(0.46f, 0.40f, 0.34f, 0.28f)
                    else -> null
                }
            }
        } else {
            Colors(ColorMath.shifted(paper, -0.03f), paper, argb(253, 252, 249)) { p ->
                when (p) {
                    Palette.FAR -> tiers(-0.05f, -0.06f, -0.07f, -0.08f)
                    Palette.MID -> tiers(-0.11f, -0.13f, -0.15f, -0.17f)
                    Palette.GREEN -> tiers(-0.28f, -0.33f, -0.38f, -0.43f, trunk = -0.5f)
                    Palette.DARK -> tiers(-0.48f, -0.52f, -0.56f, -0.60f)
                    Palette.LIGHT -> tiers(-0.16f, -0.20f, -0.24f, -0.28f, trunk = -0.5f)
                    else -> null
                }
            }
        }
    }

    /** [x] center and [base] ground line as canvas fractions; [height] as fraction of the canvas height. */
    data class Tree(val palette: Palette, val x: Float, val base: Float, val height: Float, val slim: Float = 0.72f)

    /** Depth of the snow as a share of the height: tall formats need their lower end for the text. */
    private fun ground(w: Float, h: Float) = 0.085f * min(1f, 1.15f * w / h)

    /** Trees behind the photos, for any format: on narrow canvases they get smaller. */
    private fun distant(w: Float, h: Float): List<Tree> {
        val u = min(h, w * 0.95f) / h
        val low = ground(w, h) / 0.085f // how far the horizon lies above the lower edge
        val heights = floatArrayOf(0.62f, 0.72f, 0.58f)
        return listOf(0.05f, 0.20f, 0.35f, 0.50f, 0.65f, 0.80f, 0.95f).mapIndexed { i, x -> Tree(Palette.FAR, x, 1f - 0.13f * low, heights[i % 3] * u, 0.5f) } +
            listOf(-0.01f to 0.60f, 0.14f to 0.46f, 0.30f to 0.38f, 0.70f to 0.38f, 0.86f to 0.46f, 1.01f to 0.60f)
                .map { (x, height) -> Tree(Palette.MID, x, 1f - 0.07f * low, height * u, 0.56f) }
    }

    /** One tier in tree space (x: -0.5..0.5 around the trunk, y: 0 top .. 1 ground). */
    private class Tier(val apex: Float, val hem: Float, val halfWidth: Float)

    private val TIERS = listOf(Tier(0f, 0.295f, 0.21f), Tier(0.14f, 0.49f, 0.31f), Tier(0.29f, 0.68f, 0.405f), Tier(0.44f, 0.865f, 0.50f))
    /** Lowest point of a hem below its corners (quad control point sits at twice that). */
    private const val HEM_DROP = 0.0425f

    private val SNOW = argb(250, 250, 246)

    /**
     * Whether canvas point ([px], [py]) may be covered by [tree] on an [outW]x[outH] canvas. Uses the
     * straight-sided tiers, which enclose the drawn (inward curved) ones.
     */
    fun covers(tree: Tree, outW: Int, outH: Int, px: Float, py: Float): Boolean {
        val th = tree.height * outH
        val x = (px - tree.x * outW) / (th * tree.slim)
        val y = (py - (tree.base * outH - th)) / th
        return TIERS.any { t ->
            y >= t.apex && y <= t.hem + HEM_DROP && kotlin.math.abs(x) <= t.halfWidth * min(1f, (y - t.apex) / (t.hem - t.apex))
        }
    }

    fun drawBack(canvas: Canvas, w: Float, h: Float, colors: Colors = GREEN_FOREST) {
        canvas.drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(colors.skyEdge, colors.sky, colors.skyEdge), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        })
        distant(w, h).forEach { drawTree(canvas, w, h, it, shadowAlpha = 0, colors = colors) }
        canvas.drawPath(Path().apply {
            val snow = ground(w, h)
            moveTo(0f, h * (1f - snow))
            cubicTo(w * 0.26f, h * (1f - snow * 1.35f), w * 0.52f, h * (1f - snow * 0.76f), w, h * (1f - snow * 1.18f))
            lineTo(w, h); lineTo(0f, h); close()
        }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.ground })
        drawSnow(canvas, w, h)
    }

    /** Trees in front of the photos; one that would cover a photo is left out. */
    fun drawFront(canvas: Canvas, w: Int, h: Int, trees: List<Tree>, slots: List<OverlayRenderer.SlotRect>, colors: Colors = GREEN_FOREST) =
        trees.filterNot { tree -> slots.any { hides(tree, w, h, it) } }
            .forEach { drawTree(canvas, w.toFloat(), h.toFloat(), it, shadowAlpha = 90, colors = colors) }

    /** Whether [tree] covers a part of the photo in [slot] (its card does not count). */
    fun hides(tree: Tree, w: Int, h: Int, slot: OverlayRenderer.SlotRect): Boolean {
        val outline = slot.outline()
        val a = Math.toRadians(slot.rotationDeg.toDouble())
        val c = kotlin.math.cos(a).toFloat()
        val s = kotlin.math.sin(a).toFloat()
        val cx = (slot.left + slot.right) / 2f
        val cy = (slot.top + slot.bottom) / 2f
        for (i in 0..GRID) for (j in 0..GRID) {
            val x = slot.left + slot.width * i / GRID.toFloat()
            val y = slot.top + slot.height * j / GRID.toFloat()
            if (slot.shape != PhotoShape.RECT && !ShapeOutline.contains(outline, x, y)) continue
            if (covers(tree, w, h, cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c)) return true
        }
        return false
    }

    private const val GRID = 40

    fun drawTree(canvas: Canvas, w: Float, h: Float, tree: Tree, shadowAlpha: Int, snow: Boolean = shadowAlpha > 0, colors: Colors = GREEN_FOREST) {
        val th = tree.height * h
        val tw = th * tree.slim
        val cx = tree.x * w
        val top = tree.base * h - th
        val tiers = TIERS.map { t ->
            Path().apply {
                val waistX = t.halfWidth * 0.46f * tw
                val waistY = top + (t.apex + (t.hem - t.apex) * 0.62f) * th
                val hemY = top + t.hem * th
                moveTo(cx, top + t.apex * th)
                quadTo(cx + waistX, waistY, cx + t.halfWidth * tw, hemY)
                quadTo(cx, hemY + 2f * HEM_DROP * th, cx - t.halfWidth * tw, hemY)
                quadTo(cx - waistX, waistY, cx, top + t.apex * th)
                close()
            }
        }
        if (shadowAlpha > 0) {
            val u = min(w, h)
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(shadowAlpha, 0, 14, 8)
                maskFilter = BlurMaskFilter((u * 0.014f).coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
            }
            val silhouette = Path().apply { tiers.forEach { op(it, Path.Op.UNION) } }
            canvas.save()
            canvas.translate(0f, u * 0.0055f)
            canvas.drawPath(silhouette, shadow)
            canvas.restore()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val tiersOf = colors.of(tree.palette)
        fill.color = tiersOf[4]
        canvas.drawRect(RectF(cx - 0.055f * tw, top + 0.8f * th, cx + 0.055f * tw, top + th), fill)
        // lowest tier first: every tier overlaps the one below
        for (i in tiers.indices.reversed()) {
            fill.color = tiersOf[i]
            canvas.drawPath(tiers[i], fill)
            if (snow) { // distant trees stay plain: detail there would compete with the photos
                fill.color = SNOW
                canvas.drawPath(hemSnow(TIERS[i], cx, top, tw, th), fill)
            }
        }
        if (snow) canvas.drawPath(tipSnow(cx, top, tw, th), fill)
    }

    /** Snow resting on the branch tips: follows the hem below, uneven drifts above. */
    private fun hemSnow(t: Tier, cx: Float, top: Float, tw: Float, th: Float): Path {
        fun x(f: Float) = cx + f * t.halfWidth * tw
        fun y(offset: Float) = top + (t.hem + offset) * th
        return Path().apply {
            moveTo(x(-1f), y(0f))
            quadTo(cx, y(2f * HEM_DROP), x(1f), y(0f))
            quadTo(x(0.5f), y(0.0365f), x(0.30f), y(0.006f))
            quadTo(x(0.12f), y(0.052f), x(-0.12f), y(0.022f))
            quadTo(x(-0.4f), y(0.045f), x(-0.55f), y(-0.001f))
            quadTo(x(-0.75f), y(0.02f), x(-1f), y(0f))
            close()
        }
    }

    /** Snow cap on the uppermost tier; its sides run exactly along the curved tier edge. */
    private fun tipSnow(cx: Float, top: Float, tw: Float, th: Float): Path {
        val t = TIERS.first()
        val f = 0.52f // how far down the edge the cap reaches (quad parameter)
        val waistX = t.halfWidth * 0.46f
        val waistY = t.apex + (t.hem - t.apex) * 0.62f
        val endX = 2f * (1f - f) * f * waistX + f * f * t.halfWidth
        val endY = (1f - f) * (1f - f) * t.apex + 2f * (1f - f) * f * waistY + f * f * t.hem
        val midX = f * waistX
        val midY = (1f - f) * t.apex + f * waistY
        fun x(v: Float) = cx + v * tw
        fun y(v: Float) = top + v * th
        return Path().apply {
            moveTo(cx, y(t.apex))
            quadTo(x(midX), y(midY), x(endX), y(endY))
            quadTo(x(endX * 0.70f), y(endY + 0.045f), x(endX * 0.33f), y(endY - 0.005f))
            quadTo(cx, y(endY + 0.06f), x(-endX * 0.33f), y(endY - 0.005f))
            quadTo(x(-endX * 0.70f), y(endY + 0.045f), x(-endX), y(endY))
            quadTo(x(-midX), y(midY), cx, y(t.apex))
            close()
        }
    }

    private fun drawSnow(canvas: Canvas, w: Float, h: Float) {
        val rnd = Random(5L)
        val u = min(w, h)
        val flake = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(150) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h * 0.86f
            val r = u * (0.0011f + rnd.nextFloat() * 0.0021f)
            flake.color = Color.argb(70 + rnd.nextInt(100), 250, 243, 228)
            canvas.drawCircle(x, y, r, flake)
        }
    }
}
