package de.optibooth.ui.attract

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.ColorMath
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Writes its content from left to right, then a gleam runs over it from time to time. */
@Composable
internal fun WrittenTitle(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val written = remember { Animatable(0f) }
    val gleam = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(BoothMotion.SCENE_MS.toLong())
        written.animateTo(1f, tween(WRITE_MS, easing = FastOutSlowInEasing))
        while (true) {
            gleam.snapTo(0f)
            gleam.animateTo(1f, tween(GLEAM_MS, easing = FastOutSlowInEasing))
            delay(GLEAM_PAUSE_MS)
        }
    }
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val g = gleam.value
                if (g > 0f && g < 1f) {
                    val x = size.width * (-0.2f + 1.4f * g)
                    val w = size.height * 0.9f
                    drawRect(
                        Brush.linearGradient(
                            listOf(AccentChampagne.copy(alpha = 0f), AccentChampagne, AccentChampagne.copy(alpha = 0f)),
                            Offset(x - w, 0f), Offset(x + w, size.height * 0.5f)
                        ),
                        blendMode = BlendMode.SrcAtop
                    )
                }
                val p = written.value
                if (p < 1f) {
                    val soft = size.width * 0.16f
                    val x = (size.width + soft) * p
                    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), x - soft, x), blendMode = BlendMode.DstIn)
                }
            }
    ) { content() }
}

/** The shutter as an invitation: light runs around it, rings go out from it. [onLens]: middle and radius in the root. */
@Composable
internal fun StartRing(isCompact: Boolean, colors: PhotoColors, clock: SceneClock, isEnabled: Boolean, onLens: (Offset, Float) -> Unit, onStart: () -> Unit) {
    val side = if (isCompact) 92.dp else 116.dp
    val light = Color(ColorMath.withLightness(colors.first, 0.72f, 1f))
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = if (!isEnabled) Modifier else Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Button,
            onClick = onStart
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(side).onGloballyPositioned { it.boundsInRoot().let { r -> onLens(r.center, r.width / 2) } }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                val line = 5.dp.toPx()
                for (k in 0..1) {
                    val p = ((clock.ms + k * SONAR_MS / 2) % SONAR_MS) / SONAR_MS.toFloat()
                    drawCircle(Color.White.copy(alpha = 0.5f * (1 - p) * (1 - p)), r * (1f + 0.62f * p), style = Stroke(line * (1 - p) * 0.7f + 1f))
                }
                drawCircle(Color.Black.copy(alpha = 0.38f), r)
                drawCircle(Color.White.copy(alpha = 0.35f), r - line / 2, style = Stroke(line))
                withTransform({ rotate((clock.ms % TURN_MS) * 360f / TURN_MS) }) {
                    drawCircle(
                        Brush.sweepGradient(
                            0f to Color.Transparent, 0.35f to light.copy(alpha = 0.5f), 0.62f to light, 0.74f to Color.White, 0.745f to Color.Transparent,
                            1f to Color.Transparent
                        ),
                        r - line / 2, style = Stroke(line * 1.35f)
                    )
                }
                val breath = 1f + 0.035f * sin((clock.ms % BREATH_MS) * 2 * PI / BREATH_MS).toFloat()
                drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFE9E2D4)), radius = r * 0.78f), r * 0.76f * breath)
            }
            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = Color.Black, modifier = Modifier.size(side * 0.36f))
        }
        Spacer(Modifier.height(if (isCompact) 14.dp else 18.dp))
        Text(
            stringResource(R.string.attract_cta),
            style = TextStyle(
                color = Color.White, fontSize = if (isCompact) 20.sp else 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp,
                shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 16f)
            )
        )
    }
}

/** Paper snippets that tumble down in front of everything. */
@Composable
internal fun Confetti(colors: PhotoColors, clock: SceneClock) {
    val palette = remember(colors) {
        listOf(colors.first, colors.second, colors.third).map { Color(ColorMath.withLightness(it, 0.66f, 1f)) } + listOf(Color.White, AccentChampagne)
    }
    Canvas(Modifier.fillMaxSize()) {
        val s = clock.ms / 1000.0
        val unit = size.minDimension
        for (i in 0 until SNIPPETS) {
            fun rnd(k: Int) = (i * 0.7548776662 + k * 0.3819660113 + i * k * 0.1234567).let { it - kotlin.math.floor(it) }
            val fall = 0.055 + 0.075 * rnd(1)
            val y = (rnd(2) + s * fall) % 1.0
            val x = rnd(3) + 0.025 * sin(s * (0.7 + rnd(4)) + i)
            val w = unit * (0.007f + 0.007f * rnd(5).toFloat())
            // Turned on edge it is seen as a line: that makes it paper.
            val flip = abs(sin(s * (1.6 + 2 * rnd(6)) + i)).toFloat()
            withTransform({
                translate((x * size.width).toFloat(), (y * 1.1 * size.height - 0.05 * size.height).toFloat())
                rotate((s * 50 * (rnd(7) - 0.5) + i * 47).toFloat(), Offset.Zero)
            }) {
                drawRect(palette[i % palette.size].copy(alpha = 0.85f), Offset(-w / 2, -w * flip), Size(w, 2 * w * flip + 1f))
            }
        }
    }
}

private const val SNIPPETS = 70
private const val WRITE_MS = 1_800
private const val GLEAM_MS = 1_600
private const val GLEAM_PAUSE_MS = 7_000L
private const val SONAR_MS = 2_800L
private const val TURN_MS = 2_600L
private const val BREATH_MS = 2_800L
