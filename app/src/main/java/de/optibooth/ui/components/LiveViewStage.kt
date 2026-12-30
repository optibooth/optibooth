package de.optibooth.ui.components

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import de.optibooth.settings.isComposite
import de.optibooth.settings.isSingleFrame

import androidx.compose.ui.res.stringResource
import de.optibooth.R
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import de.optibooth.render.ViewfinderCrop
import de.optibooth.ui.AccentChampagne
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.camera.CameraState
import de.optibooth.camera.FocusArea
import de.optibooth.render.CollageLayout
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AfBracket
import de.optibooth.ui.AfIndicatorState
import de.optibooth.ui.AfStatus
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.SurfaceDark
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

@Composable
fun LiveViewBackground(
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    isMirrored: Boolean,
    photoLook: PhotoLook = PhotoLook.NONE,
    /** Part of the stage the image fills (left, top, right, bottom in px), e.g. the opening of a frame; null: all of it. */
    area: FloatArray? = null
) {
    // The frame is read only inside the draw lambda: a new live-view frame invalidates drawing,
    // not composition (~25 fps of recomposition otherwise).
    val lvState = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val frameSize by remember {
        derivedStateOf { lvState.value?.let { IntSize(it.width, it.height) } }
    }
    val liveViewDescription = stringResource(R.string.cd_live_view)
    if (frameSize == null) return
    // The effect runs in the pixels of this layer, not of the camera image: its vignette would end up off-center.
    var layerSize by remember { mutableStateOf(IntSize.Zero) }
    val lookEffect = remember(photoLook, layerSize) {
        if (layerSize == IntSize.Zero) null else liveViewLookEffect(photoLook, layerSize.width.toFloat(), layerSize.height.toFloat())
    }
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { layerSize = it }
            .semantics { contentDescription = liveViewDescription }
            .graphicsLayer {
                scaleX = if (isMirrored) -1f else 1f
                renderEffect = lookEffect
            }
    ) {
        val bmp = lvState.value ?: return@Canvas
        if (bmp.isRecycled) return@Canvas
        // The layer is mirrored as a whole, the opening must not move with it.
        val (left, top, right, bottom) = when {
            area == null -> floatArrayOf(0f, 0f, size.width, size.height)
            isMirrored -> floatArrayOf(size.width - area[2], area[1], size.width - area[0], area[3])
            else -> area
        }
        val scale = maxOf((right - left) / bmp.width, (bottom - top) / bmp.height)
        val dstW = (bmp.width * scale).roundToInt()
        val dstH = (bmp.height * scale).roundToInt()
        clipRect(left, top, right, bottom) {
            drawImage(
                image = bmp.asImageBitmap(),
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bmp.width, bmp.height),
                dstOffset = IntOffset(((left + right - dstW) / 2f).roundToInt(), ((top + bottom - dstH) / 2f).roundToInt()),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.Low
            )
        }
    }
}

