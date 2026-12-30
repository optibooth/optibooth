package de.optibooth.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * How the booth moves: every screen takes its durations from here, so that they feel like one app.
 * `MotionTokensTest` keeps bare numbers out of the other files.
 */
internal object BoothMotion {
    /** Something small answers a tap or goes away. */
    const val QUICK_MS = 160

    /** Panels and pages come in. */
    const val STANDARD_MS = 240

    /** The picture itself changes: a frame, a photo, a whole screen. */
    const val SCENE_MS = 480

    /** The lens opens, the slideshow comes. */
    const val GRAND_MS = 900

    /** The flash comes at once and goes slowly. */
    const val FLASH_MS = 60

    /** Bars that count seconds: a little shorter than one, so that they rest before the next. */
    const val SECOND_BAR_MS = 900

    /** One breath of whatever pulses while it waits. */
    const val BREATH_MS = 1_400

    /** Quick start, long soft landing: camera moves and photos in flight. */
    val Travel = CubicBezierEasing(0.62f, 0f, 0.18f, 1f)

    /** Comes in fast and settles. */
    val Arrive = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    fun <T> quick(): FiniteAnimationSpec<T> = tween(QUICK_MS)
    fun <T> standard(): FiniteAnimationSpec<T> = tween(STANDARD_MS)
    fun <T> scene(): FiniteAnimationSpec<T> = tween(SCENE_MS, easing = Arrive)
    fun <T> grand(): FiniteAnimationSpec<T> = tween(GRAND_MS, easing = Travel)

    /** Paper that drops onto a table: overshoots once. */
    fun <T> drop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.62f, stiffness = 260f)

    /** Follows the finger or a change of size without overshooting. */
    fun <T> follow(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    fun breath(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(tween(BREATH_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse)
}
