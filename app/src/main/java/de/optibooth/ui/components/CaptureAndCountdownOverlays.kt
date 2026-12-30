package de.optibooth.ui.components

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.graphicsLayer
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraState
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AnimatedShutterControl
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.GlassBg
import de.optibooth.ui.GlassIconPill
import de.optibooth.ui.BannerMessage
import de.optibooth.ui.CaptureUiState
import de.optibooth.ui.CameraPickerState
import de.optibooth.ui.UiText
import de.optibooth.ui.asString
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.glassBorderBrush

@Composable
fun BoxScope.CaptureAndCountdownOverlays(
    cameraState: CameraState,
    hasLiveView: Boolean,
    capture: CaptureUiState,
    settings: OptiboothSettings,
    cameraPicker: CameraPickerState,
    savedCount: Int,
    showGallery: Boolean,
    showSettings: Boolean,
    isCompactWidth: Boolean,
    isCompactHeight: Boolean,
    modeExpanded: Boolean,
    onToggleModeMenu: () -> Unit,
    onDismissModeMenu: () -> Unit,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?,
    onSetMosaicGrid: (Int) -> Unit,
    onShutterClick: () -> Unit,
    onCancelCountdown: () -> Unit,
    onToggleCapturePause: () -> Unit,
    onRetakeLastShot: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onForceReconnect: () -> Unit,
    onSelectCameraProvider: (String) -> Unit
) {
    val canShoot = cameraState is CameraState.Ready &&
        !capture.isCaptureActive &&
        capture.countdown == null &&
        capture.immersive == null && // the full-screen immersive review owns the screen

        !showGallery &&
        !showSettings

    // Each overlay below reads only its own fields, so a countdown tick or a review-second
    // update recomposes just the countdown instead of every overlay.
    ShutterOverlay(
        visible = canShoot,
        captureMode = settings.captureMode,
        hasLiveView = hasLiveView,
        frameText = settings.frameText,
        mosaicGrid = settings.mosaicGrid,
        modeExpanded = modeExpanded,
        isCompactWidth = isCompactWidth,
        isCompactHeight = isCompactHeight,
        onToggleModeMenu = onToggleModeMenu,
        onDismissModeMenu = onDismissModeMenu,
        onSelectCaptureMode = onSelectCaptureMode,
        onLoadTemplatePreview = onLoadTemplatePreview,
        onSetMosaicGrid = onSetMosaicGrid,
        onShutterClick = onShutterClick
    )

    // The camera is ready again while the picture is still being made: without this, nothing seems to happen.
    val isRendering = capture.isRendering && cameraState !is CameraState.Capturing &&
        capture.boomerangRecording == null && !capture.boomerangProcessing
    CapturingIndicator(
        visible = cameraState is CameraState.Capturing || isRendering,
        text = (if (isRendering) UiText.Res(R.string.capture_rendering) else capture.shotProgressText)?.asString()
            ?: stringResource(R.string.capture_in_progress)
    )

    BoomerangIndicator(recording = capture.boomerangRecording, processing = capture.boomerangProcessing)

    capture.countdown?.let { sec ->
        CountdownOverlay(
            sec = sec,
            isCapturePaused = capture.isCapturePaused,
            collageShotIndex = capture.collageShotIndex,
            collageShotTotal = capture.collageShotTotal,
            canRetakeLastShot = capture.canRetakeLastShot,
            immersive = capture.immersive?.base != null,
            onCancelCountdown = onCancelCountdown,
            onToggleCapturePause = onToggleCapturePause,
            onRetakeLastShot = onRetakeLastShot
        )
    }

    FlashOverlay(visible = capture.showFlash)

    CameraUnavailableOverlay(
        visible = !showSettings && !showGallery && (
            cameraState is CameraState.Disconnected ||
                cameraState is CameraState.Connecting ||
                cameraState is CameraState.Error
            ),
        cameraState = cameraState,
        picker = cameraPicker,
        savedCount = savedCount,
        onRequestCameraPermission = onRequestCameraPermission,
        onOpenGallery = onOpenGallery,
        onOpenSettings = onOpenSettings,
        onForceReconnect = onForceReconnect,
        onSelectCameraProvider = onSelectCameraProvider
    )
}

