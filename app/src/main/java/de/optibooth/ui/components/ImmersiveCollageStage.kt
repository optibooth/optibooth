package de.optibooth.ui.components

import androidx.compose.material.icons.rounded.ZoomIn
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import de.optibooth.render.CollageLayout
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.render.OverlayRenderer
import de.optibooth.render.ShapeGeometry
import de.optibooth.render.ViewfinderCrop
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.isMosaic
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AfStatus
import de.optibooth.ui.CameraPose
import de.optibooth.ui.ImmersiveCamera
import de.optibooth.ui.ImmersiveCaptureState
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.SurfaceDark
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.roundToInt

/** Quick start, long soft landing: the "camera move" between slots. */
private val TravelEasing = CubicBezierEasing(0.62f, 0f, 0.18f, 1f)
private const val INTRO_MS = 900
private const val REVEAL_MS = 950
private const val BASE_FADE_MS = 340
private const val RESULT_FADE_MS = 520

/**
 * Immersive collage capture: the template fills the screen, the live view sits in the slot of the
 * current shot (under the template's frames and decoration, so viewfinder == print), empty slots
 * show a dimmed live view with their number. Shutter → the still snaps into its slot → the view
 * travels to the next slot; after the last shot it pulls back to the whole collage, which then
 * becomes the review (tap = QR / gallery).
 */
