package de.optibooth.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.foundation.layout.Arrangement
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.SurfaceCard
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BoxScope.MiniPreviewAndFlyOverlay(
    miniPreviewBitmap: Bitmap?,
    /** Review phase: tappable (opens the photo) with a countdown bar. */
    miniPreviewInteractive: Boolean,
    /** Behind the preview waits a QR code, not just the picture. */
    canDownload: Boolean,
    miniPreviewRemainingSec: Int,
    /** Total review duration in seconds (progress bar scale). */
    reviewSec: Int,
    flyingPhotoBitmap: Bitmap?,
    /** Start as the full-screen immersive review instead of at the mini preview. */
    flyingFromFullscreen: Boolean = false,
    isCompactWidth: Boolean,
    rootW: Float,
    rootH: Float,
    miniPreviewX: Float,
    miniPreviewY: Float,
    galleryTargetX: Float,
    galleryTargetY: Float,
    onMiniPreviewPositioned: (Float, Float) -> Unit,
    onMiniPreviewClick: () -> Unit
) {
    val previewAlign = if (isCompactWidth) Alignment.TopEnd else Alignment.BottomEnd
    val previewModifier = if (isCompactWidth) {
        Modifier
            .align(previewAlign)
            .safeDrawingPadding()
            .padding(top = 76.dp, end = 12.dp)
    } else {
        Modifier
            .align(previewAlign)
            .safeDrawingPadding()
            .padding(end = 24.dp, bottom = 24.dp)
    }

    // A finished photo first fills the screen like a print held up for everybody, then takes its place in the corner.
    val held = miniPreviewBitmap.takeIf { miniPreviewInteractive }
    val moment = remember(held) { Animatable(if (held == null) 0f else 1f) }
    val develop = remember(held) { Animatable(if (held == null) 1f else 0f) }
    LaunchedEffect(held) {
        if (held == null) return@LaunchedEffect
        launch { develop.animateTo(1f, tween(BoothMotion.GRAND_MS, easing = LinearOutSlowInEasing)) }
        delay(PHOTO_MOMENT_MS)
        moment.animateTo(0f, tween(BoothMotion.SCENE_MS, easing = BoothMotion.Travel))
    }
    if (miniPreviewBitmap != null) {
        Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = 0.62f * moment.value * develop.value) }
    }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var cardCenter by remember { mutableStateOf(Offset.Zero) }

    AnimatedVisibility(
        visible = miniPreviewBitmap != null,
        // A fade would cut the large photo off at its place in the corner.
        enter = if (miniPreviewInteractive) EnterTransition.None else fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 1.25f, animationSpec = BoothMotion.drop()),
        exit = fadeOut(BoothMotion.quick()),
        modifier = previewModifier
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                cardSize = coords.size
                cardCenter = Offset(pos.x + coords.size.width / 2f, pos.y + coords.size.height / 2f)
                onMiniPreviewPositioned(
                    pos.x + coords.size.width / 2f,
                    pos.y + coords.size.height / 2f
                )
            }
    ) {
        miniPreviewBitmap?.let { bmp ->
            val bmpRatio = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.4f, 2.2f)
            val maxBoxW = if (isCompactWidth) 160.dp else 280.dp
            val maxBoxH = if (isCompactWidth) 200.dp else 320.dp
            val totalReview = reviewSec.coerceAtLeast(1).toFloat()
            val progressTarget = if (miniPreviewInteractive) {
                (miniPreviewRemainingSec / totalReview).coerceIn(0f, 1f)
            } else 0f
            val animatedProgress by animateFloatAsState(
                targetValue = progressTarget,
                animationSpec = tween(BoothMotion.SECOND_BAR_MS, easing = LinearEasing),
                label = "reviewBar"
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .graphicsLayer {
                        val m = moment.value
                        if (m <= 0f) return@graphicsLayer
                        if (cardSize == IntSize.Zero) {
                            alpha = 0f // not measured yet
                            return@graphicsLayer
                        }
                        val large = minOf(rootW * MOMENT_FILL / cardSize.width, rootH * MOMENT_FILL / cardSize.height)
                        val arriving = 1f + (1f - develop.value) * 0.06f
                        val s = (1f + (large - 1f) * m) * arriving
                        scaleX = s
                        scaleY = s
                        translationX = (rootW / 2f - cardCenter.x) * m
                        translationY = (rootH / 2f - cardCenter.y) * m
                        rotationZ = MOMENT_TILT * m
                    }
                    .widthIn(max = maxBoxW)
                    .heightIn(max = maxBoxH)
                    .aspectRatio(bmpRatio)
                    .border(2.dp, AccentChampagne.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
                    .then(
                        if (miniPreviewInteractive) Modifier.clickable { onMiniPreviewClick() }
                        else Modifier
                    )
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val previewImg = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = previewImg,
                        contentDescription = stringResource(R.string.cd_capture_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Comes out of the flash like a print that develops.
                    Canvas(Modifier.fillMaxSize()) { if (develop.value < 1f) drawRect(Color.White, alpha = 1f - develop.value) }
                    if (miniPreviewInteractive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer { alpha = 1f - moment.value }
                                .fillMaxWidth()
                                .background(AccentChampagne)
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (canDownload) Icons.Rounded.QrCode2 else Icons.Rounded.ZoomIn,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(if (canDownload) R.string.preview_get_photo else R.string.preview_view_photo),
                                color = Color.Black,
                                fontSize = if (isCompactWidth) 14.sp else 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .graphicsLayer { alpha = 1f - moment.value }
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(Color.Black.copy(alpha = 0.25f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedProgress)
                                    .background(Color.Black)
                            )
                        }
                    }
                }
            }
        }
    }

    val flyingBmp: Bitmap? = flyingPhotoBitmap
    if (flyingBmp != null) {
        val anim = remember(flyingBmp) { Animatable(0f) }
        LaunchedEffect(flyingBmp) {
            anim.animateTo(1f, animationSpec = tween(BoothMotion.SCENE_MS, easing = BoothMotion.Travel))
        }
        val flyingImg = remember(flyingBmp) { flyingBmp.asImageBitmap() }
        Image(
            bitmap = flyingImg,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = anim.value
                    val arcLift = sin(t * PI).toFloat() * -110f
                    val startX = if (flyingFromFullscreen) rootW / 2f else miniPreviewX
                    val startY = if (flyingFromFullscreen) rootH / 2f else miniPreviewY
                    val startScale = if (flyingFromFullscreen) FULLSCREEN_FLY_START_SCALE else 0.22f
                    val curX = startX + (galleryTargetX - startX) * t
                    val curY = startY + (galleryTargetY - startY) * t + arcLift
                    val curScale = startScale * (1f - t) + 0.06f * t
                    val curAlpha = (1f - t * 0.85f).coerceIn(0f, 1f)
                    translationX = curX - rootW / 2f
                    translationY = curY - rootH / 2f
                    scaleX = curScale
                    scaleY = curScale
                    rotationZ = if (flyingFromFullscreen) -6f * t else -8f * (1f - t)
                    alpha = curAlpha
                }
        )
    }
}

/** The immersive review shows the collage at the overview fill ([de.optibooth.ui.ImmersiveCamera.OVERVIEW_FILL]). */
private const val FULLSCREEN_FLY_START_SCALE = de.optibooth.ui.ImmersiveCamera.OVERVIEW_FILL

/** How long the photo stays large; its seconds in the corner count from then on. */
internal const val PHOTO_MOMENT_MS = 1_500L
private const val MOMENT_FILL = 0.8f
private const val MOMENT_TILT = -1.5f
