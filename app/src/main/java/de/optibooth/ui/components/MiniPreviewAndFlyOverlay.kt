package de.optibooth.ui.components

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.foundation.layout.Arrangement
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.SurfaceCard
import kotlin.math.PI
import kotlin.math.sin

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

    AnimatedVisibility(
        visible = miniPreviewBitmap != null,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 1.25f, animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)),
        exit = fadeOut(tween(120)),
        modifier = previewModifier
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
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
                animationSpec = tween(900, easing = LinearEasing),
                label = "reviewBar"
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                shadowElevation = 12.dp,
                modifier = Modifier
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
                    if (miniPreviewInteractive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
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
            anim.animateTo(1f, animationSpec = tween(560, easing = FastOutSlowInEasing))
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
