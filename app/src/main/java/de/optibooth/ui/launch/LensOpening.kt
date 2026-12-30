package de.optibooth.ui.launch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import de.optibooth.R
import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Geometry of a lens that opens: six blades which turn while they part. Unit-tested. */
internal object LensGeometry {
    private const val BLADES = 6

    /** A hexagon reaches this part of its radius everywhere. */
    private const val INNER = 0.866f

    /** Up to here the blades open inside the lens of the icon, then the view goes through it. */
    const val THROUGH = 0.3f

    /** Radius at which the opening covers all of [size] from [center]. */
    fun fullRadius(center: Offset, size: Size): Float {
        val dx = max(center.x, size.width - center.x)
        val dy = max(center.y, size.height - center.y)
        return hypot(dx, dy) / INNER * 1.02f
    }

    /** Opening at [progress] 0..1; [lens]: radius of the lens it starts in. Grows by the same factor each moment. */
    fun radius(progress: Float, lens: Float, full: Float): Float = when {
        progress <= 0f -> 0f
        progress < THROUGH -> lens * (progress / THROUGH)
        else -> lens * (full / lens).coerceAtLeast(1f).pow((progress - THROUGH) / (1f - THROUGH))
    }

    fun opening(center: Offset, radius: Float, progress: Float): Path = Path().apply {
        val turn = (1f - progress) * -2f * PI.toFloat() / 3f
        for (i in 0 until BLADES) {
            val a = turn + i * 2f * PI.toFloat() / BLADES
            val x = center.x + radius * cos(a)
            val y = center.y + radius * sin(a)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/** Opens like a lens onto what lies below. [progress] 0: closed, 1: nothing of the content is left. */
internal fun Modifier.opensLikeALens(progress: () -> Float): Modifier = drawWithContent {
    val p = progress()
    when {
        p <= 0f -> drawContent()
        p >= 1f -> Unit
        else -> {
            val r = LensGeometry.radius(p, lens = size.minDimension * 0.12f, full = LensGeometry.fullRadius(center, size))
            clipPath(LensGeometry.opening(center, r, p), ClipOp.Difference) { this@drawWithContent.drawContent() }
        }
    }
}

/** What the launch screen of the system hands over to [LaunchOpening]. */
@Stable
internal class LaunchHandover {
    /** Middle of its icon in the window; null: the middle of the screen. */
    var iconCenter by mutableStateOf<Offset?>(null)
    var isDone by mutableStateOf(false)
}

/**
 * Takes over from the launch screen without a visible cut and goes through the lens of the icon into
 * the booth, as soon as there is something to see. Until then it covers the states a camera passes
 * while it starts; it never waits longer than [MAX_WAIT_MS].
 */
@Composable
internal fun LaunchOpening(handover: LaunchHandover, isReady: Boolean, onOpened: () -> Unit) {
    val ready by rememberUpdatedState(isReady)
    val opened by rememberUpdatedState(onOpened)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(MAX_WAIT_MS) { snapshotFlow { ready && handover.isDone }.first { it } }
        progress.animateTo(1f, tween(BoothMotion.GRAND_MS, easing = BoothMotion.Travel))
        opened()
    }
    val background = colorResource(R.color.brand_background)
    val gold = colorResource(R.color.brand_gold)
    val body = remember { PathParser().parsePathString(BODY).toPath() }
    Canvas(Modifier.fillMaxSize()) {
        val p = progress.value
        val icon = handover.iconCenter ?: center
        val unit = ICON_SIZE_DP.dp.toPx() / VIEWPORT
        val lensCenter = Offset(icon.x + (LENS_X - VIEWPORT / 2f) * unit, icon.y + (LENS_Y - VIEWPORT / 2f) * unit)
        val lens = LENS_RADIUS * unit
        val radius = LensGeometry.radius(p, lens, LensGeometry.fullRadius(lensCenter, size))
        val zoom = max(1f, radius / lens)
        clipPath(LensGeometry.opening(lensCenter, radius, p), ClipOp.Difference) {
            drawRect(background)
            withTransform({
                translate(lensCenter.x, lensCenter.y)
                scale(unit * zoom, unit * zoom, Offset.Zero)
                translate(-LENS_X, -LENS_Y)
            }) {
                drawPath(body, gold)
                drawCircle(background, 13f, Offset(LENS_X, LENS_Y))
                drawCircle(gold, LENS_RADIUS, Offset(LENS_X, LENS_Y))
                drawCircle(background, 2.5f, Offset(71f, 44f))
            }
        }
    }
}

// The icon as in drawable/ic_launcher_foreground.xml and ic_splash_animated.xml (LensOpeningTest compares them).
internal const val BODY = "M34,38 L42,38 L45,33 L63,33 L66,38 L74,38 C77.3,38 80,40.7 80,44 L80,68 C80,71.3 77.3,74 74,74 " +
    "L34,74 C30.7,74 28,71.3 28,68 L28,44 C28,40.7 30.7,38 34,38 Z"
private const val VIEWPORT = 108f
private const val LENS_X = 54f
private const val LENS_Y = 56f
private const val LENS_RADIUS = 7f

/** Every Android draws an icon without a background at this size; its view may be smaller, for the mask. */
private const val ICON_SIZE_DP = 288
internal const val MAX_WAIT_MS = 2_500L