@Composable
private fun BoxScope.ShutterOverlay(
    visible: Boolean,
    captureMode: CaptureMode,
    hasLiveView: Boolean,
    frameText: String,
    mosaicGrid: Int,
    modeExpanded: Boolean,
    isCompactWidth: Boolean,
    isCompactHeight: Boolean,
    onToggleModeMenu: () -> Unit,
    onDismissModeMenu: () -> Unit,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?,
    onSetMosaicGrid: (Int) -> Unit,
    onShutterClick: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(BoothMotion.standard()) + scaleIn(initialScale = 0.85f),
        exit = fadeOut(BoothMotion.quick()) + scaleOut(targetScale = 0.85f),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .safeDrawingPadding()
            .padding(bottom = if (isCompactWidth) 18.dp else 22.dp)
    ) {
        AnimatedShutterControl(
            currentMode = captureMode,
            hasLiveView = hasLiveView,
            modeExpanded = modeExpanded,
            asSheet = isCompactWidth || isCompactHeight,
            onToggleModeMenu = onToggleModeMenu,
            onDismissModeMenu = onDismissModeMenu,
            onSelectMode = onSelectCaptureMode,
            frameText = frameText,
            onLoadTemplatePreview = onLoadTemplatePreview,
            mosaicGrid = mosaicGrid,
            onMosaicGridChange = onSetMosaicGrid,
            onClick = onShutterClick
        )
    }
}

/** Boomerang: pulsing REC pill with progress while recording, spinner while the clip is encoded. */
@Composable
private fun BoxScope.BoomerangIndicator(recording: Float?, processing: Boolean) {
    AnimatedVisibility(
        visible = recording != null || processing,
        enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 0.9f),
        exit = fadeOut(BoothMotion.standard()),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .safeDrawingPadding()
            .padding(top = 74.dp)
    ) {
        val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "rec").animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                tween(BoothMotion.SCENE_MS),
                androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "recPulse"
        )
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GlassBg,
            modifier = Modifier.border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
        ) {
            Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recording != null) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .graphicsLayer { alpha = pulse.value }
                                .background(Color(0xFFEF4444), CircleShape)
                        )
                    } else {
                        CircularProgressIndicator(color = AccentChampagne, strokeWidth = 2.5.dp, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(if (recording != null) R.string.capture_boomerang_recording else R.string.capture_boomerang_processing),
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (recording != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { recording },
                        color = Color(0xFFEF4444),
                        trackColor = Color.White.copy(alpha = 0.15f),
                        modifier = Modifier.width(220.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.CapturingIndicator(visible: Boolean, text: String) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 0.9f),
        exit = fadeOut(BoothMotion.quick()),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .safeDrawingPadding()
            .padding(top = 74.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard.copy(alpha = 0.94f), // readable on light templates, too
            modifier = Modifier.border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                CircularProgressIndicator(
                    color = AccentChampagne,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
private fun CountdownOverlay(
    sec: Int,
    isCapturePaused: Boolean,
    collageShotIndex: Int,
    collageShotTotal: Int,
    canRetakeLastShot: Boolean,
    /** Over the immersive collage: light scrim, the collage itself shows the progress. */
    immersive: Boolean,
    onCancelCountdown: () -> Unit,
    onToggleCapturePause: () -> Unit,
    onRetakeLastShot: () -> Unit
) {
    val ringProgress = remember(sec) { Animatable(1f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(sec) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    LaunchedEffect(sec, isCapturePaused) {
        if (isCapturePaused) return@LaunchedEffect
        if (ringProgress.value == 1f) {
            ringProgress.animateTo(0f, animationSpec = tween(BoothMotion.SECOND_BAR_MS, easing = LinearEasing))
        } else {
            val remainingMs = (ringProgress.value * BoothMotion.SECOND_BAR_MS).toInt().coerceAtLeast(1)
            ringProgress.animateTo(0f, animationSpec = tween(remainingMs, easing = LinearEasing))
        }
    }

    val remainingDescription = stringResource(R.string.cd_countdown_remaining, sec)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { liveRegion = LiveRegionMode.Assertive; contentDescription = remainingDescription }
            .background(Color.Black.copy(alpha = if (immersive) 0.12f else 0.34f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(260.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(240.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                            ),
                            CircleShape
                        )
                )
                Canvas(modifier = Modifier.size(236.dp)) {
                    val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.14f),
                        style = stroke
                    )
                    drawArc(
                        color = AccentChampagne,
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgress.value,
                        useCenter = false,
                        style = stroke
                    )
                }
                AnimatedContent(
                    targetState = sec,
                    transitionSpec = {
                        (scaleIn(
                            initialScale = 1.45f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                        ) + fadeIn(BoothMotion.quick())) togetherWith (scaleOut(targetScale = 0.7f) + fadeOut(BoothMotion.quick()))
                    },
                    label = "countdown"
                ) { count ->
                    Text(
                        text = count.toString(),
                        color = Color.White,
                        fontSize = 148.sp,
                        fontWeight = FontWeight.Light,
                        style = TextStyle(
                            fontFeatureSettings = "tnum",
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.65f),
                                offset = Offset(0f, 4f),
                                blurRadius = 18f
                            )
                        )
                    )
                }
            }

            if (collageShotTotal > 1 && !immersive) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GlassBg,
                    modifier = Modifier.border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(20.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.capture_shot_of_total, collageShotIndex, collageShotTotal),
                            color = AccentChampagne,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        for (i in 1..collageShotTotal) {
                            val active = i <= collageShotIndex
                            val dotScale by animateFloatAsState(
                                targetValue = if (i == collageShotIndex) 1.3f else 1f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "shotDot$i"
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .scale(dotScale)
                                    .clip(CircleShape)
                                    .background(if (active) AccentChampagne else Color.White.copy(alpha = 0.25f))
                            )
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 28.dp)
        ) {
            GlassIconPill(
                icon = if (isCapturePaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                label = stringResource(if (isCapturePaused) R.string.capture_resume else R.string.capture_pause),
                contentDescription = stringResource(
                    if (isCapturePaused) R.string.cd_countdown_resume else R.string.cd_countdown_pause
                ),
                tint = AccentChampagne,
                highlighted = isCapturePaused,
                onClick = onToggleCapturePause
            )
            if (canRetakeLastShot) {
                val retakeLabel = stringResource(R.string.capture_retake_last)
                GlassIconPill(
                    icon = Icons.Rounded.Replay,
                    // Next to it, "cancel" would not fit on a phone.
                    label = retakeLabel.takeUnless { LocalConfiguration.current.screenWidthDp < 600 },
                    contentDescription = retakeLabel,
                    tint = AccentChampagne,
                    highlighted = false,
                    onClick = onRetakeLastShot
                )
            }
            GlassIconPill(
                icon = Icons.Rounded.Close,
                label = stringResource(R.string.common_cancel),
                contentDescription = stringResource(R.string.cd_countdown_cancel),
                tint = Color.White,
                highlighted = false,
                onClick = onCancelCountdown
            )
        }
    }
}

@Composable
private fun FlashOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(BoothMotion.FLASH_MS)),
        exit = fadeOut(BoothMotion.standard())
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
        )
    }
}

