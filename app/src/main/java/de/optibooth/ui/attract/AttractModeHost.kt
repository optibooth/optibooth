package de.optibooth.ui.attract

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.R
import de.optibooth.render.CollageSpot
import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.launch.LensGeometry
import de.optibooth.ui.powersave.PowerSaveState
import de.optibooth.ui.powersave.PowerSaverController
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource
import java.io.File

private const val TICK_MS = 500L
private const val HIDE_AFTER_MS = 1_000L

/** A camera that was at rest needs a moment for its first picture; after this the mirror is left out. */
private const val WAKE_CAMERA_MS = 8_000L

/** What the idle booth shows, from the settings. */
internal data class AttractShow(
    val scenes: Set<AttractScene>,
    val mood: AttractMood,
    val showPhotos: Boolean,
    /** For the mirror: look and frames of the event. */
    val look: PhotoLook,
    val frames: ImmutableList<String>,
    val hasLiveView: Boolean
)

/** Where its pictures come from. */
internal class AttractSources(
    val photos: suspend () -> List<File>,
    /** Where the photos are in a collage; empty for others. */
    val spotsOf: suspend (File) -> List<CollageSpot>,
    /** Prints of the templates, as long as there are few photos. */
    val samples: suspend () -> List<Bitmap>,
    val liveView: StateFlow<Bitmap?>
)

/**
 * Attract mode: after [idleSec] without a touch the live view turns into a [show] with "Tap for your
 * photo". The shutter starts a session right away and opens like a lens onto the countdown; a tap
 * anywhere else just returns to the live view. Never shown while [allowed] is false (dialogs,
 * editors, a running session).
 *
 * [controller] is a plain idle timer ([PowerSaverController] reused): BLACKOUT = attract visible.
 */
@Composable
internal fun AttractModeHost(
    controller: PowerSaverController,
    enabled: Boolean,
    allowed: Boolean,
    idleSec: Int,
    show: AttractShow,
    sources: AttractSources,
    title: @Composable (fontSize: TextUnit) -> Unit,
    /** The live picture in a look and a frame, without controls; the frame keeps the padding free. */
    mirror: @Composable (MirrorStyle, PaddingValues) -> Unit,
    interactionSignals: Flow<Unit>,
    /** The camera may rest while its picture is not part of the show. */
    onLiveViewNeeded: (Boolean) -> Unit,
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

    var isPresent by remember { mutableStateOf(false) }
    var startsPhoto by remember { mutableStateOf(false) }
    val alpha = remember { Animatable(0f) }
    val lens = remember { Animatable(0f) }
    var lensCenter by remember { mutableStateOf(Offset.Zero) }
    var lensRadius by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(active) {
        if (active) {
            startsPhoto = false
            lens.snapTo(0f)
            isPresent = true
            alpha.animateTo(1f, BoothMotion.grand())
        } else if (isPresent) {
            if (startsPhoto) lens.animateTo(1f, tween(BoothMotion.GRAND_MS, easing = BoothMotion.Travel))
            else alpha.animateTo(0f, BoothMotion.standard())
            isPresent = false
            alpha.snapTo(0f)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Covered completely: the booth below, with its live view, need not be drawn.
        Box(Modifier.fillMaxSize().drawWithContent { if (!isPresent || alpha.value < 1f || lens.value > 0f) drawContent() }) { content() }
        if (isPresent) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = alpha.value }
                    .drawWithContent {
                        val p = lens.value
                        if (p <= 0f) drawContent()
                        else {
                            val r = LensGeometry.radius(p, lensRadius, LensGeometry.fullRadius(lensCenter, size))
                            clipPath(LensGeometry.opening(lensCenter, r, p), ClipOp.Difference) { this@drawWithContent.drawContent() }
                        }
                    }
            ) {
                AttractOverlay(
                    isActive = active,
                    isHidden = isHidden,
                    show = show,
                    sources = sources,
                    title = title,
                    mirror = mirror,
                    onLiveViewNeeded = onLiveViewNeeded,
                    onLens = { center, radius -> lensCenter = center; lensRadius = radius },
                    onDismiss = { controller.wake() },
                    onStart = {
                        startsPhoto = true
                        controller.wake()
                        onStart()
                    }
                )
            }
        }
    }
}

