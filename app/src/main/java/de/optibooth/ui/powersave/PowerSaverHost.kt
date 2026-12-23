package de.optibooth.ui.powersave

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.R
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

private const val FADE_IN_MS = 900
private const val FADE_OUT_MS = 320
private const val HINT_REVEAL_DELAY_MS = 1200L
private const val HINT_FADE_IN_MS = 1400
private const val HINT_FADE_OUT_MS = 220
private const val BREATH_CYCLE_MS = 3200
private const val DRIFT_CYCLE_MS = 48_000
private const val DRIFT_RADIUS_DP = 10f
private const val TICK_INTERVAL_MS = 500L

private const val HINT_ICON_MAX_ALPHA = 0.62f
private const val HINT_TEXT_MAX_ALPHA = 0.48f
private const val HINT_BREATH_LOW = 0.65f

@Composable
fun PowerSaverHost(
    controller: PowerSaverController,
    enabled: Boolean,
    idleSec: Int,
    keepAwake: Boolean,
    minBrightness: Float,
    dimBrightnessEnabled: Boolean,
    interactionSignals: Flow<Unit>,
    setWindowBrightness: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    LaunchedEffect(enabled, idleSec) {
        controller.configure(enabled, idleSec.coerceAtLeast(1) * 1000L)
    }

    LaunchedEffect(keepAwake) {
        controller.setHold(keepAwake)
    }

    LaunchedEffect(interactionSignals) {
        interactionSignals.collect { controller.onInteraction() }
    }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            controller.tick()
            delay(TICK_INTERVAL_MS)
        }
    }

    val state by controller.state.collectAsStateWithLifecycle()
    val isBlackout = state == PowerSaveState.BLACKOUT

    val overlayAlpha by animateFloatAsState(
        targetValue = if (isBlackout) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isBlackout) FADE_IN_MS else FADE_OUT_MS,
            easing = FastOutSlowInEasing
        ),
        label = "powerSaveAlpha"
    )

    val safeMinBrightness = minBrightness.coerceIn(0f, 1f)
    val brightnessTarget by animateFloatAsState(
        targetValue = if (isBlackout && dimBrightnessEnabled) safeMinBrightness else -1f,
        animationSpec = tween(
            durationMillis = if (isBlackout) FADE_IN_MS else FADE_OUT_MS,
            easing = FastOutSlowInEasing
        ),
        label = "powerSaveBrightness"
    )

    LaunchedEffect(brightnessTarget, enabled) {
        if (!enabled) {
            setWindowBrightness(-1f)
        } else {
            setWindowBrightness(brightnessTarget)
        }
    }

    val blackoutDescription = stringResource(R.string.cd_powersave_blackout)
    var showHint by remember { mutableStateOf(false) }
    LaunchedEffect(isBlackout) {
        if (isBlackout) {
            delay(HINT_REVEAL_DELAY_MS)
            showHint = true
        } else {
            showHint = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        content()
        if (overlayAlpha > 0f || isBlackout) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(overlayAlpha)
                    .background(Color.Black)
                    .then(
                        if (isBlackout) {
                            Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    controller.onInteraction()
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .semantics {
                        if (isBlackout) {
                            contentDescription = blackoutDescription
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                WakeHint(visible = showHint && isBlackout)
            }
        }
    }
}

@Composable
private fun WakeHint(visible: Boolean) {
    val hintAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (visible) HINT_FADE_IN_MS else HINT_FADE_OUT_MS,
            easing = FastOutSlowInEasing
        ),
        label = "wakeHintAlpha"
    )
    if (hintAlpha <= 0f) return

    val transition = rememberInfiniteTransition(label = "wakeHintTransition")

    val breath = transition.animateFloat(
        initialValue = HINT_BREATH_LOW,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(BREATH_CYCLE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wakeHintBreath"
    )

    val driftAngle = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(DRIFT_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wakeHintDrift"
    )
    val pxPerDp = LocalDensity.current.density

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .graphicsLayer {
                val angle = driftAngle.value
                translationX = cos(angle) * DRIFT_RADIUS_DP * pxPerDp
                translationY = sin(angle * 0.5f) * DRIFT_RADIUS_DP * pxPerDp
                // Breathing as layer alpha: the hint never recomposes while animating.
                alpha = hintAlpha * breath.value
            }
    ) {
        Icon(
            imageVector = Icons.Rounded.TouchApp,
            contentDescription = null,
            tint = Color.White.copy(alpha = HINT_ICON_MAX_ALPHA),
            modifier = Modifier.size(44.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.powersave_tap_to_wake),
            color = Color.White.copy(alpha = HINT_TEXT_MAX_ALPHA),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.4.sp
        )
    }
}