@Composable
internal fun BoxScope.StatusBannerOverlay(
    bannerMessage: BannerMessage?,
    isCapturing: Boolean,
    onSendCrashReport: () -> Unit,
    onDismiss: () -> Unit
) {
    val bannerTopPad = if (isCapturing) 128.dp else 76.dp
    // Keep the last message during the exit animation instead of fading out an empty red pill.
    var lastBanner by remember { mutableStateOf(bannerMessage) }
    if (bannerMessage != null) lastBanner = bannerMessage
    AnimatedVisibility(
        visible = bannerMessage != null,
        enter = fadeIn(BoothMotion.quick()),
        exit = fadeOut(BoothMotion.standard()),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .safeDrawingPadding()
            .padding(top = bannerTopPad, start = 20.dp, end = 20.dp)
    ) {
        val banner = bannerMessage ?: lastBanner
        val isError = banner?.isError != false
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isError) Color(0xD9991B1B) else SurfaceCard.copy(alpha = 0.94f),
            modifier = Modifier
                .border(
                    1.dp,
                    if (isError) StatusRed.copy(alpha = 0.6f) else StatusGreen.copy(alpha = 0.6f),
                    RoundedCornerShape(16.dp)
                )
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = stringResource(R.string.common_close), onClick = onDismiss)
                .semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (isError) StatusRed else StatusGreen,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = banner?.text?.asString().orEmpty(),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (banner?.offersCrashReport == true) {
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(onClick = onSendCrashReport) {
                        Text(stringResource(R.string.banner_send_report), color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