@Composable
private fun AttractOverlay(
    isActive: Boolean,
    isHidden: Boolean,
    show: AttractShow,
    sources: AttractSources,
    title: @Composable (fontSize: TextUnit) -> Unit,
    mirror: @Composable (MirrorStyle, PaddingValues) -> Unit,
    onLiveViewNeeded: (Boolean) -> Unit,
    onLens: (Offset, Float) -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit
) {
    var isResting by remember { mutableStateOf(false) }
    LaunchedEffect(isHidden) {
        if (isHidden) delay(HIDE_AFTER_MS) // the blackout fades in over the running show
        isResting = isHidden
    }
    val dismissLabel = stringResource(R.string.cd_attract_dismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .then(
                // The second tap of a double tap must not hit a button that is still covered (cancel countdown).
                if (!isActive) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
                else Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = dismissLabel,
                    onClick = onDismiss
                )
            )
    ) {
        if (!isResting) Show(isActive, show, sources, title, mirror, onLiveViewNeeded, onLens, onStart)
    }
}

@Composable
private fun Show(
    isActive: Boolean,
    show: AttractShow,
    sources: AttractSources,
    title: @Composable (fontSize: TextUnit) -> Unit,
    mirror: @Composable (MirrorStyle, PaddingValues) -> Unit,
    onLiveViewNeeded: (Boolean) -> Unit,
    onLens: (Offset, Float) -> Unit,
    onStart: () -> Unit
) {
    val clock = rememberSceneClock()
    val prints = rememberAttractPrints(isActive, show.showPhotos, sources.photos, sources.spotsOf, sources.samples)
    var colors by remember { mutableStateOf(PhotoColors.DEFAULT) }
    var mirrorStyle by remember { mutableIntStateOf(0) }
    val styles = remember(show.look, show.frames) { MirrorStyles(show.look, show.frames, canLook = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) }
    val scenes = prints.hasGuestPhotos?.let { AttractPlan.scenes(show.scenes, it, show.hasLiveView) }
    val wallTurn = remember { WallTurn() }
    val wallPhotos = remember { ShuffleBag<AttractPrint>() }
    var isCloseUp by remember { mutableStateOf(false) }
    val scene = rememberTurn(scenes, show.mood, isActive, wallTurn, sources.liveView, onLiveViewNeeded)

    AttractBackdrop(colors, show.mood, clock)
    val isCompact = LocalConfiguration.current.screenWidthDp < 600
    // A phone on its side: the button goes next to the picture.
    val isLow = LocalConfiguration.current.screenHeightDp < 480
    val hasTitle = when (scene) {
        // The frame shows the title itself.
        AttractScene.MIRROR -> styles[mirrorStyle].frameId == null
        // It would lie on the faces.
        AttractScene.FLOATING_PRINTS -> !isCloseUp
        else -> true
    }
    val shade by animateFloatAsState(if (hasTitle) 0.62f else 0f, BoothMotion.scene(), label = "attractShade")
    val clear = when {
        isLow -> PaddingValues(start = 24.dp, end = 248.dp, top = 16.dp, bottom = 16.dp)
        isCompact -> PaddingValues(start = 12.dp, end = 12.dp, top = 84.dp, bottom = 200.dp)
        else -> PaddingValues(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 228.dp)
    }
    Crossfade(targetState = scene, animationSpec = tween(BoothMotion.GRAND_MS), label = "attractScene") { now ->
        when (now) {
            null -> Unit
            AttractScene.FLOATING_PRINTS -> PhotoWallScene(prints, show.mood, clock, wallPhotos, wallTurn) { print ->
                isCloseUp = print != null
                print?.let { colors = it.colors }
            }
            AttractScene.PRINT_RAIN -> PrintRainScene(prints, show.mood) { colors = it }
            AttractScene.MIRROR -> MirrorScene(mirrorStyle, styles, show.mood, onStyle = { mirrorStyle = it }) { mirror(it, clear) }
        }
    }
    if (show.mood == AttractMood.PARTY) Confetti(colors, clock)
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = shade),
                0.28f to Color.Transparent,
                0.62f to Color.Transparent,
                1f to Color.Black.copy(alpha = if (isLow) 0.35f else 0.72f)
            )
        )
    )
    val side = if (isCompact) 20.dp else 32.dp
    Box(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            // On phones the title is as wide as the buttons of the live view behind it: it goes below them.
            .padding(top = if (isLow) 16.dp else if (isCompact) 84.dp else 40.dp, bottom = if (isLow) 16.dp else 40.dp, start = side, end = side)
    ) {
        Crossfade(targetState = hasTitle, animationSpec = tween(BoothMotion.SCENE_MS), label = "attractTitle", modifier = Modifier.align(Alignment.TopCenter)) { visible ->
            if (visible) WrittenTitle { title(if (isCompact || isLow) 44.sp else 76.sp) }
        }
        Box(Modifier.align(if (isLow) Alignment.CenterEnd else Alignment.BottomCenter)) {
            StartRing(isCompact || isLow, colors, clock, isActive, onLens, onStart)
        }
    }
}