@Composable
fun ImmersiveCollageLayer(
    immersive: ImmersiveCaptureState?,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    facesFlow: StateFlow<List<FocusArea>>,
    afStatus: AfStatus?,
    focusAreas: ImmutableList<FocusArea>,
    isMirrored: Boolean,
    photoLook: PhotoLook,
    reviewInteractive: Boolean,
    canDownload: Boolean,
    reviewRemainingSec: Int,
    reviewSec: Int,
    onOpenResult: () -> Unit
) {
    // keeps drawing the last state while fading out (immersive turns null on dismiss)
    var last by remember { mutableStateOf<ImmersiveCaptureState?>(null) }
    if (immersive?.base != null) last = immersive
    AnimatedVisibility(
        visible = immersive?.base != null,
        enter = fadeIn(tween(1)),
        exit = fadeOut(tween(280))
    ) {
        last?.let {
            ImmersiveCollageStage(
                immersive = it,
                liveViewBitmapFlow = liveViewBitmapFlow,
                facesFlow = facesFlow,
                afStatus = afStatus,
                focusAreas = focusAreas,
                isMirrored = isMirrored,
                photoLook = photoLook,
                reviewInteractive = reviewInteractive && immersive != null,
                canDownload = canDownload,
                reviewRemainingSec = reviewRemainingSec,
                reviewSec = reviewSec,
                onOpenResult = onOpenResult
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
    photoLook: PhotoLook,
    reviewInteractive: Boolean,
    canDownload: Boolean,
    reviewRemainingSec: Int,
    reviewSec: Int,
    onOpenResult: () -> Unit
) {
    val base = immersive.base ?: return
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val canvasW = base.canvasWidth.toFloat()
        val canvasH = base.canvasHeight.toFloat()
        val slots = base.slotRects
        val paintOrder = remember(slots, immersive.mode) { CollageLayout.paintOrder(immersive.mode, slots) }

        val lvState = liveViewBitmapFlow.collectAsStateWithLifecycle()
        val liveAspect by remember {
            derivedStateOf { lvState.value?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (3f / 2f) }
        }

        // ---- camera ----
        // mosaics repeat a shot over tiles spread across the shape: frame one (calm, like a slot)
        val heroOnly = immersive.mode.isMosaic
        val coverage: (OverlayRenderer.SlotRect) -> Float = remember(slots, immersive.mode, base.canvasWidth, base.canvasHeight) {
            val shape = ShapeGeometry.shapeFor(immersive.mode)
            if (shape == null) {
                { 1f }
            } else {
                val cache = HashMap<OverlayRenderer.SlotRect, Float>()
                val fn: (OverlayRenderer.SlotRect) -> Float = { t ->
                    cache.getOrPut(t) { ShapeGeometry.coverage(shape, base.canvasWidth, base.canvasHeight, t) }
                }
                fn
            }
        }
        val target = remember(immersive.focusShot, immersive.isRevealed, slots, viewW, viewH, canvasW, canvasH) {
            if (immersive.isRevealed) {
                ImmersiveCamera.overview(canvasW, canvasH, viewW, viewH)
            } else {
                ImmersiveCamera.focus(slots, immersive.focusShot, canvasW, canvasH, viewW, viewH, heroOnly, coverage)
            }
        }
        /** Slots the spotlight and ring single out for [shot] (-1 = none). */
        fun spotSlots(shot: Int): List<OverlayRenderer.SlotRect> = when {
            shot < 0 -> emptyList()
            heroOnly -> listOfNotNull(ImmersiveCamera.heroSlot(slots, shot, coverage))
            else -> slots.filter { it.shotIndex == shot }
        }
        // mosaic tiles end at the shape's outline: spotlight and ring follow it
        val shapeOutline = remember(immersive.mode, base.canvasWidth, base.canvasHeight) {
            ShapeGeometry.shapeFor(immersive.mode)?.let {
                ShapeGeometry.path(it, ShapeGeometry.shapeBox(base.canvasWidth, base.canvasHeight))
            }
        }
        val cutouts = remember(slots, shapeOutline) { HashMap<OverlayRenderer.SlotRect, android.graphics.Path>() }
        fun cutoutOf(s: OverlayRenderer.SlotRect) = cutouts.getOrPut(s) { cutout(s, shapeOutline) }
        // one spotlight mask per shot: a fresh complex path every frame would be re-tessellated
        val scrims = remember(slots, shapeOutline, canvasW, canvasH) { HashMap<Int, androidx.compose.ui.graphics.Path>() }
        val liveShot = if (immersive.isRevealed) -1 else immersive.focusShot
        // Where the live photo is seen: its frame is there from the first moment, like in the viewfinder
        // before, while the rest of the template fades in around it.
        val liveHole = remember(slots, paintOrder, shapeOutline, liveShot) {
            android.graphics.Path().apply {
                for (s in spotSlots(liveShot)) {
                    addPath(photoArea(s, shapeOutline).apply {
                        for (above in paintOrder.drop(paintOrder.indexOf(s) + 1)) op(cutoutOf(above), android.graphics.Path.Op.DIFFERENCE)
                    })
                }
            }.asComposePath()
        }
        // spotlight follows the camera: old slot until mid-flight, then the new one
        var spotFrom by remember { mutableIntStateOf(liveShot) }
        var spotTo by remember { mutableIntStateOf(liveShot) }
        var from by remember {
            mutableStateOf(ImmersiveCamera.intro(slots, immersive.focusShot, liveAspect, canvasW, canvasH, viewW, viewH, coverage))
        }
        var to by remember { mutableStateOf(from) }
        var dip by remember { mutableFloatStateOf(0f) }
        val progress = remember { Animatable(1f) }
        val reveal = remember { Animatable(0f) }
        fun currentPose(): CameraPose = ImmersiveCamera.lerp(from, to, progress.value, dip)

        LaunchedEffect(Unit) { reveal.animateTo(1f, tween(INTRO_MS, easing = TravelEasing)) }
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
            progress.animateTo(1f, tween(ms, easing = TravelEasing))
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
            snap.animateTo(0f, tween(immersive.timing.snapMs, easing = TravelEasing))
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
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "immersivePulseAlpha"
        )

        // autofocus: marks where it is known, and the ring turns green once the shot is sharp
        val focusMarks = rememberFocusMarks(afStatus, focusAreas, facesFlow)
        val ringColor by animateColorAsState(
            targetValue = if (afStatus == AfStatus.SUCCESS) StatusGreen else AccentChampagne,
            animationSpec = tween(180),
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
                for (s in paintOrder) {
                    val k = s.shotIndex
                    val frozen = immersive.frozen[k]?.takeIf { !it.isRecycled }
                    when {
                        k < shownFilled && previousBase == null -> Unit // baked into the base
                        frozen != null -> {
                            val snapping = k == snapShot && snap.value > 0f
                            drawCover(frozen, s, isMirrored, alpha = 1f, zoom = if (snapping) 1f + 0.06f * snap.value else 1f)
                            // flash of the still snapping in (under the template: clipped by its hole)
                            if (snapping) drawSlotFill(s, Color.White.copy(alpha = 0.55f * snap.value))
                        }
                        live == null -> drawSlotFill(s, Color.Black.copy(alpha = 0.6f * reveal.value))
                        k == immersive.focusShot && !immersive.isRevealed -> drawCover(live, s, isMirrored, alpha = 1f)
                        else -> {
                            drawCover(live, s, isMirrored, alpha = reveal.value)
                            drawSlotFill(s, Color(0xFF0B0D11).copy(alpha = 0.62f * reveal.value))
                        }
                    }
                }
            }
        }

        // 3) the template (holes over the photos), focus ring, snap glow, final result
        val textMeasurer = rememberTextMeasurer()
        val badgeStyle = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        val multiSlotShots = remember(slots) { slots.groupingBy { it.shotIndex }.eachCount().any { it.value > 1 } }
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
                        if (shapeOutline != null) {
                            val outline = cutoutOf(s).asComposePath()
                            drawPath(outline, ringColor.copy(alpha = 0.32f * pulseAlpha * spotAlpha), style = Stroke(width = 10.dp.toPx() * px))
                            drawPath(outline, ringColor.copy(alpha = 0.95f * spotAlpha), style = Stroke(width = 3.dp.toPx() * px))
                            continue
                        }
                        val b = frameBounds(s)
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
            if (!immersive.isRevealed && !multiSlotShots) {
                val r = 22.dp.toPx()
                for (s in slots) {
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

        // 4) review: tap the collage for its QR code
        if (reviewInteractive && immersive.result != null) {
            ReviewHint(
                canDownload = canDownload,
                remainingSec = reviewRemainingSec,
                totalSec = reviewSec,
                onClick = onOpenResult
            )
        }
    }
}

@Composable
private fun ReviewHint(canDownload: Boolean, remainingSec: Int, totalSec: Int, onClick: () -> Unit) {
    val progress by animateFloatAsState(
        targetValue = (remainingSec / totalSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(900, easing = LinearEasing),
        label = "immersiveReviewBar"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AccentChampagne,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 18.dp)
                .widthIn(min = 180.dp)
                .clip(RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Icon(if (canDownload) Icons.Rounded.QrCode2 else Icons.Rounded.ZoomIn, contentDescription = null, tint = Color.Black, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(if (canDownload) R.string.preview_get_photo else R.string.preview_view_photo),
                        color = Color.Black,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .background(Color.Black)
                    )
                }
            }
        }
    }
}

