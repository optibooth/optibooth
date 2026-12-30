package de.optibooth.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.optibooth.R
import de.optibooth.ui.CollageEditorAction
import de.optibooth.collage.CollageSlotState
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.glassBorderBrush

/** Slot thumbnails plus the actions for the selected slot (pick, swap, mirror, clear). */
@Composable
internal fun SlotFilmstripBar(
    slots: List<CollageSlotState>,
    selectedIndex: Int?,
    swapSourceIndex: Int?,
    onAction: (CollageEditorAction) -> Unit
) {
    val selectedSlot = selectedIndex?.let { slots.getOrNull(it) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, glassBorderBrush(), RoundedCornerShape(16.dp))
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val photos: @Composable (Modifier) -> Unit = { modifier ->
                Row(
                    modifier = modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    slots.forEach { slot ->
                        SlotThumbChip(
                            slot = slot,
                            isSelected = slot.index == selectedIndex,
                            isSwapSource = slot.index == swapSourceIndex,
                            onClick = { onAction(CollageEditorAction.SelectSlot(slot.index)) }
                        )
                    }
                }
            }
            val actions: @Composable (Modifier) -> Unit = { modifier ->
                if (selectedSlot != null) SlotActions(selectedSlot, slots.size > 1, swapSourceIndex, onAction, modifier)
            }
            if (maxWidth < 560.dp) {
                // A phone: the photos keep the full width, what can be done with one stands below.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    photos(Modifier.fillMaxWidth())
                    actions(Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    photos(Modifier.weight(1f))
                    actions(Modifier)
                }
            }
        }
    }
}

/** What can be done with the selected photo, in the middle of the bar. */
@Composable
private fun SlotActions(slot: CollageSlotState, canSwap: Boolean, swapSourceIndex: Int?, onAction: (CollageEditorAction) -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        SlotActionPill(
            icon = Icons.Rounded.PhotoLibrary,
            label = stringResource(if (slot.file == null) R.string.editor_slot_choose else R.string.editor_slot_photo),
            highlighted = true,
            onClick = { onAction(CollageEditorAction.OpenPhotoPicker(slot.index)) }
        )
        if (slot.file != null) {
            if (canSwap) {
                SlotActionPill(
                    icon = Icons.Rounded.SwapHoriz,
                    label = stringResource(R.string.editor_slot_swap),
                    highlighted = swapSourceIndex == slot.index,
                    onClick = { onAction(CollageEditorAction.StartSwapSlot(slot.index)) }
                )
            }
            SlotActionPill(
                icon = Icons.Rounded.DeleteOutline,
                label = stringResource(R.string.editor_slot_remove),
                contentDescription = stringResource(R.string.cd_editor_remove_photo),
                highlighted = false,
                isDestructive = true,
                onClick = { onAction(CollageEditorAction.ClearSlot(slot.index)) }
            )
        }
    }
}

@Composable
private fun SlotThumbChip(
    slot: CollageSlotState,
    isSelected: Boolean,
    isSwapSource: Boolean,
    onClick: () -> Unit
) {
    val context = LocalPlatformContext.current
    val borderColor = when {
        isSwapSource -> StatusGreen
        isSelected -> AccentChampagne
        else -> GlassBorder
    }
    Box(
        modifier = Modifier
            .size(width = 58.dp, height = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .border(if (isSelected || isSwapSource) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (slot.file != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(slot.file)
                    .size(160)
                    .crossfade(150)
                    .build(),
                contentDescription = stringResource(R.string.cd_editor_slot, slot.index + 1),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.cd_editor_add_photo),
                tint = AccentChampagne.copy(alpha = 0.75f),
                modifier = Modifier.size(20.dp)
            )
        }
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(3.dp)
        ) {
            Text(
                text = "${slot.index + 1}",
                color = if (isSelected) AccentChampagne else Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        if (slot.mirrored) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = AccentChampagne.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Flip,
                    contentDescription = stringResource(R.string.cd_editor_mirrored),
                    tint = Color.Black,
                    modifier = Modifier
                        .padding(2.dp)
                        .size(10.dp)
                )
            }
        }
    }
}

@Composable
private fun SlotActionPill(
    icon: ImageVector,
    label: String?,
    highlighted: Boolean,
    contentDescription: String? = label,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val color = if (isDestructive) StatusRed else if (highlighted) AccentChampagne else Color.White
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isDestructive) StatusRed.copy(alpha = 0.14f) else if (highlighted) AccentChampagne.copy(alpha = 0.20f) else SurfaceElevated,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .border(
                1.dp,
                if (isDestructive || highlighted) color.copy(alpha = 0.65f) else GlassBorder,
                RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp)
            )
            if (label != null) {
                Text(
                    text = label,
                    color = color,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
