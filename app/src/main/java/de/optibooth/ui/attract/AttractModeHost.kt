package de.optibooth.ui.attract

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.powersave.PowerSaveState
import de.optibooth.ui.powersave.PowerSaverController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import java.io.File
import kotlin.random.Random

private const val TICK_MS = 500L
private const val SLIDE_MS = 6_000
private const val SLIDE_FADE_MS = 1_400
private const val AURORA_MS = 14_000
private const val RELOAD_EVERY_SLIDES = 5
private const val HIDE_AFTER_MS = 1_000L

/**
 * Attract mode: after [idleSec] without a touch the live view turns into a slideshow of recent
 * photos (or the live picture in the frame of the event) with "Tap for your photo". The big button starts a
 * session right away; a tap anywhere else just returns to the live view. Never shown while
 * [allowed] is false (dialogs, editors, a running session).
 *
 * [controller] is a plain idle timer ([PowerSaverController] reused): BLACKOUT = attract visible.
 */
@Composable
fun AttractModeHost(
    controller: PowerSaverController,
    enabled: Boolean,
    allowed: Boolean,
    idleSec: Int,
    showPhotos: Boolean,
    title: @Composable (fontSize: TextUnit) -> Unit,
    /** Without photos: the live picture of the event, without controls. Empty if the camera has none. */
    backdrop: @Composable () -> Unit,
    interactionSignals: Flow<Unit>,
    loadPhotos: suspend () -> List<File>,
    onStart: () -> Unit,
    /** Below the blackout: nothing moves, nothing is loaded, for hours. */
    isHidden: Boolean = false,
    content: @Composable () -> Unit
) {
    LaunchedEffect(enabled, idleSec) {
        controller.configure(enabled, idleSec.coerceAtLeast(1) * 1000L)
    }
    LaunchedEffect(allowed) {
        controller.setHold(!allowed)
    }
    LaunchedEffect(interactionSignals) {
        // While attracting, taps are the overlay's business (CTA vs. dismiss).
        interactionSignals.collect { if (!controller.isBlackout) controller.onInteraction() }
    }
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            controller.tick()
            delay(TICK_MS)
        }
    }
    val state by controller.state.collectAsStateWithLifecycle()
    val active = enabled && allowed && state == PowerSaveState.BLACKOUT

    Box(modifier = Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(visible = active, enter = fadeIn(BoothMotion.grand()), exit = fadeOut(BoothMotion.standard())) {
            AttractOverlay(
                showPhotos = showPhotos,
                isHidden = isHidden,
                title = title,
                backdrop = backdrop,
                loadPhotos = loadPhotos,
                onDismiss = { controller.wake() },
                onStart = {
                    controller.wake()
                    onStart()
                }
            )
        }
    }
}

@Composable
private fun AttractOverlay(
    showPhotos: Boolean,
    isHidden: Boolean,
    title: @Composable (fontSize: TextUnit) -> Unit,
    backdrop: @Composable () -> Unit,
    loadPhotos: suspend () -> List<File>,
    onDismiss: () -> Unit,
    onStart: () -> Unit
) {
    // Random order (shuffle bag): every recent photo once per round; fresh photos come next.
    val bag = remember { ShuffleBag<File>() }
    var hasPhotos by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<File?>(null) }
    var isResting by remember { mutableStateOf(false) }
    LaunchedEffect(isHidden) {
        if (isHidden) delay(HIDE_AFTER_MS) // the blackout fades in over the running slideshow
        isResting = isHidden
    }
    LaunchedEffect(showPhotos, isResting) {
        if (isResting) return@LaunchedEffect
        if (!showPhotos) {
            bag.update(emptyList())
            hasPhotos = false
            current = null
            return@LaunchedEffect
        }
        var slides = 0
        while (true) {
            if (slides % RELOAD_EVERY_SLIDES == 0) {
                bag.update(runCatching { loadPhotos() }.getOrDefault(emptyList()))
                hasPhotos = !bag.isEmpty
            }
            current = bag.next()
            delay(SLIDE_MS.toLong())
            slides++
        }
    }
    val dismissLabel = stringResource(R.string.cd_attract_dismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = dismissLabel,
                onClick = onDismiss
            )
    ) {
        if (isResting) return@Box
        val shown = current
        if (shown != null) {
            Crossfade(targetState = shown, animationSpec = tween(SLIDE_FADE_MS), label = "attractSlide") { file ->
                KenBurnsPhoto(file)
            }
        } else {
            AuroraBackdrop()
            backdrop()
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.55f),
                        0.3f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.78f)
                    )
                )
        )
        val isCompact = LocalConfiguration.current.screenWidthDp < 600
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                // On phones the title is as wide as the buttons of the live view behind it: it goes below them.
                .padding(top = if (isCompact) 84.dp else 40.dp, bottom = 40.dp, start = if (isCompact) 20.dp else 32.dp, end = if (isCompact) 20.dp else 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            title(if (isCompact) 40.sp else 60.sp)
            StartButton(isCompact, onStart)
        }
    }
}

@Composable
private fun KenBurnsPhoto(file: File) {
    val context = LocalContext.current
    val request = remember(file) {
        ImageRequest.Builder(context).data(file).size(1920).build()
    }
    val origin = remember(file) { TransformOrigin(Random.nextFloat() * 0.6f + 0.2f, Random.nextFloat() * 0.6f + 0.2f) }
    val zoom = rememberInfiniteTransition(label = "kenBurns").animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(SLIDE_MS + SLIDE_FADE_MS, easing = LinearEasing), RepeatMode.Reverse),
        label = "kenBurnsZoom"
    )
    Box(modifier = Modifier.fillMaxSize()) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(40.dp) else Modifier)
                .graphicsLayer { alpha = 0.55f; scaleX = 1.15f; scaleY = 1.15f }
        )
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 48.dp, end = 48.dp, top = 132.dp, bottom = 148.dp)
                .graphicsLayer {
                    transformOrigin = origin
                    scaleX = zoom.value
                    scaleY = zoom.value
                }
        )
    }
}

/** Slow drifting champagne glow when there are no photos (or showing them is off). */
@Composable
private fun AuroraBackdrop() {
    val t = rememberInfiniteTransition(label = "aurora")
    val shift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(AURORA_MS, easing = LinearEasing), RepeatMode.Reverse), label = "auroraShift")
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(AccentChampagne.copy(alpha = 0.22f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(400f + shift * 900f, 300f + shift * 300f),
                    radius = 1100f
                )
            )
    )
}

@Composable
private fun StartButton(isCompact: Boolean, onStart: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "attractCta").animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = BoothMotion.breath(),
        label = "attractCtaPulse"
    )
    val label = stringResource(R.string.attract_cta)
    Surface(
        shape = RoundedCornerShape(50),
        color = AccentChampagne,
        shadowElevation = 18.dp,
        modifier = Modifier
            .graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onStart)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = if (isCompact) 24.dp else 36.dp, vertical = if (isCompact) 18.dp else 22.dp)
        ) {
            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = Color.Black, modifier = Modifier.size(34.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Text(label, color = Color.Black, fontSize = if (isCompact) 20.sp else 26.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.width(14.dp))
            Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = Color.Black.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
        }
    }
}
