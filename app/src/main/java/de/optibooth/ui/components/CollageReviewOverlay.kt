package de.optibooth.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.CollageLook
import de.optibooth.settings.isMosaic
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.CollageReview
import de.optibooth.ui.SurfaceDark

/** The finished collage: look at it, take it along, try it in another style. */
@Composable
internal fun CollageReviewOverlay(
    picture: Bitmap,
    review: CollageReview,
    remainingSec: Int,
    /** The code that leads to the photo; with a guest Wi-Fi the way into the network comes first. */
    code: @Composable (review: CollageReview, sizeDp: Int, isWide: Boolean) -> Unit,
    onLook: (CollageLook) -> Unit,
    /** Somebody is there: nothing may disappear under the finger. */
    onTouch: () -> Unit,
    onOpen: () -> Unit,
    onAgain: () -> Unit,
    onDone: () -> Unit
) {
    val latestTouch by rememberUpdatedState(onTouch)
    val arrive = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrive.animateTo(1f, BoothMotion.drop()) }
    Box(
        Modifier
            .fillMaxSize()
            .background(SurfaceDark.copy(alpha = 0.94f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) latestTouch()
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            val sideways = maxWidth > maxHeight
            // On a phone the code stands next to its text: that leaves the collage more height.
            val isPhone = min(maxWidth, maxHeight) < 560.dp
            val codeSize = if (isPhone) 124.dp else (min(maxWidth, maxHeight) * 0.24f).coerceIn(140.dp, 190.dp)
            val paper: @Composable (Modifier) -> Unit = { modifier ->
                // The choice of tiles sits half on the lower edge, as before the photo.
                BoxWithConstraints(if (review.mode.isMosaic) modifier.padding(bottom = TILES_BAR / 2) else modifier, contentAlignment = Alignment.Center) {
                    val aspect = picture.width / picture.height.coerceAtLeast(1).toFloat()
                    val w = min(maxWidth, maxHeight * aspect)
                    Box(
                        Modifier
                            .size(w, w / aspect)
                            .graphicsLayer {
                                val s = 0.9f + 0.1f * arrive.value
                                scaleX = s
                                scaleY = s
                                rotationZ = (1f - arrive.value) * -4f
                            }
                            .shadow(20.dp, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClickLabel = stringResource(R.string.preview_view_photo), onClick = onOpen)
                    ) {
                        Crossfade(picture, animationSpec = BoothMotion.standard(), label = "collageReview") {
                            Image(
                                remember(it) { it.asImageBitmap() }, contentDescription = stringResource(R.string.cd_capture_preview),
                                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (review.isRendering) {
                            CircularProgressIndicator(color = AccentChampagne, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).size(26.dp), strokeWidth = 3.dp)
                        }
                    }
                    if (review.mode.isMosaic) {
                        MosaicTilesChoice(review.look.mosaicColumns, { onLook(review.look.copy(mosaicColumns = it)) }, Modifier.offset(y = w / aspect / 2), TILES_BAR)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isPhone) Text(stringResource(R.string.review_other_style), color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
                    CollageStyleChoice(review.look, { onLook(review.look.copy(style = it)) }, dotSize = if (isPhone) 46.dp else 52.dp)
                    CollageColorChoice(review.look, { onLook(review.look.copy(color = it)) }, dotSize = if (isPhone) 24.dp else 28.dp)
                }
                code(review, codeSize.value.toInt(), isPhone)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button(
                        onClick = onAgain, shape = CircleShape, modifier = Modifier.heightIn(min = 60.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.review_again), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    }
                    DoneButton(if (review.isHeld) 1f else remainingSec / review.totalSec.coerceAtLeast(1).toFloat(), onDone)
                }
            }
            if (sideways) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    paper(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.width(360.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (isPhone) 14.dp else 20.dp)) {
                    Text(stringResource(R.string.review_title), color = Color.White, fontFamily = displayFont(), fontSize = if (isPhone) 30.sp else 40.sp)
                    paper(Modifier.weight(1f).fillMaxWidth())
                    controls()
                }
            }
        }
    }
}

/** The button fills up while time runs: at the end it presses itself. After a touch time stands still. */
@Composable
private fun DoneButton(remaining: Float, onClick: () -> Unit) {
    val passed by animateFloatAsState((1f - remaining).coerceIn(0f, 1f), tween(BoothMotion.SECOND_BAR_MS, easing = LinearEasing), label = "reviewTime")
    Button(
        onClick = onClick, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White),
        modifier = Modifier.heightIn(min = 60.dp).clip(CircleShape).drawBehind { drawRect(Color.White.copy(alpha = 0.16f), size = Size(size.width * passed, size.height)) }
    ) {
        Text(stringResource(R.string.common_done), fontSize = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 12.dp))
    }
}