/** Darkness of everything outside the live frame. */
private const val SPOTLIGHT_ALPHA = 0.46f

/** Visible frame of slot [s] (unrotated): the polaroid card around the photo, else the photo. */
private fun frameBounds(s: OverlayRenderer.SlotRect): FloatArray =
    if (s.polaroidStyle) CollageLayout.polaroidCard(s.left, s.top, s.right, s.bottom)
    else floatArrayOf(s.left.toFloat(), s.top.toFloat(), s.right.toFloat(), s.bottom.toFloat())

/** Spotlight cut-out for slot [s]: its frame, rotated like the slot, clipped to a mosaic [outline]. */
private fun cutout(s: OverlayRenderer.SlotRect, outline: android.graphics.Path?): android.graphics.Path {
    val b = frameBounds(s)
    return android.graphics.Path().apply {
        addRect(b[0], b[1], b[2], b[3], android.graphics.Path.Direction.CW)
        if (s.rotationDeg != 0f) {
            transform(android.graphics.Matrix().apply { setRotate(s.rotationDeg, (s.left + s.right) / 2f, (s.top + s.bottom) / 2f) })
        }
        if (outline != null) op(outline, android.graphics.Path.Op.INTERSECT)
    }
}

/** The photo of slot [s] without its polaroid card, rotated like the slot, clipped to a mosaic [outline]. */
private fun photoArea(s: OverlayRenderer.SlotRect, outline: android.graphics.Path?): android.graphics.Path =
    cutout(s.copy(polaroidStyle = false), outline)

/** View transform of [pose]: canvas point (cx, cy) to the view center, rotated, scaled. */
private inline fun DrawScope.withPose(pose: CameraPose, block: DrawScope.() -> Unit) {
    withTransform({
        translate(size.width / 2f, size.height / 2f)
        rotate(pose.rotationDeg, pivot = Offset.Zero)
        scale(pose.scale, pose.scale, pivot = Offset.Zero)
        translate(-pose.cx, -pose.cy)
    }, block)
}

private fun DrawScope.drawSlotFill(s: OverlayRenderer.SlotRect, color: Color) {
    rotate(s.rotationDeg, pivot = Offset((s.left + s.right) / 2f, (s.top + s.bottom) / 2f)) {
        drawRect(color, topLeft = Offset(s.left.toFloat(), s.top.toFloat()), size = Size(s.width.toFloat(), s.height.toFloat()))
    }
}

/** [bmp] fill-cropped into slot [s] (its rotation, mirrored like the viewfinder), [zoom] ≥ 1 pops it. */
private fun DrawScope.drawCover(bmp: Bitmap, s: OverlayRenderer.SlotRect, mirrored: Boolean, alpha: Float, zoom: Float = 1f) {
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    if (bw < 1f || bh < 1f || s.width < 1 || s.height < 1) return
    val cover = max(s.width / bw, s.height / bh)
    val srcW = (s.width / cover).roundToInt().coerceIn(1, bmp.width)
    val srcH = (s.height / cover).roundToInt().coerceIn(1, bmp.height)
    val srcX = ((bmp.width - srcW) / 2).coerceAtLeast(0)
    val srcY = ((bmp.height - srcH) / 2).coerceAtLeast(0)
    val pivot = Offset((s.left + s.right) / 2f, (s.top + s.bottom) / 2f)
    rotate(s.rotationDeg, pivot = pivot) {
        clipRect(s.left.toFloat(), s.top.toFloat(), s.right.toFloat(), s.bottom.toFloat()) {
            scale(if (mirrored) -zoom else zoom, zoom, pivot = pivot) {
                drawImage(
                    image = bmp.asImageBitmap(),
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(s.left, s.top),
                    dstSize = IntSize(s.width, s.height),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low
                )
            }
        }
    }
}
