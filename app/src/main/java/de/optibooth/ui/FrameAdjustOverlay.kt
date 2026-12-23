package de.optibooth.ui

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.East
import androidx.compose.material.icons.rounded.North
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.South
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.West
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameAnchor
import de.optibooth.render.frame.FrameFit
import de.optibooth.render.frame.FramePart
import de.optibooth.ui.components.modalScrim
import de.optibooth.ui.components.modalSurface

/** State of the "adapt frame to formats" sheet (import preview + tap correction). */
@Immutable
data class FrameEditorUiState(
    val frameId: String,
    /** Frame name; null when the frame is not (yet) listed — the UI shows a generic label. */
    val label: String?,
    val frame: AdaptiveFrame? = null,
    val selectedPartId: String? = null,
    val previews: List<Pair<String, Bitmap>> = emptyList(),
    val partThumbs: Map<String, Bitmap> = emptyMap(),
    val isBusy: Boolean = true
)

/**
 * Shows the automatically decomposed frame in 3:2 / 1:1 / 3:4 / 9:16 and lets the user fix a part
 * with two taps: anchor (3×3 grid) and behaviour (fixed / stretch / repeat / distribute / ends).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FrameAdjustOverlay(
    state: FrameEditorUiState,
    onSelectPart: (String) -> Unit,
    onUpdatePart: (partId: String, anchor: FrameAnchor?, fit: FrameFit?) -> Unit,
    onRedetect: () -> Unit,
    onClose: () -> Unit
) {
    // Composed above Settings, so Back closes this editor first instead of the screen below.
    BackHandler(onBack = onClose)
    val title = stringResource(R.string.frame_adjust_title)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center
    ) {
        // Blocks touches to the settings below; this editor closes only via Done / back.
        Box(Modifier.matchParentSize().modalScrim(onDismiss = {}))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier
                .widthIn(max = 1100.dp)
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp)
                .border(1.dp, GlassBorder, RoundedCornerShape(24.dp))
                .modalSurface(title)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(state.label ?: stringResource(R.string.common_frame), color = TextSecondary, fontSize = 13.sp)
                    }
                    OutlinedButton(onClick = onRedetect, enabled = !state.isBusy) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.frame_adjust_redetect), color = AccentChampagne)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onClose,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.common_done))
                    }
                }
                AnimatedVisibility(visible = state.isBusy) {
                    LinearProgressIndicator(color = AccentChampagne, trackColor = SurfaceElevated, modifier = Modifier.fillMaxWidth())
                }

                // ---------------- previews in all reference formats
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                    val ratios = listOf("3:2" to 1.5f, "1:1" to 1f, "3:4" to 0.75f, "9:16" to 9f / 16f)
                    ratios.forEach { (label, aspect) ->
                        val previewDescription = stringResource(R.string.cd_frame_adjust_preview, label)
                        val bmp = state.previews.firstOrNull { it.first == label }?.second
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(aspect)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(aspect)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceElevated)
                                    .semantics { contentDescription = previewDescription }
                            ) {
                                Crossfade(targetState = bmp, animationSpec = tween(180), label = "framePreview$label") { b ->
                                    if (b != null) {
                                        val img = remember(b) { b.asImageBitmap() }
                                        Image(img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(label, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                // ---------------- parts
                val frame = state.frame
                if (frame != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                        frame.parts.forEach { part ->
                            PartRow(
                                part = part,
                                thumb = state.partThumbs[part.id],
                                selected = part.id == state.selectedPartId,
                                enabled = !state.isBusy,
                                onSelect = { onSelectPart(part.id) },
                                onAnchor = { onUpdatePart(part.id, it, null) },
                                onFit = { onUpdatePart(part.id, null, it) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartRow(
    part: FramePart,
    thumb: Bitmap?,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onAnchor: (FrameAnchor) -> Unit,
    onFit: (FrameFit) -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) AccentChampagne.copy(alpha = 0.10f) else SurfaceElevated)
            .border(if (selected) 2.dp else 1.dp, if (selected) AccentChampagne else GlassBorder, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF3A4656)),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    val img = remember(thumb) { thumb.asImageBitmap() }
                    Image(img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(partLabel(part), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.frame_adjust_part_summary, stringResource(part.anchor.labelRes), stringResource(part.fit.labelRes)), color = TextSecondary, fontSize = 12.sp)
            }
        }
        AnimatedVisibility(visible = selected) {
            Row(modifier = Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                AnchorGrid(selected = part.anchor, enabled = enabled, onSelect = onAnchor)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    SettingsSubLabel(stringResource(R.string.frame_adjust_behavior))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FrameFit.entries.forEach { fit ->
                            val allowed = fit == FrameFit.FIXED || part.anchor.isEdge
                            FilterChip(
                                selected = part.fit == fit,
                                enabled = enabled && allowed,
                                onClick = { onFit(fit) },
                                label = { Text(stringResource(fit.labelRes), fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SurfaceCard,
                                    labelColor = Color.White.copy(alpha = 0.86f),
                                    selectedContainerColor = AccentChampagne,
                                    selectedLabelColor = Color.Black
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the part is, by its anchor: a row of motifs, a band along an edge or a single motif. */
@Composable
private fun partLabel(part: FramePart): String {
    val anchor = stringResource(part.anchor.labelRes)
    return when {
        part.pieces.size > 1 -> stringResource(R.string.frame_part_row, anchor, part.pieces.size)
        part.fit == FrameFit.FIXED -> stringResource(R.string.frame_part_motif, anchor)
        else -> stringResource(R.string.frame_part_band, anchor)
    }
}

/** 3×3 anchor picker (corners, edges, center) with direction icons. */
@Composable
private fun AnchorGrid(selected: FrameAnchor, enabled: Boolean, onSelect: (FrameAnchor) -> Unit) {
    Column {
        SettingsSubLabel(stringResource(R.string.frame_adjust_anchor))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.selectableGroup()) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 3) {
                        val anchor = FrameAnchor.entries[row * 3 + col]
                        val isSel = anchor == selected
                        val anchorDescription = stringResource(R.string.cd_frame_adjust_anchor, stringResource(anchor.labelRes))
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) AccentChampagne else SurfaceCard)
                                .border(1.dp, if (isSel) AccentChampagne else GlassBorder, RoundedCornerShape(8.dp))
                                .selectable(selected = isSel, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(anchor) })
                                .semantics { contentDescription = anchorDescription },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(anchorIcon(anchor), contentDescription = null, tint = if (isSel) Color.Black else Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun anchorIcon(anchor: FrameAnchor): ImageVector = when (anchor) {
    FrameAnchor.TOP_LEFT -> Icons.Rounded.NorthWest
    FrameAnchor.TOP -> Icons.Rounded.North
    FrameAnchor.TOP_RIGHT -> Icons.Rounded.NorthEast
    FrameAnchor.LEFT -> Icons.Rounded.West
    FrameAnchor.CENTER -> Icons.Rounded.CenterFocusStrong
    FrameAnchor.RIGHT -> Icons.Rounded.East
    FrameAnchor.BOTTOM_LEFT -> Icons.Rounded.SouthWest
    FrameAnchor.BOTTOM -> Icons.Rounded.South
    FrameAnchor.BOTTOM_RIGHT -> Icons.Rounded.SouthEast
}