/**
 * The scene whose turn it is; null until it is known what there is to show. The camera is woken
 * before the mirror: the scene before stays until there is a new picture, never an old one.
 */
@Composable
private fun rememberTurn(
    scenes: List<AttractScene>?,
    mood: AttractMood,
    isActive: Boolean,
    wallTurn: WallTurn,
    liveView: StateFlow<Bitmap?>,
    onLiveViewNeeded: (Boolean) -> Unit
): AttractScene? {
    var current by remember { mutableStateOf<AttractScene?>(null) }
    val need by rememberUpdatedState(onLiveViewNeeded)
    DisposableEffect(Unit) { onDispose { need(true) } }
    LaunchedEffect(scenes, mood, isActive) {
        if (scenes == null || !isActive) return@LaunchedEffect
        var turn = scenes.indexOf(current).coerceAtLeast(0)
        while (true) {
            val next = scenes[turn++ % scenes.size]
            if (next == AttractScene.MIRROR) {
                need(true)
                val hasPicture = withTimeoutOrNull(WAKE_CAMERA_MS) { liveView.drop(1).first { it != null } } != null
                if (!hasPicture && scenes.size > 1) continue
            }
            // Only now: a wall that fades out must not set out to a photo any more.
            if (next == AttractScene.FLOATING_PRINTS) wallTurn.isLeaving = false
            val groups = wallTurn.groupsShown + AttractPlan.WALL_GROUPS
            current = next
            if (next != AttractScene.MIRROR) {
                delay(BoothMotion.GRAND_MS.toLong())
                need(false)
            }
            if (scenes.size == 1) awaitCancellation()
            val holdMs = AttractPlan.holdMs(next, mood)
            val start = TimeSource.Monotonic.markNow()
            val before = wallTurn.groupsShown
            if (next == AttractScene.FLOATING_PRINTS) {
                // Never in the middle of a close-up; the limit is for a wall that has nothing to show.
                withTimeoutOrNull(holdMs + WallPace.of(mood).longestGroupMs) {
                    // Collages take longer: then one group is enough.
                    snapshotFlow { wallTurn.groupsShown }.first { it >= groups || (it > before && start.elapsedNow().inWholeMilliseconds >= holdMs) }
                }
                wallTurn.isLeaving = true
            } else delay(holdMs)
        }
    }
    return current
}