@Composable
fun BoxScope.LiveViewStage(
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    facesFlow: StateFlow<List<FocusArea>>,
    cameraState: CameraState,
    /** False: the camera has no viewfinder, a placeholder takes its place. */
    hasLiveView: Boolean,
    /** The countdown is drawn in the middle of the stage, where the placeholder sits. */
    countdownRunning: Boolean,
    isMirrored: Boolean,
    photoLook: PhotoLook = PhotoLook.NONE,
    /** Frame shown on the live image (null = none; already resolved via CollageTemplates.framesApply). */
    liveFrameId: String?,
    frameText: String,
    frameRevision: Int = 0,
    frames: LiveFrames,
    afStatus: AfStatus?,
    afIndicator: AfIndicatorState?,
    focusAreas: ImmutableList<FocusArea>,
    captureMode: CaptureMode = CaptureMode.SINGLE,
    collageShotIndex: Int = 0,
    /** Photos of the current template: `CaptureMode.photoCount`. */
    photoTotal: Int,
    /** Mosaic grid level (tile size → crop ratio of the current photo). */
    collageStyle: CollageStyle = CollageStyle.MAGAZINE,
    modeExpanded: Boolean,
    statusMenuExpanded: Boolean,
    fxExpanded: Boolean = false,
    /** The photo just taken is on screen: a tap next to it is meant for it, not for the focus. */
    reviewing: Boolean = false,
    onDismissPopups: () -> Unit,
    onLiveViewTap: (xNorm: Float, yNorm: Float) -> Unit
) {
    val density = LocalDensity.current
    var stageW by remember { mutableFloatStateOf(1f) }
    var stageH by remember { mutableFloatStateOf(1f) }
    val lvForAspect = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val liveAspect by remember {
        derivedStateOf { lvForAspect.value?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (3f / 2f) }
    }
    val shotIdx = (collageShotIndex - 1).coerceAtLeast(0)
    val slotAspect = remember(captureMode, shotIdx, collageStyle) { CollageLayout.slotAspectRatioForShot(captureMode, shotIdx, collageStyle) }
    // A frame with a format of its own: the whole picture is on the stage, the camera image in its opening.
    val plan = rememberFramePlan(frames, liveFrameId, slotAspect ?: liveAspect, frameRevision)
    val picture = remember(stageW, stageH, liveAspect, liveFrameId, captureMode, plan) {
        when {
            plan != null -> ViewfinderCrop.fitRect(stageW, stageH, plan.aspect)
            // A single photo with a frame is letterboxed so the whole frame (= the whole result) is visible.
            liveFrameId != null && captureMode.isSingleFrame -> ViewfinderCrop.fitRect(stageW, stageH, liveAspect)
            else -> null
        }
    }
    /** What is seen of the camera image, if not all that fits on the stage. */
    val opening = remember(picture, plan) { picture?.let { plan?.photoRect(it[0], it[1], it[2], it[3]) ?: it } }
    val displayRect = remember(stageW, stageH, liveAspect, opening) {
        opening?.let { ViewfinderCrop.coverRect(it, liveAspect) } ?: ViewfinderCrop.imageRect(stageW, stageH, liveAspect)
    }
    val latestDisplayRect by rememberUpdatedState(displayRect)
    val latestSeen by rememberUpdatedState(opening ?: displayRect)
    val latestReviewing by rememberUpdatedState(reviewing)
    val insets = WindowInsets.safeDrawing
    val layoutDirection = LocalLayoutDirection.current

    if (hasLiveView) {
        LiveViewBackground(
            liveViewBitmapFlow = liveViewBitmapFlow,
            isMirrored = isMirrored,
            photoLook = photoLook,
            area = opening
        )
    } else {
        NoLiveViewPlaceholder(contentVisible = !countdownRunning)
    }

    if (cameraState is CameraState.Ready) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { sz ->
                    stageW = sz.width.toFloat().coerceAtLeast(1f)
                    stageH = sz.height.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(modeExpanded, statusMenuExpanded, fxExpanded, hasLiveView) {
                    detectTapGestures { offset ->
                        if (statusMenuExpanded || modeExpanded || fxExpanded) {
                            onDismissPopups()
                        } else if (hasLiveView && !latestReviewing) {
                            val (left, top) = insets.getLeft(this, layoutDirection).toDp().value to insets.getTop(this).toDp().value
                            val width = size.width.toDp().value - left - insets.getRight(this, layoutDirection).toDp().value
                            val height = size.height.toDp().value - top - insets.getBottom(this).toDp().value
                            val free = FocusTapArea.contains(offset.x.toDp().value - left, offset.y.toDp().value - top, width, height)
                            val r = latestDisplayRect
                            val seen = latestSeen
                            val onPicture = offset.x in seen[0]..seen[2] && offset.y in seen[1]..seen[3]
                            if (free && onPicture) {
                                val (xn, yn) = ViewfinderCrop.stageToImage(offset.x, offset.y, r)
                                onLiveViewTap(xn, yn)
                            }
                        }
                    }
                }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .align(Alignment.TopCenter)
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)
                )
            )
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .align(Alignment.BottomCenter)
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))
                )
            )
    )

    // Crop guide and frame are drawn onto the live image; the focus brackets below as well.
    // Also while it exposes: the frame must not vanish in the moment of the photo.
    if ((cameraState is CameraState.Ready || cameraState is CameraState.Capturing) && hasLiveView) {
        val lvState = liveViewBitmapFlow.collectAsStateWithLifecycle()
        val imageAspect by remember {
            derivedStateOf { lvState.value?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (3f / 2f) }
        }
        val keep = remember(stageW, stageH, imageAspect, slotAspect, plan) {
            slotAspect?.takeIf { plan == null }?.let { ViewfinderCrop.keepRect(stageW, stageH, imageAspect, it) }
        }
        if (keep != null && slotAspect != null) {
            CropGuide(
                keep = keep,
                label = stringResource(
                    R.string.capture_crop_guide_label,
                    ViewfinderCrop.ratioLabel(slotAspect),
                    shotIdx + 1,
                    photoTotal
                )
            )
        }
        // Frame: composed by the same FrameLayout as the result, for exactly the photo area that is
        // captured (single: whole camera image; collage: the slot crop) → viewfinder == result.
        val frameRect = remember(stageW, stageH, imageAspect, slotAspect, captureMode, liveFrameId, displayRect, picture) {
            when {
                liveFrameId == null -> null
                picture != null -> picture
                captureMode.isSingleFrame || slotAspect == null -> displayRect
                else -> ViewfinderCrop.slotRect(stageW, stageH, imageAspect, slotAspect)
            }
        }
        var frameBitmap by remember { mutableStateOf<Bitmap?>(null) }
        val frameW = frameRect?.let { (it[2] - it[0]) } ?: 0f
        val frameH = frameRect?.let { (it[3] - it[1]) } ?: 0f
        // render at ≤ 1600 px long side with the exact aspect of the target rect
        val renderScale = if (frameW > 0f && frameH > 0f) minOf(1f, 1600f / maxOf(frameW, frameH)) else 0f
        val renderW = (frameW * renderScale).roundToInt()
        val renderH = (frameH * renderScale).roundToInt()
        LaunchedEffect(liveFrameId, frameText, frameRevision, renderW, renderH) {
            frameBitmap = if (liveFrameId != null && renderW > 8 && renderH > 8) frames.overlay(liveFrameId, renderW, renderH) else null
        }
        Crossfade(
            targetState = frameBitmap.takeIf { liveFrameId != null && frameRect != null },
            animationSpec = BoothMotion.standard(),
            label = "liveOverlayCrossfade"
        ) { overlay ->
            val rect = frameRect
            if (overlay != null && rect != null) {
                val overlayImg = remember(overlay) { overlay.asImageBitmap() }
                with(density) {
                    Image(
                        bitmap = overlayImg,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds, // bitmap already has the rect's aspect
                        modifier = Modifier
                            .offset { IntOffset(rect[0].roundToInt(), rect[1].roundToInt()) }
                            .size((rect[2] - rect[0]).toDp(), (rect[3] - rect[1]).toDp())
                    )
                }
            }
        }
    }

    // Marks on the face the camera follows and where it focuses, if it tells; else the bracket in the middle.
    val faces = facesFlow.collectAsStateWithLifecycle()
    val seesFaces by remember(faces) { derivedStateOf { faces.value.isNotEmpty() } }
    val marksFocus = hasLiveView && (seesFaces || captureMode.isComposite && focusMarksVisible(afStatus, focusAreas))
    val focusMarks = rememberFocusMarks(afStatus.takeIf { marksFocus }, focusAreas, facesFlow)
    if (hasLiveView) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val seen = opening ?: floatArrayOf(0f, 0f, size.width, size.height)
            clipRect(seen[0], seen[1], seen[2], seen[3]) {
                focusMarks.drawFocus(this, displayRect, isMirrored)
                focusMarks.drawFaces(this, displayRect, isMirrored)
            }
        }
    }

    AnimatedVisibility(
        visible = hasLiveView && afStatus != null && afIndicator == null && !marksFocus,
        enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 1.18f, animationSpec = BoothMotion.standard()),
        exit = fadeOut(BoothMotion.standard()),
        modifier = Modifier.align(Alignment.Center)
    ) {
        AfBracket(status = afStatus ?: AfStatus.IDLE)
    }
    AnimatedVisibility(
        visible = hasLiveView && afIndicator != null && cameraState is CameraState.Ready,
        enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 1.25f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
        exit = fadeOut(BoothMotion.quick())
    ) {
        afIndicator?.let { tap ->
            val boxPx = with(density) { 116.dp.toPx() }
            val dispXNorm = if (isMirrored) 1f - tap.xNorm else tap.xNorm
            val (sx, sy) = ViewfinderCrop.imageToStage(dispXNorm, tap.yNorm, displayRect)
            val pxX = (sx - boxPx / 2f).roundToInt()
            val pxY = (sy - boxPx / 2f).roundToInt()
            Box(
                modifier = Modifier.offset {
                    IntOffset(pxX, pxY)
                }
            ) {
                AfBracket(status = tap.status)
            }
        }
    }
}

