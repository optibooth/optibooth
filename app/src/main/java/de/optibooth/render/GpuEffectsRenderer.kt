package de.optibooth.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import de.optibooth.core.Log
import androidx.annotation.RequiresApi
import de.optibooth.settings.PhotoLook
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Android 17 GPU-accelerated image effects using [HardwareRenderer], [RenderNode],
 * [HardwareBuffer]-backed [ImageReader], [RenderEffect], and AGSL [RuntimeShader].
 * Falls back to an identical CPU implementation ([LookMath]) / downscale-blur on older APIs,
 * oversized images or GPU failure.
 */
object GpuEffectsRenderer {

    private const val TAG = "GpuEffectsRenderer"

    /**
     * Renders a GPU Gaussian blur of [src] at [targetW] x [targetH] using [RenderEffect.createBlurEffect]
     * on a [HardwareRenderer] + [HardwareBuffer] pipeline.
     */
    fun renderBlur(src: Bitmap, targetW: Int, targetH: Int, radiusPx: Float): Bitmap {
        val outW = targetW.coerceAtLeast(1)
        val outH = targetH.coerceAtLeast(1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && radiusPx > 0.5f) {
            val gpuResult = renderWithHardwareNode(outW, outH) { node, canvas ->
                canvas.drawBitmap(src, null, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG))
                node.setRenderEffect(
                    RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
                )
            }
            if (gpuResult != null) return gpuResult
        }
        return renderBlurFallback(src, outW, outH)
    }

    /** Conservative GPU texture/HardwareBuffer limit; larger images take the CPU path. */
    private const val MAX_GPU_DIM = 8192

    /** Compiled AGSL programs per look (compilation is the expensive part). Values: RuntimeShader. */
    private val shaderCache = java.util.concurrent.ConcurrentHashMap<PhotoLook, Any>()

    /**
     * Applies [look] to [src] and returns a NEW mutable ARGB_8888 bitmap ([src] untouched), or
     * [src] itself for [PhotoLook.NONE]. GPU (AGSL, API 33+) and CPU fallback share the exact same
     * math ([LookMath]); all spatial parameters scale with the image so preview and print match.
     * [vignette] = false skips the look's own vignette (collages draw their own per slot).
     */
    fun applyPhotoLook(src: Bitmap, look: PhotoLook, vignette: Boolean = true): Bitmap {
        if (look == PhotoLook.NONE || src.isRecycled) return src
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && max(src.width, src.height) <= MAX_GPU_DIM) {
            val gpuResult = renderWithHardwareNode(src.width, src.height) { node, canvas ->
                canvas.drawBitmap(src, 0f, 0f, null)
                createAndroidRenderEffect(look, src.width.toFloat(), src.height.toFloat(), vignette)?.let {
                    node.setRenderEffect(it)
                }
            }
            if (gpuResult != null) return gpuResult
        }
        return applyPhotoLookCpu(src, look, vignette)
    }

    /**
     * [RenderEffect] for real-time 60fps live-view grading (the UI wraps it for Compose), or null
     * for [PhotoLook.NONE].
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createLiveViewEffect(
        look: PhotoLook,
        widthPx: Float = 1920f,
        heightPx: Float = 1080f,
        vignette: Boolean = true
    ): RenderEffect? {
        if (look == PhotoLook.NONE) return null
        return createAndroidRenderEffect(look, widthPx, heightPx, vignette)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createAndroidRenderEffect(
        look: PhotoLook,
        widthPx: Float,
        heightPx: Float,
        vignette: Boolean
    ): RenderEffect? {
        if (look == PhotoLook.NONE) return null
        val shader = shaderCache.getOrPut(look) { RuntimeShader(agslForLook(look)) } as RuntimeShader
        val w = max(1f, widthPx)
        val h = max(1f, heightPx)
        // uniforms + effect creation atomically: the effect snapshots the shader's uniforms
        return synchronized(shader) {
            shader.setFloatUniform("iResolution", w, h)
            shader.setFloatUniform("vigAmount", if (vignette) 1f else 0f)
            shader.setFloatUniform("bloomOffset", LookMath.bloomOffset(w.roundToInt(), h.roundToInt()).toFloat())
            RenderEffect.createRuntimeShaderEffect(shader, "contents")
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private inline fun renderWithHardwareNode(
        width: Int,
        height: Int,
        crossinline recordContent: (RenderNode, Canvas) -> Unit
    ): Bitmap? {
        var imageReader: ImageReader? = null
        var renderer: HardwareRenderer? = null
        var node: RenderNode? = null
        return try {
            val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1, usage)
            renderer = HardwareRenderer().apply {
                setSurface(imageReader.surface)
            }
            node = RenderNode("GpuEffectNode").apply {
                setPosition(0, 0, width, height)
                val canvas = beginRecording(width, height)
                try {
                    recordContent(this, canvas)
                } finally {
                    endRecording()
                }
            }
            renderer.setContentRoot(node)
            val syncResult = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            if (syncResult != HardwareRenderer.SYNC_OK && syncResult != HardwareRenderer.SYNC_REDRAW_REQUESTED) {
                Log.w(TAG, "HardwareRenderer syncAndDraw returned $syncResult")
            }
            val image = imageReader.acquireLatestImage() ?: return null
            image.use { img ->
                val hwBuffer = img.hardwareBuffer ?: return null
                hwBuffer.use { buf ->
                    val hwBmp = Bitmap.wrapHardwareBuffer(buf, ColorSpace.get(ColorSpace.Named.SRGB))
                        ?: return null
                    try {
                        hwBmp.copy(Bitmap.Config.ARGB_8888, true)
                    } finally {
                        hwBmp.recycle()
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "GPU HardwareRenderer fallback: ${t.message}")
            null
        } finally {
            node?.discardDisplayList()
            renderer?.destroy()
            imageReader?.close()
        }
    }

    private fun renderBlurFallback(src: Bitmap, outW: Int, outH: Int): Bitmap {
        val tinyW = (outW / 24).coerceIn(24, 96)
        val tinyH = (outH / 24).coerceIn(16, 64)
        val tiny = Bitmap.createScaledBitmap(src, tinyW, tinyH, true)
        return try {
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(tiny, null, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG))
            out
        } finally {
            tiny.recycle()
        }
    }

    /** CPU path: same math as the AGSL programs, processed in row bands (bounded heap use). */
    private fun applyPhotoLookCpu(src: Bitmap, look: PhotoLook, vignette: Boolean): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val offset = LookMath.bloomOffset(w, h)
        val halo = LookMath.haloRows(look, offset)
        val band = 64
        var y0 = 0
        while (y0 < h) {
            val y1 = min(h, y0 + band)
            val hy0 = max(0, y0 - halo)
            val hy1 = min(h, y1 + halo)
            val buf = IntArray(w * (hy1 - hy0))
            src.getPixels(buf, 0, w, 0, hy0, w, hy1 - hy0)
            val res = IntArray(w * (y1 - y0))
            LookMath.shade(look, buf, w, h, hy0, y0, y1, res, vignette, offset)
            out.setPixels(res, 0, w, 0, y0, w, y1 - y0)
            y0 = y1
        }
        return out
    }

    private fun agslForLook(look: PhotoLook): String = when (look) {
        PhotoLook.WARM_GOLD -> """
            uniform shader contents;
            uniform float2 iResolution;
            uniform float vigAmount;
            uniform float bloomOffset;
            half4 main(float2 fragCoord) {
                half4 c = contents.eval(fragCoord);
                float2 uv = fragCoord / iResolution - 0.5;
                float vig = mix(1.0, clamp(1.0 - dot(uv, uv) * 0.42, 0.72, 1.0), vigAmount);
                half3 graded = half3(
                    clamp(c.r * 1.10 + 0.03, 0.0, 1.0),
                    clamp(c.g * 1.04 + 0.015, 0.0, 1.0),
                    clamp(c.b * 0.88, 0.0, 1.0)
                ) * half(vig);
                return half4(graded, c.a);
            }
        """.trimIndent()
        PhotoLook.VINTAGE_FILM -> """
            uniform shader contents;
            uniform float2 iResolution;
            uniform float vigAmount;
            uniform float bloomOffset;
            half4 main(float2 fragCoord) {
                half4 c = contents.eval(fragCoord);
                half lum = dot(c.rgb, half3(0.299, 0.587, 0.114));
                half3 desaturated = mix(half3(lum), c.rgb, 0.78);
                // Lifted faded blacks + subtle warm highlights / cool shadows
                half3 film = clamp(desaturated * 0.94 + half3(0.045, 0.035, 0.055), 0.0, 1.0);
                float2 uv = fragCoord / iResolution - 0.5;
                float vig = mix(1.0, clamp(1.0 - dot(uv, uv) * 0.55, 0.65, 1.0), vigAmount);
                return half4(film * half(vig), c.a);
            }
        """.trimIndent()
        PhotoLook.BW_HIGH_CONTRAST -> """
            uniform shader contents;
            uniform float2 iResolution;
            uniform float vigAmount;
            uniform float bloomOffset;
            half4 main(float2 fragCoord) {
                half4 c = contents.eval(fragCoord);
                half lum = dot(c.rgb, half3(0.299, 0.587, 0.114));
                half contrast = clamp((lum - 0.5) * 1.32 + 0.5, 0.0, 1.0);
                float2 uv = fragCoord / iResolution - 0.5;
                float vig = mix(1.0, clamp(1.0 - dot(uv, uv) * 0.48, 0.70, 1.0), vigAmount);
                return half4(half3(contrast * half(vig)), c.a);
            }
        """.trimIndent()
        PhotoLook.SOFT_GLOW -> """
            uniform shader contents;
            uniform float2 iResolution;
            uniform float vigAmount;
            uniform float bloomOffset;
            half3 sampleBloom(float2 p) {
                half3 s = contents.eval(clamp(p, float2(0.0), iResolution - 1.0)).rgb;
                half lum = dot(s, half3(0.299, 0.587, 0.114));
                half weight = smoothstep(half(0.45), half(0.95), lum);
                return s * weight;
            }
            half4 main(float2 fragCoord) {
                half4 c = contents.eval(fragCoord);
                // tap distance scales with the image (LookMath.bloomOffset) → same look at any size
                float o = bloomOffset;
                float o2 = 2.0 * bloomOffset;
                half3 bloom = (
                    sampleBloom(fragCoord + float2( o,  0.0)) +
                    sampleBloom(fragCoord + float2(-o,  0.0)) +
                    sampleBloom(fragCoord + float2( 0.0,  o)) +
                    sampleBloom(fragCoord + float2( 0.0, -o)) +
                    sampleBloom(fragCoord + float2( o2,  o2)) +
                    sampleBloom(fragCoord + float2(-o2,  o2)) +
                    sampleBloom(fragCoord + float2( o2, -o2)) +
                    sampleBloom(fragCoord + float2(-o2, -o2))
                ) * half(0.125);
                half3 base = clamp(c.rgb * 1.02 + half3(0.012, 0.010, 0.010), 0.0, 1.0);
                // Screen-blend highlight bloom over the sharp base image (Pro-Mist / halation effect).
                half3 glow = half3(1.0) - (half3(1.0) - base) * (half3(1.0) - bloom * half(0.48));
                return half4(clamp(glow, 0.0, 1.0), c.a);
            }
        """.trimIndent()
        PhotoLook.NONE -> """
            uniform shader contents;
            uniform float2 iResolution;
            uniform float vigAmount;
            uniform float bloomOffset;
            half4 main(float2 fragCoord) { return contents.eval(fragCoord); }
        """.trimIndent()
    }
}

