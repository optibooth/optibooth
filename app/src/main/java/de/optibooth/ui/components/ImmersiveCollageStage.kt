package de.optibooth.ui.components

import androidx.compose.animation.core.snap
import androidx.compose.material.icons.rounded.ZoomIn
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.R
import de.optibooth.camera.FocusArea
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.render.OverlayRenderer
import de.optibooth.render.PhotoShape
import de.optibooth.render.area
import de.optibooth.render.mainSlot
import de.optibooth.render.ViewfinderCrop
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AfStatus
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.CameraPose
import de.optibooth.ui.ImmersiveCamera
import de.optibooth.ui.ImmersiveCaptureState
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.SurfaceDark
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.roundToInt

private const val INTRO_MS = 900
private const val REVEAL_MS = 950
private const val BASE_FADE_MS = 340
private const val RESULT_FADE_MS = 520

/**
 * Immersive collage capture: the template fills the screen, the live view sits in the slot of the
 * current shot (under the template's frames and decoration, so viewfinder == print), empty slots
 * show a dimmed live view with their number. Shutter → the still snaps into its slot → the view
 * travels to the next slot; after the last shot it pulls back to the whole collage, which then
 * becomes the review ([CollageReviewOverlay]).
 */
@Composable
fun ImmersiveCollageLayer(
    immersive: ImmersiveCaptureState?,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    facesFlow: StateFlow<List<FocusArea>>,
    afStatus: AfStatus?,
    focusAreas: ImmutableList<FocusArea>,
    isMirrored: Boolean,
    photoLook: PhotoLook
) {
    // keeps drawing the last state while fading out (immersive turns null on dismiss)
    var last by remember { mutableStateOf<ImmersiveCaptureState?>(null) }
    if (immersive?.base != null) last = immersive
    AnimatedVisibility(
        visible = immersive?.base != null,
        enter = fadeIn(snap()),
        exit = fadeOut(BoothMotion.standard())
    ) {
        last?.let {
            ImmersiveCollageStage(
                immersive = it,
                liveViewBitmapFlow = liveViewBitmapFlow,
                facesFlow = facesFlow,
                afStatus = afStatus,
                focusAreas = focusAreas,
                isMirrored = isMirrored,
                photoLook = photoLook
            )
        }
    }
}

