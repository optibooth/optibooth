package de.optibooth.ui.setup

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.ui.components.TemplateLoader
import de.optibooth.ui.BoothMotion
import kotlin.math.min
import kotlinx.coroutines.delay

private class Showcase(val mode: CaptureMode, val style: CollageStyle, val angle: Float)

/** Templates that fit any event, and how their print lies on the pile. */
private val PRINTS = listOf(
    Showcase(CaptureMode.POLAROID_FAN_3, CollageStyle.ANALOG, -7f),
    Showcase(CaptureMode.STRIP_3, CollageStyle.MAGAZINE, 5f),
    Showcase(CaptureMode.SHAPE_STAR, CollageStyle.FESTIVE, -3f),
    Showcase(CaptureMode.HERO_POLAROIDS_4, CollageStyle.MAGAZINE, 8f),
    Showcase(CaptureMode.STORY_3, CollageStyle.FESTIVE, 2f)
)
private const val FIRST_DROP_MS = 150L
private const val NEXT_DROP_MS = 1_500L

/** The same prints for other screens. */
internal suspend fun samplePrints(title: String, load: TemplateLoader): List<Bitmap> = PRINTS.mapNotNull { load(it.mode, CollageLook(it.style), title) }

/**
 * What comes out of the booth, while there is no camera image to show yet: prints drop onto a pile
 * one after the other. They are the real templates, drawn by the real renderer.
 */
@Composable
internal fun PrintShowcase(
    title: String,
    onLoadTemplatePrint: TemplateLoader,
    modifier: Modifier = Modifier
) {
    val prints = remember { mutableStateMapOf<Int, Bitmap>() }
    /** The print on top; all before it lie below. */
    var top by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        PRINTS.forEachIndexed { i, p -> onLoadTemplatePrint(p.mode, CollageLook(p.style), title)?.let { prints[i] = it } }
    }
    LaunchedEffect(Unit) {
        delay(FIRST_DROP_MS)
        while (true) {
            top++
            delay(NEXT_DROP_MS)
        }
    }
    val sway = rememberInfiniteTransition(label = "showcase").animateFloat(-1f, 1f, BoothMotion.breath(), label = "sway")
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = min(maxWidth * 0.74f, maxHeight * 0.74f)
        // Older prints are covered anyway: only the last few are drawn.
        for (n in (top - PRINTS.size + 1).coerceAtLeast(0)..top) {
            androidx.compose.runtime.key(n) {
                val i = n % PRINTS.size
                prints[i]?.let { Print(it, PRINTS[i].angle, side, Modifier.zIndex(n.toFloat()).graphicsLayer { if (n == top) rotationZ = sway.value * 0.6f }) }
            }
        }
    }
}

/** A print with a white border that drops onto the table. */
@Composable
internal fun Print(picture: Bitmap, angle: Float, maxSide: Dp, modifier: Modifier = Modifier) {
    val drop = remember { Animatable(0f) }
    val aspect = picture.width / picture.height.coerceAtLeast(1).toFloat()
    LaunchedEffect(Unit) { drop.animateTo(1f, BoothMotion.drop()) }
    Box(
        modifier
            .graphicsLayer {
                val t = drop.value
                val s = 1f + (1f - t) * 0.5f
                scaleX = s
                scaleY = s
                translationY = (1f - t) * -size.height * 0.35f
                rotationZ = angle + (1f - t) * angle * 1.6f
                alpha = (t * 2.5f).coerceIn(0f, 1f)
            }
            .shadow(14.dp)
            .background(Color.White)
            .padding(maxSide * 0.03f)
    ) {
        Image(
            remember(picture) { picture.asImageBitmap() },
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.width(maxSide * min(1f, aspect)).aspectRatio(aspect)
        )
    }
}
