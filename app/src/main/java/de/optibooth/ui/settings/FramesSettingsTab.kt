package de.optibooth.ui.settings

import de.optibooth.ui.TextSecondary
import de.optibooth.render.frame.FrameStore
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.EventTexts
import de.optibooth.settings.Occasion
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.components.rememberSamplePhoto
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AdaptiveTileGrid
import de.optibooth.ui.FRAME_TILE_MIN_WIDTH
import de.optibooth.ui.FramePreviewTile
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.StatusRed
import de.optibooth.ui.components.ConfirmDeleteDialog
import de.optibooth.ui.components.icon
import de.optibooth.ui.text
import kotlinx.coroutines.flow.filter

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FramesSettingsTab(
    settings: OptiboothSettings,
    availableFrames: List<FrameOption>,
    chipColors: SelectableChipColors,
    textFieldColors: TextFieldColors,
    onUpdate: (SettingsTransform) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onDeleteCustomOverlay: (String) -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onAdjustFrame: (String) -> Unit
) {
    var pendingFrameDelete by remember { mutableStateOf<String?>(null) }
    pendingFrameDelete?.let { frameId ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.settings_frames_delete_title),
            onConfirm = {
                pendingFrameDelete = null
                onDeleteCustomOverlay(frameId)
            },
            onDismiss = { pendingFrameDelete = null }
        )
    }
    SettingsSectionCard(icon = Icons.Rounded.FilterFrames, title = stringResource(R.string.settings_frames_section_overlay)) {
        // The frames of the event at hand; those of other events are one tap away.
        var shown by remember(settings.occasion) { mutableStateOf(settings.occasion) }
        val events = EventTexts.of(LocalConfiguration.current.locales[0])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(settings.occasion) + Occasion.entries).distinct().forEach { occasion ->
                FilterChip(selected = shown == occasion, onClick = { shown = occasion }, label = { Text(events.of(occasion).name) }, colors = chipColors)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        val choices = availableFrames.filter { it.suits(shown) || it.id == settings.selectedFrameId }
        val sample = rememberSamplePhoto()
        AdaptiveTileGrid(items = choices, minTileWidth = FRAME_TILE_MIN_WIDTH) { frame, tileModifier ->
            FramePreviewTile(
                frame = frame,
                selected = settings.selectedFrameId == frame.id,
                frameText = settings.frameText,
                onLoadPreview = onLoadFramePreview,
                onClick = { onUpdate { s -> s.copy(selectedFrameId = frame.id) } },
                modifier = tileModifier,
                backdrop = sample?.takeIf { frame.isFrame }?.let { { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
            )
        }
        // What "random" picks from; nothing marked = every frame that suits the event.
        val userFrames = availableFrames.filter { it.isFrame && (it.suits(shown) || it.id in settings.collageFramePool) }
        if (settings.selectedFrameId == FrameStore.RANDOM_FRAME_ID && userFrames.size >= 2) {
            Spacer(modifier = Modifier.height(12.dp))
            SettingsSubLabel(stringResource(R.string.settings_frames_mix_label))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                userFrames.forEach { frame ->
                    val inPool = frame.id in settings.collageFramePool
                    FilterChip(
                        selected = inPool,
                        onClick = {
                            onUpdate { s ->
                                val pool = s.collageFramePool
                                s.copy(collageFramePool = if (frame.id in pool) pool - frame.id else pool + frame.id)
                            }
                        },
                        label = { Text(frame.label) },
                        colors = chipColors
                    )
                }
            }
            val activeInPool = availableFrames.count { it.id in settings.collageFramePool }
            Text(
                text = if (activeInPool > 0) {
                    pluralStringResource(R.plurals.settings_frames_mix_count, activeInPool, activeInPool)
                } else {
                    stringResource(R.string.settings_frames_mix_event)
                },
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onPickCustomOverlay) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_frames_import), color = AccentChampagne)
            }
            if (settings.selectedFrameId.startsWith("custom_")) {
                OutlinedButton(onClick = { onAdjustFrame(settings.selectedFrameId) }) {
                    Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_frames_adjust), color = AccentChampagne)
                }
                OutlinedButton(onClick = { pendingFrameDelete = settings.selectedFrameId }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.cd_settings_frame_remove), tint = StatusRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.settings_frames_remove), color = StatusRed)
                }
            }
        }
        // always editable: attract mode shows the text even if no frame or collage does
        Spacer(modifier = Modifier.height(10.dp))
        EventTextField(settings, textFieldColors, onUpdate)
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_frames_on_collages),
            subtitle = stringResource(R.string.settings_frames_on_collages_hint),
            checked = settings.framesOnCollages,
            onCheckedChange = { onUpdate { s -> s.copy(framesOnCollages = it) } }
        )
    }

    SettingsSectionCard(icon = Icons.Rounded.AutoAwesomeMosaic, title = stringResource(R.string.settings_frames_section_collage)) {
        SettingsSwitchRow(
            title = stringResource(R.string.common_show_footer_text),
            subtitle = stringResource(R.string.settings_frames_show_text_hint),
            checked = settings.collageShowFooter,
            onCheckedChange = { onUpdate { s -> s.copy(collageShowFooter = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.common_smart_crop),
            subtitle = stringResource(R.string.settings_frames_smart_crop_hint),
            checked = settings.smartCropEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(smartCropEnabled = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_immersive),
            subtitle = stringResource(R.string.settings_capture_immersive_hint),
            checked = settings.immersiveCollage,
            onCheckedChange = { onUpdate { s -> s.copy(immersiveCollage = it) } }
        )
    }
}

/** Title of the event for frames, collages and the slideshow. */
@Composable
internal fun EventTextField(settings: OptiboothSettings, colors: TextFieldColors, onUpdate: (SettingsTransform) -> Unit) {
    OutlinedTextField(
        value = settings.frameText,
        onValueChange = { onUpdate { s -> s.copy(frameText = it.take(50)) } },
        label = { Text(stringResource(R.string.settings_frames_text_label)) },
        singleLine = true,
        colors = colors,
        modifier = Modifier.fillMaxWidth()
    )
}
