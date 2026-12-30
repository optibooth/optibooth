package de.optibooth.ui.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import de.optibooth.ui.components.rememberSamplePhoto
import androidx.compose.foundation.selection.selectableGroup
import de.optibooth.ui.components.LookSample
import de.optibooth.ui.PreviewTile
import de.optibooth.ui.OptionSegments
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.settings.CollageColor
import de.optibooth.ui.components.FrameColorChoice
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
import de.optibooth.ui.components.TemplateLoader

/*
 * Inspector tab bodies. Each emits its rows straight into the inspector's scrolling Column,
 * so spacing stays owned by the panel.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutTabContent(
    state: CollageEditorUiState,
    isCompact: Boolean,
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onLoadTemplatePreview: TemplateLoader
) {
    SettingsSubLabel(stringResource(R.string.common_template))
    TemplatePicker(
        selected = state.config.mode,
        look = state.config.look,
        frameText = if (state.config.showFooter) state.config.frameText else "",
        onLoadPreview = onLoadTemplatePreview,
        onSelect = { onAction(CollageEditorAction.ChangeMode(it)) },
        onSelectLook = { look -> onAction(CollageEditorAction.UpdateConfig { it.copy(look = look) }) }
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
    OptionSegments(
        options = PhotoQuality.entries,
        selected = state.config.quality,
        optionLabel = { stringResource(it.labelRes) },
        onSelect = { q -> onAction(CollageEditorAction.UpdateConfig { it.copy(quality = q) }) }
    )

    SettingsSubLabel(stringResource(R.string.editor_file_format))
    OptionSegments(
        options = OutputFormat.entries,
        selected = state.config.outputFormat,
        optionLabel = { stringResource(it.labelRes) },
        onSelect = { fmt -> onAction(CollageEditorAction.UpdateConfig { it.copy(outputFormat = fmt) }) }
    )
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
    // photos in a motif never carry frames, whatever the switch says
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
        val plainFrame = currentFrame?.let(FrameDesigns::plain)
        // the random pick belongs to the capture; an edited collage has fixed frames
        val frames = availableFrames.filter { it.id != FrameStore.RANDOM_FRAME_ID && (it.suits(state.config.look.occasion) || it.id == plainFrame) }
        val color = currentFrame?.let(FrameDesigns::colorOf)
        fun setFrame(id: String, worn: CollageColor?) =
            onAction(CollageEditorAction.SetSlotFrame(if (targetAll) null else targetIndex, FrameDesigns.wear(id, worn)))
        FrameColorChoice(plainFrame.orEmpty(), availableFrames, color, { plainFrame?.let { id -> setFrame(id, it) } }, Modifier.horizontalScroll(rememberScrollState()))
        val sample = rememberSamplePhoto()
        AdaptiveTileGrid(items = frames, minTileWidth = FRAME_TILE_MIN_WIDTH) { frame, tileModifier ->
            FramePreviewTile(
                frame = frame,
                selected = plainFrame == frame.id,
                color = color,
                frameText = state.config.frameText,
                onLoadPreview = onLoadFramePreview,
                onClick = { setFrame(frame.id, color) },
                modifier = tileModifier,
                backdrop = sample?.takeIf { frame.isFrame }?.let { { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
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
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit
) {
    SettingsSubLabel(stringResource(R.string.editor_look_filter))
    AdaptiveTileGrid(items = PhotoLook.entries, minTileWidth = FRAME_TILE_MIN_WIDTH, modifier = Modifier.selectableGroup()) { look, tileModifier ->
        PreviewTile(
            label = stringResource(look.labelRes),
            selected = state.config.photoLook == look,
            onClick = { onAction(CollageEditorAction.UpdateConfig { it.copy(photoLook = look) }) },
            modifier = tileModifier
        ) { LookSample(look) }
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
