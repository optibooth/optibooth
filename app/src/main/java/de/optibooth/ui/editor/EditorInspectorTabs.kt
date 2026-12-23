package de.optibooth.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import de.optibooth.render.CollageTemplates
import de.optibooth.render.frame.FrameStore
import de.optibooth.ui.SurfaceElevated
import de.optibooth.R
import de.optibooth.render.frame.FrameOption
import de.optibooth.ui.CollageEditorAction
import de.optibooth.ui.CollageEditorUiState
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.PhotoQuality
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AdaptiveTileGrid
import de.optibooth.ui.FRAME_TILE_MIN_WIDTH
import de.optibooth.ui.FramePreviewTile
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.TemplatePicker

/*
 * Inspector tab bodies. Each emits its rows straight into the inspector's scrolling Column,
 * so spacing stays owned by the panel.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutTabContent(
    state: CollageEditorUiState,
    isCompact: Boolean,
    chipColors: SelectableChipColors,
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?
) {
    SettingsSubLabel(stringResource(R.string.common_template))
    TemplatePicker(
        selected = state.config.mode,
        frameText = state.config.frameText,
        onLoadPreview = onLoadTemplatePreview,
        onSelect = { onAction(CollageEditorAction.ChangeMode(it)) },
        mosaicGrid = state.config.mosaicGrid,
        onMosaicGridChange = { n -> onAction(CollageEditorAction.UpdateConfig { it.copy(mosaicGrid = n) }) }
    )

    if (isCompact) {
        // The compact toolbar has no room for these quick actions.
        val filled = state.slots.count { it.file != null }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (filled < state.slots.size) {
                OutlinedButton(
                    onClick = { onAction(CollageEditorAction.AutoFillFromGallery) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.editor_auto_fill), color = AccentChampagne, fontSize = 12.sp)
                }
            }
            if (filled >= 2) {
                OutlinedButton(
                    onClick = { onAction(CollageEditorAction.ShuffleSlots) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.common_shuffle), color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }

    ImportFrameButton(onPickCustomOverlay)

    HorizontalDivider(color = GlassBorder)
    SettingsSubLabel(stringResource(R.string.editor_export_quality))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PhotoQuality.entries.forEach { q ->
            FilterChip(
                selected = state.config.quality == q,
                onClick = { onAction(CollageEditorAction.UpdateConfig { it.copy(quality = q) }) },
                label = { Text(stringResource(q.labelRes)) },
                colors = chipColors
            )
        }
    }

    SettingsSubLabel(stringResource(R.string.editor_file_format))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutputFormat.entries.forEach { fmt ->
            FilterChip(
                selected = state.config.outputFormat == fmt,
                onClick = { onAction(CollageEditorAction.UpdateConfig { it.copy(outputFormat = fmt) }) },
                label = { Text(stringResource(fmt.labelRes)) },
                colors = chipColors
            )
        }
    }
}

@Composable
internal fun FrameTabContent(
    state: CollageEditorUiState,
    availableFrames: List<FrameOption>,
    textFieldColors: TextFieldColors,
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?
) {
    val mode = state.config.mode
    val multiPhoto = state.slots.size > 1
    // shape mosaics never carry frames (tiles too small), whatever the switch says
    if (CollageTemplates.framesApply(mode, framesOnCollages = true) && state.slots.isNotEmpty()) {
        val selected = state.selectedSlotIndex?.takeIf { it in state.slots.indices }
        var applyToAll by rememberSaveable { mutableStateOf(false) }
        // tapping a photo on the stage targets that photo again
        LaunchedEffect(selected) { if (selected != null) applyToAll = false }
        val targetAll = multiPhoto && (applyToAll || selected == null)
        val targetIndex = if (multiPhoto) selected else 0
        val currentFrame = if (targetAll) {
            state.slots.map { it.frameId }.distinct().singleOrNull()
        } else {
            targetIndex?.let { state.slots[it].frameId }
        }

        SettingsSubLabel(stringResource(R.string.editor_frame_overlay))
        if (multiPhoto) {
            FrameTargetSelector(
                selectedIndex = selected,
                targetAll = targetAll,
                onTargetSlot = {
                    applyToAll = false
                    if (selected == null) onAction(CollageEditorAction.SelectSlot(0))
                },
                onTargetAll = { applyToAll = true }
            )
        }
        // the random pick belongs to the capture; an edited collage has fixed frames
        val frames = availableFrames.filter { it.id != FrameStore.RANDOM_FRAME_ID }
        AdaptiveTileGrid(items = frames, minTileWidth = FRAME_TILE_MIN_WIDTH) { frame, tileModifier ->
            FramePreviewTile(
                frame = frame,
                selected = currentFrame == frame.id,
                frameText = state.config.frameText,
                onLoadPreview = onLoadFramePreview,
                onClick = {
                    onAction(CollageEditorAction.SetSlotFrame(if (targetAll) null else targetIndex, frame.id))
                },
                modifier = tileModifier
            )
        }

        ImportFrameButton(onPickCustomOverlay)

        HorizontalDivider(color = GlassBorder)
        if (multiPhoto) {
            SettingsSwitchRow(
                title = stringResource(R.string.editor_frames_on_collages),
                subtitle = stringResource(R.string.editor_frames_on_collages_desc),
                checked = state.config.framesOnCollages,
                onCheckedChange = { v ->
                    onAction(CollageEditorAction.UpdateConfig { it.copy(framesOnCollages = v) })
                }
            )
        }
    }
    SettingsSwitchRow(
        title = stringResource(R.string.common_show_footer_text),
        subtitle = stringResource(R.string.editor_show_footer_desc),
        checked = state.config.showFooter,
        onCheckedChange = { v ->
            onAction(CollageEditorAction.UpdateConfig { it.copy(showFooter = v) })
        }
    )
    OutlinedTextField(
        value = state.config.frameText,
        onValueChange = { txt ->
            onAction(CollageEditorAction.UpdateConfig { it.copy(frameText = txt.take(50)) })
        },
        label = { Text(stringResource(R.string.editor_frame_text)) },
        singleLine = true,
        colors = textFieldColors,
        modifier = Modifier.fillMaxWidth()
    )
}

/** Who gets the next frame pick: the selected photo or every photo of the collage. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FrameTargetSelector(
    selectedIndex: Int?,
    targetAll: Boolean,
    onTargetSlot: () -> Unit,
    onTargetAll: () -> Unit
) {
    val colors = SegmentedButtonDefaults.colors(
        activeContainerColor = AccentChampagne,
        activeContentColor = Color.Black,
        inactiveContainerColor = SurfaceElevated,
        inactiveContentColor = Color.White
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
        SegmentedButton(
            selected = !targetAll,
            onClick = onTargetSlot,
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = colors,
            icon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp)) }
        ) {
            Text(
                text = stringResource(R.string.editor_frame_target_slot, (selectedIndex ?: 0) + 1),
                maxLines = 1
            )
        }
        SegmentedButton(
            selected = targetAll,
            onClick = onTargetAll,
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = colors,
            icon = { Icon(Icons.Rounded.Collections, contentDescription = null, modifier = Modifier.size(16.dp)) }
        ) {
            Text(stringResource(R.string.editor_frame_target_all), maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookFxTabContent(
    state: CollageEditorUiState,
    chipColors: SelectableChipColors,
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit
) {
    SettingsSubLabel(stringResource(R.string.editor_look_filter))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PhotoLook.entries.forEach { look ->
            FilterChip(
                selected = state.config.photoLook == look,
                onClick = {
                    onAction(CollageEditorAction.UpdateConfig { it.copy(photoLook = look) })
                },
                label = { Text(stringResource(look.labelRes)) },
                colors = chipColors
            )
        }
    }

    ImportFrameButton(onPickCustomOverlay)

    HorizontalDivider(color = GlassBorder)
    SettingsSwitchRow(
        title = stringResource(R.string.common_smart_crop),
        subtitle = stringResource(R.string.editor_smart_crop_desc),
        checked = state.config.smartCropEnabled,
        onCheckedChange = { v ->
            onAction(CollageEditorAction.UpdateConfig { it.copy(smartCropEnabled = v) })
        }
    )
}

@Composable
private fun ImportFrameButton(onPickCustomOverlay: () -> Unit) {
    OutlinedButton(onClick = onPickCustomOverlay) {
        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(stringResource(R.string.editor_import_frame), color = AccentChampagne)
    }
}
