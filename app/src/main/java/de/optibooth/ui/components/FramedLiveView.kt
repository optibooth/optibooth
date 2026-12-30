package de.optibooth.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import de.optibooth.render.SamplePhotos
import de.optibooth.ui.LocalDispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.render.CollageTemplates
import de.optibooth.render.ViewfinderCrop
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameStore
import de.optibooth.render.frame.randomPool
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * The live image as a picture of the event: with its look and its frame, without any controls. Without
 * a frame it fills the stage; with one it moves into the area that [clear] leaves free, so that the
 * whole frame can be seen.
 */
@Composable
internal fun FramedLiveView(
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    isMirrored: Boolean,
    photoLook: PhotoLook,
    frameId: String?,
    frameText: String,
    frameRevision: Int,
    frames: LiveFrames,
    modifier: Modifier = Modifier,
    clear: PaddingValues = PaddingValues(),
    /** No live image to expect: a sample photo takes its place. */
    standIn: Boolean = false
) {
    val live = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val liveAspect by remember(standIn) {
        derivedStateOf { live.value?.takeUnless { standIn }?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } }
    }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val stageW = constraints.maxWidth.toFloat()
        val stageH = constraints.maxHeight.toFloat()
        if (stageW < 1f || stageH < 1f) return@BoxWithConstraints
        val photoAspect = liveAspect ?: if (stageH > stageW) 3f / 4f else 3f / 2f
        val plan = rememberFramePlan(frames, frameId, photoAspect, frameRevision)
        val aspect = plan?.aspect ?: photoAspect
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val target = remember(stageW, stageH, aspect, frameId != null, clear, density, direction) {
            if (frameId == null) {
                // A panel on one side: the middle of the picture moves to the middle of what stays free.
                val covered = with(density) { (clear.calculateEndPadding(direction) - clear.calculateStartPadding(direction)).toPx() }.coerceAtLeast(0f)
                ViewfinderCrop.imageRect(stageW + covered, stageH, aspect).toRect().translate(-covered, 0f)
            } else {
                with(density) {
                    val left = clear.calculateStartPadding(direction).toPx()
                    val top = clear.calculateTopPadding().toPx()
                    val freeW = (stageW - left - clear.calculateEndPadding(direction).toPx()).coerceAtLeast(stageW * 0.2f)
                    val freeH = (stageH - top - clear.calculateBottomPadding().toPx()).coerceAtLeast(stageH * 0.2f)
                    ViewfinderCrop.fitRect(freeW, freeH, aspect).toRect().translate(left, top)
                }
            }
        }
        val shown by animateRectAsState(target, BoothMotion.scene(), label = "framedLiveView")

        // Rendered like the photo, at most 1600 px on the long side.
        var overlay by remember { mutableStateOf<Bitmap?>(null) }
        var textSeen by remember { mutableStateOf(frameText) }
        val scale = minOf(1f, 1600f / maxOf(target.width, target.height))
        val renderW = (target.width * scale).roundToInt()
        val renderH = (target.height * scale).roundToInt()
        LaunchedEffect(frameId, frameText, frameRevision, renderW, renderH) {
            if (textSeen != frameText) delay(TYPING_MS)
            textSeen = frameText
            overlay = if (frameId != null) frames.overlay(frameId, renderW, renderH) else null
        }

        Box(
            Modifier
                .layout { measurable, constraints ->
                    // Laid out at its final size, moved by the layer: neither look nor frame is made anew on the way.
                    val placeable = measurable.measure(Constraints.fixed(target.width.roundToInt().coerceAtLeast(1), target.height.roundToInt().coerceAtLeast(1)))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeWithLayer(0, 0) {
                            clip = true // looks that glow reach beyond the picture
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = shown.left
                            translationY = shown.top
                            scaleX = shown.width / target.width
                            scaleY = shown.height / target.height
                        }
                    }
                }
        ) {
            if (standIn) StandInPicture() else LiveViewBackground(liveViewBitmapFlow, isMirrored, photoLook, plan?.photoRect(0f, 0f, target.width, target.height))
            Crossfade(overlay, animationSpec = BoothMotion.standard(), label = "framedOverlay") { bmp ->
                if (bmp != null) {
                    Image(remember(bmp) { bmp.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Two guests, small: what the tiles of the frame choice lie on. */
@Composable
internal fun rememberSamplePhoto(): ImageBitmap? {
    val assets = LocalContext.current.assets
    val dispatchers = LocalDispatchers.current
    return produceState<ImageBitmap?>(null) {
        value = withContext(dispatchers.io) { SamplePhotos { assets }.photo(0, SAMPLE_TILE_PX, SAMPLE_TILE_PX * 2 / 3).asImageBitmap() }
    }.value
}

/** Two guests: for a camera without a live image, or none at all. */
@Composable
private fun StandInPicture() {
    val assets = LocalContext.current.assets
    val dispatchers = LocalDispatchers.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF9E9180))) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val picture by produceState<ImageBitmap?>(null, w, h) {
            val scale = minOf(1f, STAND_IN_PX / maxOf(w, h).toFloat())
            value = withContext(dispatchers.io) { SamplePhotos { assets }.photo(0, (w * scale).toInt(), (h * scale).toInt()).asImageBitmap() }
        }
        picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()) }
    }
}

/**
 * The frame to show for these settings. "Random" and mixes have none of their own: their frames take
 * turns, so that the operator sees what the guests will get.
 */
@Composable
internal fun rememberFrameOnShow(settings: OptiboothSettings, available: List<FrameOption>): String? {
    val frames = remember(settings.selectedFrameId, settings.collageFramePool, settings.captureMode, settings.framesOnCollages, available) {
        framesOnShow(settings, available)
    }
    var turn by remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(frames) {
        while (frames.size > 1) {
            delay(FRAME_TURN_MS)
            turn++
        }
    }
    return frames.getOrNull(turn % frames.size.coerceAtLeast(1))
}

internal fun framesOnShow(settings: OptiboothSettings, available: List<FrameOption>): List<String> {
    if (!CollageTemplates.framesApply(settings.captureMode, settings.framesOnCollages)) return emptyList()
    return when (val id = settings.selectedFrameId) {
        "none" -> emptyList()
        FrameStore.RANDOM_FRAME_ID -> available.randomPool(settings.collageFramePool, settings.occasion).map { it.id }
        else -> available.filter { it.isFrame && it.id == id }.map { it.id }
    }
}

private fun FloatArray.toRect() = Rect(this[0], this[1], this[2], this[3])

private const val STAND_IN_PX = 1400
private const val SAMPLE_TILE_PX = 360
private const val FRAME_TURN_MS = 2_600L
private const val TYPING_MS = 300L
