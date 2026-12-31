package de.optibooth.ui.attract

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import de.optibooth.render.ColorMath
import de.optibooth.settings.AttractMood
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Time of a scene. Read [ms] only while drawing: it changes with every frame. */
@Stable
internal class SceneClock {
    private val passed = mutableLongStateOf(0L)
    val ms: Long get() = passed.longValue

    suspend fun run() {
        val start = withFrameMillis { it } - passed.longValue
        while (true) withFrameMillis { passed.longValue = it - start }
    }
}

@Composable
internal fun rememberSceneClock(): SceneClock {
    val clock = remember { SceneClock() }
    LaunchedEffect(clock) { clock.run() }
    return clock
}

/** Light that flows in the [colors] of the photo at hand. */
@Composable
internal fun AttractBackdrop(colors: PhotoColors, mood: AttractMood, clock: SceneClock, modifier: Modifier = Modifier) {
    val isParty = mood == AttractMood.PARTY
    val a = backdropColor(colors.first, if (isParty) 0.46f else 0.36f, isParty)
    val b = backdropColor(colors.second, if (isParty) 0.36f else 0.27f, isParty)
    val c = backdropColor(colors.third, if (isParty) 0.17f else 0.12f, isParty)
    val flow = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) remember { FlowShader() } else null
    // Nothing in it is sharp: computed small and enlarged, it costs a ninth.
    Canvas(
        modifier.fillMaxSize().layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth / COARSE + 1, constraints.maxHeight / COARSE + 1))
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = COARSE.toFloat()
                    scaleY = COARSE.toFloat()
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            }
        }
    ) {
        // All speeds are multiples of 1/100: after this time everything is back where it was.
        val t = (clock.ms / 1000.0 * (if (isParty) 2 else 1) % (200 * PI)).toFloat()
        if (flow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) drawRect(flow.brush(size, t, a.value, b.value, c.value, if (isParty) 1f else 0f))
        else drawGlow(t, a.value, b.value, c.value)
    }
}

@Composable
private fun backdropColor(color: Int, lightness: Float, isParty: Boolean): State<Color> = animateColorAsState(
    Color(ColorMath.withLightness(color, lightness, if (isParty) 1f else 0.78f)), tween(COLOR_MS), label = "attractColor"
)

/** Before Android 13: three glows that drift. */
private fun DrawScope.drawGlow(t: Float, a: Color, b: Color, c: Color) {
    drawRect(c)
    val r = size.maxDimension * 0.62f
    drawRect(Brush.radialGradient(listOf(a, Color.Transparent), Offset(size.width * (0.3f + 0.2f * sin(t * 0.11f)), size.height * (0.35f + 0.2f * cos(t * 0.09f))), r))
    drawRect(Brush.radialGradient(listOf(b, Color.Transparent), Offset(size.width * (0.75f + 0.18f * cos(t * 0.08f)), size.height * (0.7f + 0.2f * sin(t * 0.13f))), r))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class FlowShader {
    private val shader = RuntimeShader(FLOW)

    fun brush(size: Size, time: Float, a: Color, b: Color, c: Color, party: Float): Brush {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("party", party)
        shader.setColorUniform("a", a.toArgb())
        shader.setColorUniform("b", b.toArgb())
        shader.setColorUniform("c", c.toArgb())
        return ShaderBrush(shader)
    }
}

// Folded sine waves instead of noise: cheap enough for a tablet that runs it all evening. The last
// line of dither keeps dark gradients free of bands.
private const val FLOW = """
uniform float2 size;
uniform float time;
uniform float party;
layout(color) uniform half4 a;
layout(color) uniform half4 b;
layout(color) uniform half4 c;
half4 main(float2 p) {
    float2 uv = p / min(size.x, size.y);
    float2 q = uv * 1.35;
    q += 0.38 * float2(sin(q.y * 1.9 + time * 0.23), cos(q.x * 1.6 - time * 0.19));
    q += 0.21 * float2(sin(q.y * 3.1 - time * 0.17), cos(q.x * 2.7 + time * 0.29));
    float m = 0.5 + 0.5 * sin(q.x * 2.1 + q.y * 0.8 + time * 0.13);
    float n = 0.5 + 0.5 * cos(q.y * 2.4 - q.x * 0.9 - time * 0.11);
    half3 col = mix(c.rgb, a.rgb, half(m * m));
    col = mix(col, b.rgb, half(n * n * 0.75));
    float ridge = pow(max(0.0, 0.5 + 0.5 * sin((q.x + q.y) * 3.2 + time * 0.31)), 9.0);
    col += a.rgb * half(ridge * 0.35);
    float2 d = uv - float2(size.x / min(size.x, size.y) * 0.5, -0.15);
    float ray = pow(max(0.0, 0.5 + 0.5 * sin(atan(d.x, d.y) * 11.0 + time * 0.43)), 5.0) * (1.0 - smoothstep(0.1, 1.5, length(d)));
    col += mix(a.rgb, half3(1.0), 0.25) * half(ray * 0.55 * party);
    float2 e = p / size - 0.5;
    col *= half(1.0 - 0.9 * dot(e, e));
    float grain = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
    return half4(col + half(grain / 160.0), 1.0);
}
"""

/** One computed pixel covers this many in each direction. */
private const val COARSE = 3
private const val COLOR_MS = 2_400
