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
 * Flat, layered winter forest (own vector artwork, no assets): hazy trees far behind, large ones
 * close to the viewer. All geometry is relative to the canvas, so it is sharp at any print size.
 */
internal object ForestScene {

    /** Four tiers from top to bottom plus the trunk (packed ARGB). */
    enum class Palette(val top: Int, val upper: Int, val lower: Int, val bottom: Int, val trunk: Int) {
        FAR(argb(31, 77, 56), argb(27, 70, 50), argb(24, 63, 45), argb(21, 56, 40), argb(21, 56, 40)),
        MID(argb(47, 107, 79), argb(41, 96, 70), argb(35, 85, 61), argb(30, 74, 53), argb(23, 59, 42)),
        GREEN(argb(74, 130, 100), argb(63, 114, 87), argb(52, 98, 74), argb(42, 84, 62), argb(93, 74, 54)),
        DARK(argb(29, 74, 55), argb(25, 66, 49), argb(21, 58, 42), argb(17, 49, 36), argb(58, 47, 34)),
        CREAM(argb(246, 238, 220), argb(235, 224, 201), argb(221, 208, 180), argb(205, 191, 159), argb(168, 138, 94)),
        GOLD(argb(223, 191, 128), argb(210, 175, 106), argb(196, 158, 88), argb(180, 139, 74), argb(138, 106, 76))
    }

    /** [x] center and [base] ground line as canvas fractions; [height] as fraction of the canvas height. */
    data class Tree(val palette: Palette, val x: Float, val base: Float, val height: Float, val slim: Float = 0.72f)

    /** [back] is painted behind the photos, [front] over the photo cards (never over a photo). */
    data class Scene(val back: List<Tree>, val front: List<Tree>)

    private fun far(x: Float, base: Float, height: Float) = Tree(Palette.FAR, x, base, height, 0.5f)
    private fun mid(x: Float, base: Float, height: Float) = Tree(Palette.MID, x, base, height, 0.56f)

    /** Landscape 4:3 card with three fanned polaroids. */
    val POLAROIDS = Scene(
        back = listOf(
            far(0.068f, 0.82f, 0.625f), far(0.219f, 0.826f, 0.70f), far(0.359f, 0.82f, 0.61f), far(0.50f, 0.826f, 0.667f),
            far(0.641f, 0.82f, 0.61f), far(0.781f, 0.826f, 0.70f), far(0.932f, 0.82f, 0.625f),
            mid(-0.01f, 0.903f, 0.667f), mid(0.138f, 0.896f, 0.528f), mid(0.284f, 0.903f, 0.444f), mid(0.716f, 0.903f, 0.444f),
            mid(0.862f, 0.896f, 0.528f), mid(1.01f, 0.903f, 0.667f), mid(0.427f, 0.903f, 0.347f), mid(0.573f, 0.903f, 0.347f),
            Tree(Palette.GREEN, 0.156f, 0.965f, 0.417f), Tree(Palette.GREEN, 0.589f, 0.962f, 0.243f), Tree(Palette.GOLD, 0.417f, 0.965f, 0.229f)
        ),
        front = listOf(
            Tree(Palette.GREEN, 0.948f, 1.021f, 0.625f), Tree(Palette.GOLD, 0.026f, 1.021f, 0.597f),
            Tree(Palette.CREAM, 0.18f, 1.007f, 0.306f), Tree(Palette.DARK, 0.292f, 1.021f, 0.229f),
            Tree(Palette.GREEN, 0.513f, 1.017f, 0.201f), Tree(Palette.DARK, 0.698f, 1.021f, 0.229f),
            Tree(Palette.CREAM, 0.8125f, 1.01f, 0.285f)
        )
    )

    /** Square card: the photo tree stands in a clearing. */
    val PHOTO_TREE = Scene(
        back = listOf(
            far(0.05f, 0.86f, 0.62f), far(0.20f, 0.87f, 0.68f), far(0.35f, 0.86f, 0.56f), far(0.65f, 0.86f, 0.56f),
            far(0.80f, 0.87f, 0.68f), far(0.95f, 0.86f, 0.62f),
            mid(-0.02f, 0.93f, 0.60f), mid(0.13f, 0.92f, 0.44f), mid(0.87f, 0.92f, 0.44f), mid(1.02f, 0.93f, 0.60f),
            Tree(Palette.GOLD, 0.035f, 1.0f, 0.36f), Tree(Palette.GREEN, 0.965f, 1.0f, 0.40f),
            Tree(Palette.CREAM, 0.17f, 1.0f, 0.115f), Tree(Palette.DARK, 0.28f, 1.02f, 0.12f),
            Tree(Palette.DARK, 0.72f, 1.02f, 0.12f), Tree(Palette.GOLD, 0.82f, 1.0f, 0.11f)
        ),
        front = emptyList()
    )

    /** One tier in tree space (x: -0.5..0.5 around the trunk, y: 0 top .. 1 ground). */
    private class Tier(val apex: Float, val hem: Float, val halfWidth: Float)

    private val TIERS = listOf(Tier(0f, 0.295f, 0.21f), Tier(0.14f, 0.49f, 0.31f), Tier(0.29f, 0.68f, 0.405f), Tier(0.44f, 0.865f, 0.50f))
    /** Lowest point of a hem below its corners (quad control point sits at twice that). */
    private const val HEM_DROP = 0.0425f

    private val SNOW = argb(250, 250, 246)
    private val SNOW_GROUND = argb(214, 226, 217)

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

    fun drawBack(canvas: Canvas, w: Float, h: Float, scene: Scene) {
        // haze between the far trees
        canvas.drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.argb(0, 60, 130, 95), Color.argb(80, 60, 130, 95), Color.argb(0, 60, 130, 95)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
        })
        val (distant, near) = scene.back.partition { it.palette == Palette.FAR || it.palette == Palette.MID }
        distant.forEach { drawTree(canvas, w, h, it, shadowAlpha = 0) }
        canvas.drawPath(Path().apply {
            moveTo(0f, h * 0.903f)
            cubicTo(w * 0.26f, h * 0.858f, w * 0.52f, h * 0.924f, w, h * 0.882f)
            lineTo(w, h); lineTo(0f, h); close()
        }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SNOW_GROUND })
        near.forEach { drawTree(canvas, w, h, it, shadowAlpha = 90) }
        drawSnow(canvas, w, h)
    }

    fun drawFront(canvas: Canvas, w: Float, h: Float, scene: Scene) = scene.front.forEach { drawTree(canvas, w, h, it, shadowAlpha = 120) }

    private fun drawTree(canvas: Canvas, w: Float, h: Float, tree: Tree, shadowAlpha: Int) {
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
        val p = tree.palette
        fill.color = p.trunk
        canvas.drawRect(RectF(cx - 0.055f * tw, top + 0.8f * th, cx + 0.055f * tw, top + th), fill)
        // lowest tier first: every tier overlaps the one below
        val colors = intArrayOf(p.top, p.upper, p.lower, p.bottom)
        for (i in tiers.indices.reversed()) {
            fill.color = colors[i]
            canvas.drawPath(tiers[i], fill)
            if (shadowAlpha > 0) { // distant trees stay plain: detail there would compete with the photos
                fill.color = SNOW
                canvas.drawPath(hemSnow(TIERS[i], cx, top, tw, th), fill)
            }
        }
        if (shadowAlpha > 0) canvas.drawPath(tipSnow(cx, top, tw, th), fill)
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
            if (y > h * 0.2f) canvas.drawCircle(x, y, r, flake) // keep the title band clean
        }
    }
}
