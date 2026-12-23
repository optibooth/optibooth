package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import com.caverock.androidsvg.RenderOptions
import com.caverock.androidsvg.SVG
import java.util.Random
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Print-grade render building blocks used by [CollageRenderer]:
 * - exact-pixel photo resampling (2x box halvings + one final <2x step) and output sharpening
 * - anti-aliased shape masks via [BitmapShader] (no clipPath dependency)
 * - vector stickers (AndroidSVG) with soft raster shadows; vector stays crisp on top
 * - procedural textures (grain/mottle) for background and frame layers only
 */
internal object PrintRender {

    data class Shadow(val blur: Float, val dx: Float, val dy: Float, val color: Int)

    enum class Blend { OVERLAY, MULTIPLY, SCREEN }

    // ---------------- Photos ----------------

    /**
     * Crops [srcRect] out of [src] and resamples it to exactly [tw]x[th] px with progressive
     * 2x box halvings. Returns a new mutable bitmap; [src] is left untouched.
     */
    fun resampleExact(src: Bitmap, srcRect: Rect, tw: Int, th: Int): Bitmap {
        val w = tw.coerceAtLeast(1)
        val h = th.coerceAtLeast(1)
        val safe = Rect(
            srcRect.left.coerceIn(0, src.width - 1),
            srcRect.top.coerceIn(0, src.height - 1),
            srcRect.right.coerceIn(1, src.width),
            srcRect.bottom.coerceIn(1, src.height)
        )
        var cur = Bitmap.createBitmap(src, safe.left, safe.top, safe.width().coerceAtLeast(1), safe.height().coerceAtLeast(1))
        var owned = cur !== src
        repeat(ImageMath.halvingSteps(cur.width, cur.height, w, h)) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (owned && next !== cur) cur.recycle()
            cur = next
            owned = true
        }
        if (cur.width != w || cur.height != h) {
            val next = Bitmap.createScaledBitmap(cur, w, h, true)
            if (owned && next !== cur) cur.recycle()
            cur = next
            owned = true
        }
        if (!owned || !cur.isMutable || cur.config != Bitmap.Config.ARGB_8888) {
            val copy = cur.copy(Bitmap.Config.ARGB_8888, true)
            if (owned) cur.recycle()
            cur = copy
        }
        return cur
    }

    /** Output sharpening for print (in place). Mild: radius 1, amount 0.5, threshold 2. */
    fun sharpen(bmp: Bitmap, amount: Float = 0.5f) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val out = ImageMath.unsharpMask(px, w, h, radius = 1, amount = amount, threshold = 2)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
    }

    /** Draws [bmp] scaled into [dst], masked by an anti-aliased rounded rect (radius 0 → rect). */
    fun drawBitmapMasked(canvas: Canvas, bmp: Bitmap, dst: RectF, radius: Float) {
        val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(dst.width() / bmp.width, dst.height() / bmp.height)
                postTranslate(dst.left, dst.top)
            })
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        if (radius > 0f) canvas.drawRoundRect(dst, radius, radius, p) else canvas.drawRect(dst, p)
    }

    // ---------------- Vectors ----------------

    /** SVG sticker: optional soft shadow (blurred raster) + crisp vector render on top. */
    fun drawSticker(canvas: Canvas, svg: SVG, dst: RectF, rotationDeg: Float = 0f, shadow: Shadow? = null, alpha: Float = 1f) {
        if (dst.width() < 1f || dst.height() < 1f) return
        val layer = alpha < 0.999f
        // bounded offscreen layer (rotated sticker + shadow), not a full-canvas layer per sticker
        if (layer) {
            val b = stickerLayerBounds(
                dst.left, dst.top, dst.right, dst.bottom, rotationDeg,
                shadow?.let { (it.blur * 2.5f).roundToInt() + 2 + max(kotlin.math.abs(it.dx), kotlin.math.abs(it.dy)) } ?: 0f
            )
            canvas.saveLayerAlpha(RectF(b[0], b[1], b[2], b[3]), (alpha.coerceIn(0f, 1f) * 255).roundToInt())
        }
        if (shadow != null && shadow.blur >= 0.5f) {
            val pad = (shadow.blur * 2.5f).roundToInt() + 2
            val tmp = Bitmap.createBitmap(dst.width().roundToInt() + 2 * pad, dst.height().roundToInt() + 2 * pad, Bitmap.Config.ARGB_8888)
            svg.renderToCanvas(Canvas(tmp), RenderOptions().viewPort(pad.toFloat(), pad.toFloat(), dst.width(), dst.height()))
            val off = IntArray(2)
            val mask = tmp.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(shadow.blur, BlurMaskFilter.Blur.NORMAL) }, off)
            tmp.recycle()
            canvas.save()
            canvas.rotate(rotationDeg, dst.centerX(), dst.centerY())
            canvas.drawBitmap(
                mask,
                dst.left - pad + off[0] + shadow.dx,
                dst.top - pad + off[1] + shadow.dy,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = shadow.color }
            )
            canvas.restore()
            mask.recycle()
        }
        canvas.save()
        canvas.rotate(rotationDeg, dst.centerX(), dst.centerY())
        svg.renderToCanvas(canvas, RenderOptions().viewPort(dst.left, dst.top, dst.width(), dst.height()))
        canvas.restore()
        if (layer) canvas.restore()
    }

    /**
     * Axis-aligned bounds (l, t, r, b) of a rect rotated by [rotationDeg] around its center and
     * grown by [margin] (+1 px AA) — the minimal layer a faded sticker needs.
     */
    fun stickerLayerBounds(l: Float, t: Float, r: Float, b: Float, rotationDeg: Float, margin: Float): FloatArray {
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val rad = Math.toRadians(rotationDeg.toDouble())
        val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
        val sn = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
        val hw = (r - l) / 2f
        val hh = (b - t) / 2f
        val ex = hw * c + hh * sn + margin + 1f
        val ey = hw * sn + hh * c + margin + 1f
        return floatArrayOf(cx - ex, cy - ey, cx + ex, cy + ey)
    }

    /** Concave 4-point sparkle. */
    fun sparklePath(cx: Float, cy: Float, r: Float, waist: Float = 0.12f): Path = Path().apply {
        val k = r * waist
        moveTo(cx, cy - r)
        quadTo(cx + k, cy - k, cx + r, cy)
        quadTo(cx + k, cy + k, cx, cy + r)
        quadTo(cx - k, cy + k, cx - r, cy)
        quadTo(cx - k, cy - k, cx, cy - r)
        close()
    }

    fun softShadowRect(canvas: Canvas, rect: RectF, radius: Float, blur: Float, dy: Float, alpha: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha.coerceIn(0, 255), 0, 0, 0)
            maskFilter = BlurMaskFilter(blur.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val r = RectF(rect.left, rect.top + dy, rect.right, rect.bottom + dy)
        if (radius > 0f) canvas.drawRoundRect(r, radius, radius, p) else canvas.drawRect(r, p)
    }

    // ---------------- Text ----------------

    /**
     * Centered single-line text with optional soft shadow and outline (all vector).
     * [paint] carries typeface/size/color/shader; it is not mutated.
     */
    fun drawTextStyled(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        paint: Paint,
        outlineColor: Int? = null,
        outlineWidth: Float = 0f,
        shadow: Shadow? = null
    ) {
        if (shadow != null) {
            val sp = Paint(paint).apply {
                shader = null
                color = shadow.color
                maskFilter = BlurMaskFilter(shadow.blur.coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
                if (outlineColor != null && outlineWidth > 0f) {
                    style = Paint.Style.FILL_AND_STROKE
                    strokeWidth = outlineWidth
                    strokeJoin = Paint.Join.ROUND
                }
            }
            canvas.drawText(text, x + shadow.dx, baseline + shadow.dy, sp)
        }
        if (outlineColor != null && outlineWidth > 0f) {
            val op = Paint(paint).apply {
                shader = null
                color = outlineColor
                style = Paint.Style.STROKE
                strokeWidth = outlineWidth
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawText(text, x, baseline, op)
        }
        canvas.drawText(text, x, baseline, paint)
    }

    // ---------------- Textures (background / frame layers only) ----------------

    private val noiseCache = HashMap<Long, Bitmap>()

    /** Cached deterministic gaussian gray-noise tile. Never recycled (shared, immutable). */
    fun noiseTile(size: Int, seed: Long, spread: Int): Bitmap = synchronized(noiseCache) {
        val key = (size.toLong() shl 40) xor (seed shl 8) xor spread.toLong()
        noiseCache[key]?.takeIf { !it.isRecycled }?.let { return it }
        val rnd = Random(seed)
        val px = IntArray(size * size) {
            val v = (128 + rnd.nextGaussian() * spread).roundToInt().coerceIn(0, 255)
            Color.rgb(v, v, v)
        }
        Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).also { noiseCache[key] = it }
    }

    /** Fine paper/film grain tile (512px). */
    fun grainTile(): Bitmap = noiseTile(512, 11L, 26)

    /** Coarse mottle tile (64px, meant to be scaled up with filtering). */
    fun mottleTile(): Bitmap = noiseTile(64, 7L, 22)

    /** Fills [rect] (rounded by [radius]) with a tiled texture using a true separable blend. */
    fun texture(canvas: Canvas, rect: RectF, radius: Float, tile: Bitmap, scale: Float, blend: Blend, alpha: Int) {
        if (tile.isRecycled) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(rect.left, rect.top)
                })
            }
            this.alpha = alpha.coerceIn(0, 255)
            applyBlend(this, blend)
        }
        if (radius > 0f) canvas.drawRoundRect(rect, radius, radius, p) else canvas.drawRect(rect, p)
    }

    /**
     * API 29+: real [BlendMode]. Below: PorterDuff OVERLAY/SCREEN are proper separable modes,
     * but PorterDuff.MULTIPLY is Skia "modulate" (Sc·Dc, no src-over term → darkens everything),
     * so MULTIPLY falls back to DARKEN (close visual match for low-alpha grunge textures).
     */
    fun applyBlend(paint: Paint, blend: Blend) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (blend) {
                Blend.OVERLAY -> BlendMode.OVERLAY
                Blend.MULTIPLY -> BlendMode.MULTIPLY
                Blend.SCREEN -> BlendMode.SCREEN
            }
        } else {
            paint.xfermode = PorterDuffXfermode(
                when (blend) {
                    Blend.OVERLAY -> PorterDuff.Mode.OVERLAY
                    Blend.MULTIPLY -> PorterDuff.Mode.DARKEN
                    Blend.SCREEN -> PorterDuff.Mode.SCREEN
                }
            )
        }
    }

    /** Radial edge darkening (background layer). */
    fun vignette(canvas: Canvas, w: Int, h: Int, strength: Int) {
        val r = max(w, h) * 0.75f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w / 2f, h / 2f, r,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(strength.coerceIn(0, 255), 0, 0, 0)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }
}
