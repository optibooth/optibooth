package de.optibooth.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.CollageEditorAction
import de.optibooth.ui.CollageEditorUiState
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBg
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.glassBorderBrush
import kotlin.math.min

/** The rendered collage preview: tap a slot to select it, plus empty/swap/rendering hints. */
@Composable
internal fun CollageStageArea(
    state: CollageEditorUiState,
    onAction: (CollageEditorAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val preview = state.previewBitmap

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0A0C10))
            .border(1.dp, glassBorderBrush(), RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (preview != null && !preview.isRecycled) {
            val imageBitmap = remember(preview) { preview.asImageBitmap() }
            val bmpW = state.previewCanvasWidth.coerceAtLeast(1).toFloat()
            val bmpH = state.previewCanvasHeight.coerceAtLeast(1).toFloat()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val availW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val availH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val scale = min(availW / bmpW, availH / bmpH)
                    val drawW = bmpW * scale
                    val drawH = bmpH * scale

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(drawW, drawH, availW, availH) {
                                detectTapGestures { offset ->
                                    val left = (availW - drawW) / 2f
                                    val top = (availH - drawH) / 2f
                                    val rx = (offset.x - left) / drawW
                                    val ry = (offset.y - top) / drawH
                                    if (rx in 0f..1f && ry in 0f..1f) {
                                        onAction(CollageEditorAction.TapCanvasNormalized(rx, ry))
                                    } else {
                                        onAction(CollageEditorAction.SelectSlot(null))
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = stringResource(R.string.cd_editor_preview),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Interactive Slot Selection Highlight Overlay
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val left = (size.width - drawW) / 2f
                            val top = (size.height - drawH) / 2f
                            state.previewSlotRects.forEach { rect ->
                                val isSelected = rect.shotIndex == state.selectedSlotIndex
                                val isSwapSource = rect.shotIndex == state.swapSourceIndex
                                if (isSelected || isSwapSource) {
                                    val x = left + rect.left * scale
                                    val y = top + rect.top * scale
                                    val w = rect.width * scale
                                    val h = rect.height * scale
                                    val color = if (isSwapSource) StatusGreen else AccentChampagne
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(x, y),
                                        size = Size(w, h),
                                        cornerRadius = CornerRadius(10f, 10f),
                                        style = Stroke(width = if (isSwapSource) 6f else 4f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            CircularProgressIndicator(color = AccentChampagne, modifier = Modifier.size(32.dp))
        }

        // Empty-State Hint
        if (state.slots.all { it.file == null }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = GlassBg,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(14.dp)
                    .border(1.dp, AccentChampagne.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            ) {
                Text(
                    text = stringResource(R.string.editor_empty_hint),
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Swap Mode Banner
        AnimatedVisibility(
            visible = state.swapSourceIndex != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xE6142A1E),
                modifier = Modifier.border(1.dp, StatusGreen.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.editor_swap_hint),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    TextButton(onClick = { onAction(CollageEditorAction.CancelSwap) }) {
                        Text(stringResource(R.string.common_cancel), color = StatusGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Subtle Rendering Indicator
        if (state.isRenderingPreview) {
            Surface(
                shape = CircleShape,
                color = GlassBg,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                CircularProgressIndicator(
                    color = AccentChampagne,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(16.dp)
                )
            }
        }
    }
}