/** Stands in for the live image of a camera without a viewfinder stream. */
@Composable
private fun NoLiveViewPlaceholder(contentVisible: Boolean) {
    Box(
        modifier = Modifier.fillMaxSize().background(SurfaceDark),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(visible = contentVisible, enter = fadeIn(BoothMotion.standard()), exit = fadeOut(BoothMotion.quick())) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    tint = AccentChampagne.copy(alpha = 0.8f),
                    modifier = Modifier.size(72.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.capture_look_at_camera),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Dims everything outside [keep] (stage px) — the area the collage slot will crop away — and
 * outlines the kept area with corner brackets plus a ratio label.
 */
@Composable
private fun CropGuide(keep: FloatArray, label: String) {
    val density = LocalDensity.current
    val accent = AccentChampagne
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = label }
    ) {
        val l = keep[0]
        val t = keep[1]
        val r = keep[2]
        val b = keep[3]
        val scrim = Color.Black.copy(alpha = 0.58f)
        drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, t))
        drawRect(scrim, topLeft = Offset(0f, b), size = Size(size.width, size.height - b))
        drawRect(scrim, topLeft = Offset(0f, t), size = Size(l, b - t))
        drawRect(scrim, topLeft = Offset(r, t), size = Size(size.width - r, b - t))
        val stroke = with(density) { 1.5.dp.toPx() }
        drawRect(Color.White.copy(alpha = 0.7f), topLeft = Offset(l, t), size = Size(r - l, b - t), style = Stroke(stroke))
        val arm = with(density) { 26.dp.toPx() }
        val thick = with(density) { 4.dp.toPx() }
        for ((cx, cy, dx, dy) in listOf(
            floatArrayOf(l, t, 1f, 1f), floatArrayOf(r, t, -1f, 1f), floatArrayOf(l, b, 1f, -1f), floatArrayOf(r, b, -1f, -1f)
        ).map { listOf(it[0], it[1], it[2], it[3]) }) {
            drawLine(accent, Offset(cx, cy), Offset(cx + dx * arm, cy), thick, cap = StrokeCap.Round)
            drawLine(accent, Offset(cx, cy), Offset(cx, cy + dy * arm), thick, cap = StrokeCap.Round)
        }
    }
    // label centered on the kept area, below the top status bar
    with(density) {
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .offset { IntOffset(keep[0].roundToInt(), keep[1].roundToInt()) }
                .size((keep[2] - keep[0]).toDp(), (keep[3] - keep[1]).toDp())
                .padding(top = 84.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Icon(Icons.Rounded.Crop, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** GPU grading of the live view on API 33+; null below or for [PhotoLook.NONE]. */
internal fun liveViewLookEffect(look: PhotoLook, widthPx: Float, heightPx: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return GpuEffectsRenderer.createLiveViewEffect(look, widthPx, heightPx)?.asComposeRenderEffect()
}
