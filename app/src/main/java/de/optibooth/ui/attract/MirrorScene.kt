package de.optibooth.ui.attract

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import de.optibooth.settings.AttractMood
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.delay

/** What the mirror wears for a while. */
internal data class MirrorStyle(val look: PhotoLook, val frameId: String?)

/** Looks and frames take turns, starting with those of the event. Unit-tested. */
internal class MirrorStyles(eventLook: PhotoLook, private val frames: List<String>, /** Before Android 13 the live view cannot wear looks. */ canLook: Boolean = true) {
    private val looks = if (canLook) (listOf(eventLook) + SHOWN).distinct() else listOf(eventLook)

    /** Every other style is without a frame, all over the screen: that is what catches the eye from afar. */
    operator fun get(n: Int): MirrorStyle = MirrorStyle(looks[n % looks.size], if (n % 2 == 1 && frames.isNotEmpty()) frames[n / 2 % frames.size] else null)

    private companion object {
        val SHOWN = listOf(PhotoLook.WARM_GOLD, PhotoLook.NONE, PhotoLook.BW_HIGH_CONTRAST, PhotoLook.VINTAGE_FILM)
    }
}

/** The live picture; a wave of light runs over it and leaves the next look and frame behind. */
@Composable
internal fun MirrorScene(first: Int, styles: MirrorStyles, mood: AttractMood, /** The wave that brings this style sets out. */ onStyle: (Int) -> Unit, mirror: @Composable (MirrorStyle) -> Unit) {
    var shown by remember { mutableIntStateOf(first) }
    /** Already made, but not seen yet: its frame takes a moment to be drawn. */
    var coming by remember { mutableStateOf<Int?>(null) }
    val wave = remember { Animatable(0f) }
    LaunchedEffect(mood) {
        coming = null
        onStyle(shown)
        while (true) {
            delay(AttractPlan.mirrorStyleMs(mood) - PREPARE_MS - WAVE_MS)
            // Nothing new to leave behind: no wave.
            if (styles[shown + 1] == styles[shown]) continue
            wave.snapTo(0f)
            coming = shown + 1
            delay(PREPARE_MS)
            onStyle(shown + 1)
            wave.animateTo(1f, tween(WAVE_MS, easing = BoothMotion.Travel))
            shown++
            coming = null
        }
    }
    // Read here, not while drawing: after the wave [coming] is reset one frame before the old picture
    // is taken away. Read in between, that picture would be drawn once more without its clip.
    val next = coming
    Box(Modifier.fillMaxSize()) {
        for (n in listOfNotNull(shown, next)) {
            key(n) {
                Box(Modifier.fillMaxSize().drawWithContent {
                    // Frames leave room around them: the old picture must be gone there, not only covered.
                    if (next == null) drawContent()
                    else clipPath(waveFront(size, wave.value), if (n == next) ClipOp.Intersect else ClipOp.Difference) { this@drawWithContent.drawContent() }
                }) { mirror(styles[n]) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (next == null || wave.value <= 0f) return@Canvas
            val x = frontX(size, wave.value)
            val half = size.minDimension * 0.22f
            val lean = size.height * LEAN / 2
            // Across the leaning front: the gradient turns with it.
            val nx = 1f / (1f + LEAN * LEAN)
            val from = Offset(x - half * nx, size.height / 2 - half * nx * LEAN)
            val to = Offset(x + half * nx, size.height / 2 + half * nx * LEAN)
            val band = Path().apply {
                moveTo(x + lean - 2 * half, 0f); lineTo(x + lean + 2 * half, 0f)
                lineTo(x - lean + 2 * half, size.height); lineTo(x - lean - 2 * half, size.height); close()
            }
            drawPath(
                band,
                Brush.linearGradient(
                    0f to Color.Transparent, 0.35f to AccentChampagne.copy(alpha = 0.28f), 0.5f to Color.White.copy(alpha = 0.95f),
                    0.65f to AccentChampagne.copy(alpha = 0.28f), 1f to Color.Transparent, start = from, end = to
                ),
                blendMode = BlendMode.Plus
            )
        }
    }
}

/** Middle of the front between far left and far right of the screen. */
private fun frontX(size: Size, progress: Float): Float {
    val margin = size.height * LEAN / 2 + size.minDimension * 0.25f
    return -margin + (size.width + 2 * margin) * progress
}

/** All that the wave has already passed. */
private fun waveFront(size: Size, progress: Float): Path = Path().apply {
    val x = frontX(size, progress)
    val lean = size.height * LEAN / 2
    moveTo(-size.width, 0f); lineTo(x + lean, 0f); lineTo(x - lean, size.height); lineTo(-size.width, size.height); close()
}

private const val LEAN = 0.35f
private const val PREPARE_MS = 1_000L
private const val WAVE_MS = 1_100
