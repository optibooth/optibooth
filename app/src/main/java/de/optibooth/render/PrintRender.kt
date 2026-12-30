package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import java.util.Random
import kotlin.math.roundToInt

/**
 * Print-grade render building blocks used by [CollageRenderer]:
 * - exact-pixel photo resampling (2x box halvings + one final <2x step) and output sharpening
 * - anti-aliased shape masks via [BitmapShader] (no clipPath dependency)
 * - procedural grain for the paper only
 */
internal object PrintRender {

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

    /** Draws [bmp] scaled into [dst], masked by an anti-aliased rounded rect (radius 0 → rect) or by [outline]. */
    fun drawBitmapMasked(canvas: Canvas, bmp: Bitmap, dst: RectF, radius: Float, outline: Path? = null) {
        val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(dst.width() / bmp.width, dst.height() / bmp.height)
                postTranslate(dst.left, dst.top)
            })
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        if (outline != null) canvas.drawPath(outline, p) else if (radius > 0f) canvas.drawRoundRect(dst, radius, radius, p) else canvas.drawRect(dst, p)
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
}