/**
 * Pure-Kotlin port of the AGSL look programs (identical formulas, JVM-testable). Pixels are
 * packed ARGB ints; colors are processed in 0..1 floats like the shader.
 */
internal object LookMath {

    /** SOFT_GLOW bloom tap distance: 6 px per 1000 px of the short side (≥ 1 px). */
    fun bloomOffset(w: Int, h: Int): Int = max(1, (min(w, h) * 0.006f).roundToInt())

    /** Extra rows a band needs above/below for neighbourhood taps. */
    fun haloRows(look: PhotoLook, bloomOffset: Int): Int = if (look == PhotoLook.SOFT_GLOW) 2 * bloomOffset else 0

    /**
     * Shades output rows [y0, y1) of a [w]x[h] image into [out] (row-major, (y1-y0)*w).
     * [src] holds full-width rows starting at image row [srcY0] and must include the halo.
     */
    fun shade(
        look: PhotoLook,
        src: IntArray,
        w: Int,
        h: Int,
        srcY0: Int,
        y0: Int,
        y1: Int,
        out: IntArray,
        vignette: Boolean,
        bloomOffset: Int
    ) {
        val srcRows = src.size / w
        fun px(x: Int, y: Int): Int {
            val cy = (y.coerceIn(0, h - 1) - srcY0).coerceIn(0, srcRows - 1)
            return src[cy * w + x.coerceIn(0, w - 1)]
        }
        val o = bloomOffset
        val taps = intArrayOf(o, 0, -o, 0, 0, o, 0, -o, 2 * o, 2 * o, -2 * o, 2 * o, 2 * o, -2 * o, -2 * o, -2 * o)
        for (y in y0 until y1) {
            for (x in 0 until w) {
                val c = px(x, y)
                val a = c ushr 24
                var r = ((c shr 16) and 0xFF) / 255f
                var g = ((c shr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f
                val ux = (x + 0.5f) / w - 0.5f
                val uy = (y + 0.5f) / h - 0.5f
                val d2 = ux * ux + uy * uy
                fun vig(k: Float, lo: Float): Float = if (vignette) (1f - d2 * k).coerceIn(lo, 1f) else 1f
                when (look) {
                    PhotoLook.NONE -> Unit
                    PhotoLook.WARM_GOLD -> {
                        val v = vig(0.42f, 0.72f)
                        r = clamp01(r * 1.10f + 0.03f) * v
                        g = clamp01(g * 1.04f + 0.015f) * v
                        b = clamp01(b * 0.88f) * v
                    }
                    PhotoLook.VINTAGE_FILM -> {
                        val lum = luma(r, g, b)
                        val v = vig(0.55f, 0.65f)
                        r = clamp01((lum + (r - lum) * 0.78f) * 0.94f + 0.045f) * v
                        g = clamp01((lum + (g - lum) * 0.78f) * 0.94f + 0.035f) * v
                        b = clamp01((lum + (b - lum) * 0.78f) * 0.94f + 0.055f) * v
                    }
                    PhotoLook.BW_HIGH_CONTRAST -> {
                        val v = vig(0.48f, 0.70f)
                        val k = clamp01((luma(r, g, b) - 0.5f) * 1.32f + 0.5f) * v
                        r = k; g = k; b = k
                    }
                    PhotoLook.SOFT_GLOW -> {
                        var br = 0f
                        var bg = 0f
                        var bb = 0f
                        for (i in taps.indices step 2) {
                            val s = px(x + taps[i], y + taps[i + 1])
                            val sr = ((s shr 16) and 0xFF) / 255f
                            val sg = ((s shr 8) and 0xFF) / 255f
                            val sb = (s and 0xFF) / 255f
                            val wgt = smoothstep(0.45f, 0.95f, luma(sr, sg, sb))
                            br += sr * wgt; bg += sg * wgt; bb += sb * wgt
                        }
                        br *= 0.125f; bg *= 0.125f; bb *= 0.125f
                        val baseR = clamp01(r * 1.02f + 0.012f)
                        val baseG = clamp01(g * 1.02f + 0.010f)
                        val baseB = clamp01(b * 1.02f + 0.010f)
                        r = clamp01(1f - (1f - baseR) * (1f - br * 0.48f))
                        g = clamp01(1f - (1f - baseG) * (1f - bg * 0.48f))
                        b = clamp01(1f - (1f - baseB) * (1f - bb * 0.48f))
                    }
                }
                out[(y - y0) * w + x] = (a shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
            }
        }
    }

    private fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b
    private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    private fun to8(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