@Composable
private fun ImmersiveCollageStage(
    immersive: ImmersiveCaptureState,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    facesFlow: StateFlow<List<FocusArea>>,
    afStatus: AfStatus?,
    focusAreas: ImmutableList<FocusArea>,
    isMirrored: Boolean,
    photoLook: PhotoLook
) {
    val base = immersive.base ?: return
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val canvasW = base.canvasWidth.toFloat()
        val canvasH = base.canvasHeight.toFloat()
        val slots = base.slotRects
        val areas = remember(slots) { slots.associateWith { it.area().asComposePath() } }

        val lvState = liveViewBitmapFlow.collectAsStateWithLifecycle()
        val liveAspect by remember {
            derivedStateOf { lvState.value?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (3f / 2f) }
        }

        // ---- camera ----
        val target = remember(immersive.focusShot, immersive.isRevealed, slots, viewW, viewH, canvasW, canvasH) {
            if (immersive.isRevealed) {
                ImmersiveCamera.overview(canvasW, canvasH, viewW, viewH)
            } else {
                ImmersiveCamera.focus(slots, immersive.focusShot, canvasW, canvasH, viewW, viewH)
            }
        }
        /** Slot the spotlight and ring single out for [shot] (-1 = none). */
        fun spotSlots(shot: Int): List<OverlayRenderer.SlotRect> = listOfNotNull(slots.mainSlot(shot))
        val cutouts = remember(slots) { HashMap<OverlayRenderer.SlotRect, android.graphics.Path>() }
        fun cutoutOf(s: OverlayRenderer.SlotRect) = cutouts.getOrPut(s) { s.area(card = true) }
        // one spotlight mask per shot: a fresh complex path every frame would be re-tessellated
        val scrims = remember(slots, canvasW, canvasH) { HashMap<Int, androidx.compose.ui.graphics.Path>() }
        val liveShot = if (immersive.isRevealed) -1 else immersive.focusShot
        // Where the live photo is seen: its frame is there from the first moment, like in the viewfinder
        // before, while the rest of the template fades in around it.
        val liveHole = remember(slots, liveShot) {
            android.graphics.Path().apply {
                for (s in spotSlots(liveShot)) {
                    addPath(s.area().apply {
                        for (above in slots.drop(slots.indexOf(s) + 1)) op(cutoutOf(above), android.graphics.Path.Op.DIFFERENCE)
                    })
                }
            }.asComposePath()
        }
        // spotlight follows the camera: old slot until mid-flight, then the new one
        var spotFrom by remember { mutableIntStateOf(liveShot) }
        var spotTo by remember { mutableIntStateOf(liveShot) }
        var from by remember {
            mutableStateOf(ImmersiveCamera.intro(slots, immersive.focusShot, liveAspect, canvasW, canvasH, viewW, viewH))
        }
        var to by remember { mutableStateOf(from) }
        var dip by remember { mutableFloatStateOf(0f) }
        val progress = remember { Animatable(1f) }
        val reveal = remember { Animatable(0f) }
        fun currentPose(): CameraPose = ImmersiveCamera.lerp(from, to, progress.value, dip)

        LaunchedEffect(Unit) { reveal.animateTo(1f, tween(INTRO_MS, easing = BoothMotion.Travel)) }
        LaunchedEffect(target) {
            val start = currentPose()
            val intro = reveal.value < 1f && progress.value >= 1f && from == to
            from = start
            to = target
            spotFrom = if (progress.value >= 0.5f) spotTo else spotFrom
            spotTo = liveShot
            dip = if (intro) 0f else ImmersiveCamera.travelDip(start, target, viewW)
            progress.snapTo(0f)
            val ms = when {
                intro -> INTRO_MS
                immersive.isRevealed -> REVEAL_MS
                else -> immersive.timing.travelMs
            }
            progress.animateTo(1f, tween(ms, easing = BoothMotion.Travel))
        }

        // ---- base crossfade (new photo baked in) ----
        var shownBase by remember { mutableStateOf(base) }
        var shownFilled by remember { mutableIntStateOf(immersive.filled) }
        var previousBase by remember { mutableStateOf<CollagePreviewResult?>(null) }
        val baseFade = remember { Animatable(1f) }
        LaunchedEffect(base) {
            if (base === shownBase) return@LaunchedEffect
            val forward = immersive.filled >= shownFilled
            previousBase = if (forward) shownBase else null // a retake re-opens a hole: no fade
            shownBase = base
            shownFilled = immersive.filled
            if (forward) {
                baseFade.snapTo(0f)
                baseFade.animateTo(1f, tween(BASE_FADE_MS, easing = LinearEasing))
            }
            previousBase = null
        }

        // ---- snap of a freshly frozen shot ----
        var snapShot by remember { mutableIntStateOf(-1) }
        val snap = remember { Animatable(0f) }
        val frozenKeys = immersive.frozen.keys
        var knownFrozen by remember { mutableStateOf(frozenKeys) }
        LaunchedEffect(frozenKeys) {
            val added = (frozenKeys - knownFrozen).maxOrNull()
            knownFrozen = frozenKeys
            if (added == null) return@LaunchedEffect // a retake only removes one
            snapShot = added
            snap.snapTo(1f)
            snap.animateTo(0f, tween(immersive.timing.snapMs, easing = BoothMotion.Travel))
        }

        // ---- result (review) ----
        val resultAlpha by animateFloatAsState(
            targetValue = if (immersive.result != null) 1f else 0f,
            animationSpec = tween(RESULT_FADE_MS),
            label = "immersiveResult"
        )

        val pulse = rememberInfiniteTransition(label = "immersivePulse")
        val pulseAlpha by pulse.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BoothMotion.GRAND_MS, easing = LinearEasing), RepeatMode.Reverse),
            label = "immersivePulseAlpha"
        )

        // autofocus: marks where it is known, and the ring turns green once the shot is sharp
        val focusMarks = rememberFocusMarks(afStatus, focusAreas, facesFlow)
        val ringColor by animateColorAsState(
            targetValue = if (afStatus == AfStatus.SUCCESS) StatusGreen else AccentChampagne,
            animationSpec = BoothMotion.quick(),
            label = "immersiveRing"
        )

        val lookEffect = remember(photoLook, viewW, viewH) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                GpuEffectsRenderer.createLiveViewEffect(photoLook, viewW, viewH, vignette = false)?.asComposeRenderEffect()
            } else null
        }
        val description = stringResource(R.string.cd_immersive_stage)

        // 1) backdrop + the print's drop shadow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val a = reveal.value
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFF1B1F27), SurfaceDark),
                    center = Offset(size.width / 2f, size.height * 0.45f),
                    radius = max(size.width, size.height) * 0.75f
                ),
                alpha = a
            )
            withPose(currentPose()) {
                val shadowPx = 26.dp.toPx() / currentPose().scale
                // opaque print underlay (below the photo layer, so the holes still show it)
                drawIntoCanvas { c ->
                    val p = android.graphics.Paint().apply {
                        isAntiAlias = true
                        color = SurfaceDark.copy(alpha = a).toArgb()
                        setShadowLayer(shadowPx, 0f, shadowPx * 0.35f, Color.Black.copy(alpha = 0.7f * a).toArgb())
                    }
                    c.nativeCanvas.drawRect(0f, 0f, canvasW, canvasH, p)
                }
            }
        }

        // 2) photos under the template: live, dimmed live, frozen stills (graded like the live view)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { renderEffect = lookEffect }
        ) {
            val live = lvState.value?.takeIf { !it.isRecycled }
            val pose = currentPose()
            withPose(pose) {
                for (s in slots) {
                    val k = s.shotIndex
                    val frozen = immersive.frozen[k]?.takeIf { !it.isRecycled }
                    when {
                        k < shownFilled && previousBase == null -> Unit // baked into the base
                        frozen != null -> {
                            val snapping = k == snapShot && snap.value > 0f
                            drawCover(frozen, s, areas.getValue(s), false, zoom = if (snapping) 1f + 0.06f * snap.value else 1f)
                            // flash of the still snapping in (under the template: clipped by its hole)
                            if (snapping) drawPath(areas.getValue(s), Color.White.copy(alpha = 0.55f * snap.value))
                        }
                        live == null -> drawPath(areas.getValue(s), Color.Black.copy(alpha = 0.6f * reveal.value))
                        k == immersive.focusShot && !immersive.isRevealed -> drawCover(live, s, areas.getValue(s), isMirrored)
                        else -> {
                            drawCover(live, s, areas.getValue(s), isMirrored, alpha = reveal.value)
                            drawPath(areas.getValue(s), Color(0xFF0B0D11).copy(alpha = 0.62f * reveal.value))
                        }
                    }
                }
            }
        }

        // 3) the template (holes over the photos), focus ring, snap glow, final result
        val textMeasurer = rememberTextMeasurer()
        val badgeStyle = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
        ) {
            val pose = currentPose()
            withPose(pose) {
                val dst = IntSize(canvasW.roundToInt(), canvasH.roundToInt())
                fun drawTemplate(bitmap: Bitmap?, alpha: Float) {
                    val image = bitmap?.takeIf { !it.isRecycled }?.asImageBitmap() ?: return
                    if (reveal.value >= 1f) {
                        drawImage(image, dstSize = dst, alpha = alpha, filterQuality = FilterQuality.Medium)
                        return
                    }
                    clipPath(liveHole, ClipOp.Difference) {
                        drawImage(image, dstSize = dst, alpha = alpha * reveal.value, filterQuality = FilterQuality.Medium)
                    }
                    clipPath(liveHole) { drawImage(image, dstSize = dst, alpha = alpha, filterQuality = FilterQuality.Medium) }
                }
                drawTemplate(previousBase?.bitmap, alpha = 1f)
                drawTemplate(shownBase.bitmap, alpha = baseFade.value)
                val px = 1f / pose.scale
                val t = progress.value
                val spotShot = if (t < 0.5f) spotFrom else spotTo
                val spot = spotSlots(spotShot)
                val spotAlpha = (if (spotFrom == spotTo) 1f else ImmersiveCamera.spotlightFade(t)) * reveal.value
                if (spot.isNotEmpty() && spotAlpha > 0f) {
                    // spotlight: the rest of the collage steps back, the live frame stays bright
                    val scrim = scrims.getOrPut(spotShot) {
                        android.graphics.Path().apply {
                            fillType = android.graphics.Path.FillType.EVEN_ODD
                            addRect(0f, 0f, canvasW, canvasH, android.graphics.Path.Direction.CW)
                            for (s in spot) addPath(cutoutOf(s))
                        }.asComposePath()
                    }
                    drawPath(scrim, Color(0xFF05060A).copy(alpha = SPOTLIGHT_ALPHA * spotAlpha))
                    // focus ring around the live frame (the polaroid card, if any)
                    for (s in spot) {
                        if (s.shape != PhotoShape.RECT) {
                            val outline = cutoutOf(s).asComposePath()
                            drawPath(outline, ringColor.copy(alpha = 0.32f * pulseAlpha * spotAlpha), style = Stroke(width = 10.dp.toPx() * px))
                            drawPath(outline, ringColor.copy(alpha = 0.95f * spotAlpha), style = Stroke(width = 3.dp.toPx() * px))
                            continue
                        }
                        val b = s.cardBounds()
                        rotate(s.rotationDeg, pivot = Offset((s.left + s.right) / 2f, (s.top + s.bottom) / 2f)) {
                            val inset = 5.dp.toPx() * px
                            val topLeft = Offset(b[0] - inset, b[1] - inset)
                            val ringSize = Size(b[2] - b[0] + inset * 2, b[3] - b[1] + inset * 2)
                            drawRoundRect(
                                color = ringColor.copy(alpha = 0.32f * pulseAlpha * spotAlpha),
                                topLeft = topLeft,
                                size = ringSize,
                                cornerRadius = CornerRadius(10.dp.toPx() * px),
                                style = Stroke(width = 10.dp.toPx() * px)
                            )
                            drawRoundRect(
                                color = ringColor.copy(alpha = 0.95f * spotAlpha),
                                topLeft = topLeft,
                                size = ringSize,
                                cornerRadius = CornerRadius(10.dp.toPx() * px),
                                style = Stroke(width = 3.dp.toPx() * px)
                            )
                        }
                    }
                }
                // the focus belongs to the shot being left, the faces to the live image
                val showsFocus = spotFrom == spotTo || t < 0.5f
                val showsFaces = spotShot == liveShot && !immersive.frozen.containsKey(spotShot)
                if (showsFocus || showsFaces) {
                    for (s in spot) {
                        val image = ViewfinderCrop.imageRect(s.width.toFloat(), s.height.toFloat(), liveAspect)
                        val onCanvas = floatArrayOf(image[0] + s.left, image[1] + s.top, image[2] + s.left, image[3] + s.top)
                        clipPath(cutoutOf(s).asComposePath()) {
                            rotate(s.rotationDeg, pivot = Offset((s.left + s.right) / 2f, (s.top + s.bottom) / 2f)) {
                                if (showsFocus) focusMarks.drawFocus(this, onCanvas, isMirrored, px)
                                if (showsFaces) focusMarks.drawFaces(this, onCanvas, isMirrored, px, visibility = spotAlpha)
                            }
                        }
                    }
                }
                immersive.result?.takeIf { !it.isRecycled && resultAlpha > 0f }?.let {
                    drawImage(it.asImageBitmap(), dstSize = dst, alpha = resultAlpha, filterQuality = FilterQuality.Medium)
                }
            }
            // numbers of the slots still to come (fixed size, upright)
            if (!immersive.isRevealed) {
                val r = 22.dp.toPx()
                for (s in slots.map { it.shotIndex }.distinct().mapNotNull(slots::mainSlot)) {
                    val k = s.shotIndex
                    if (k <= immersive.focusShot || k < shownFilled || immersive.frozen.containsKey(k)) continue
                    val (x, y) = ImmersiveCamera.toView(pose, (s.left + s.right) / 2f, (s.top + s.bottom) / 2f, size.width, size.height)
                    drawCircle(Color.Black.copy(alpha = 0.55f * reveal.value), radius = r, center = Offset(x, y))
                    drawCircle(AccentChampagne.copy(alpha = 0.8f * reveal.value), radius = r, center = Offset(x, y), style = Stroke(1.5.dp.toPx()))
                    val text = textMeasurer.measure((k + 1).toString(), badgeStyle)
                    drawText(
                        text,
                        topLeft = Offset(x - text.size.width / 2f, y - text.size.height / 2f),
                        alpha = reveal.value
                    )
                }
            }
        }
    }
}

/** Darkness of everything outside the live frame. */
private const val SPOTLIGHT_ALPHA = 0.46f

/** View transform of [pose]: canvas point (cx, cy) to the view center, rotated, scaled. */
private inline fun DrawScope.withPose(pose: CameraPose, block: DrawScope.() -> Unit) {
    withTransform({
        translate(size.width / 2f, size.height / 2f)
        rotate(pose.rotationDeg, pivot = Offset.Zero)
        scale(pose.scale, pose.scale, pivot = Offset.Zero)
        translate(-pose.cx, -pose.cy)
    }, block)
}
