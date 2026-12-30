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
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.Role
import de.optibooth.R
import de.optibooth.render.frame.randomPool
import de.optibooth.ui.OptionSegments
import de.optibooth.ui.components.FrameColorChoice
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
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.StatusRed
import de.optibooth.ui.components.ConfirmDeleteDialog
import de.optibooth.ui.components.icon
import de.optibooth.ui.text
import kotlinx.coroutines.flow.filter

private enum class FrameMode(@param:StringRes val label: Int) {
    NONE(R.string.frame_none), ONE(R.string.settings_frames_one), RANDOM(R.string.common_random);

    companion object {
        fun of(frameId: String): FrameMode = when (frameId) {
            "none", "" -> NONE
            FrameStore.RANDOM_FRAME_ID -> RANDOM
            else -> ONE
        }
    }
}

/** What "random" picks from; stored empty when it is just what suits the event, so that it follows the event. */
internal object FrameMix {
    /** The last frame stays: a mix of none would mean all. */
    fun toggled(mix: Set<String>, id: String, ofEvent: Set<String>): Set<String> {
        val next = if (id in mix) (mix - id).ifEmpty { mix } else mix + id
        return if (next == ofEvent) emptySet() else next
    }
}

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
        val mode = FrameMode.of(settings.selectedFrameId)
        // Back from "none" or "random" to the frame that was there.
        var lastFrame by remember { mutableStateOf<String?>(null) }
        if (mode == FrameMode.ONE) lastFrame = settings.selectedFrameId
        val ofEvent = availableFrames.filter { it.isFrame && it.suits(settings.occasion) }
        OptionSegments(
            options = FrameMode.entries,
            selected = mode,
            optionLabel = { stringResource(it.label) },
            onSelect = { chosen ->
                val id = when (chosen) {
                    FrameMode.NONE -> "none"
                    FrameMode.ONE -> availableFrames.firstOrNull { it.id == lastFrame }?.id ?: ofEvent.firstOrNull()?.id
                    FrameMode.RANDOM -> FrameStore.RANDOM_FRAME_ID
                }
                if (id != null) onUpdate { s -> s.copy(selectedFrameId = id) }
            }
        )
        if (mode != FrameMode.NONE) {
            Spacer(modifier = Modifier.height(10.dp))
            FrameColorChoice(
                settings.selectedFrameId, availableFrames, settings.frameColor, { onUpdate { s -> s.copy(frameColor = it) } }, Modifier.horizontalScroll(rememberScrollState())
            )
            Spacer(modifier = Modifier.height(10.dp))
            // The frames of the event at hand; those of other events are one tap away.
            var shown by remember(settings.occasion) { mutableStateOf(settings.occasion) }
            val events = EventTexts.of(LocalConfiguration.current.locales[0])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(settings.occasion) + Occasion.entries).distinct().forEach { occasion ->
                    FilterChip(selected = shown == occasion, onClick = { shown = occasion }, label = { Text(events.of(occasion).name) }, colors = chipColors)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            val mix = availableFrames.randomPool(settings.collageFramePool, settings.occasion).mapTo(linkedSetOf()) { it.id }
            val chosen = if (mode == FrameMode.RANDOM) mix else setOf(settings.selectedFrameId)
            val sample = rememberSamplePhoto()
            AdaptiveTileGrid(items = availableFrames.filter { it.isFrame && (it.suits(shown) || it.id in chosen) }, minTileWidth = FRAME_TILE_MIN_WIDTH) { frame, tileModifier ->
                FramePreviewTile(
                    frame = frame,
                    selected = frame.id in chosen,
                    color = settings.frameColor,
                    role = if (mode == FrameMode.RANDOM) Role.Checkbox else Role.RadioButton,
                    frameText = settings.frameText,
                    onLoadPreview = onLoadFramePreview,
                    onClick = {
                        onUpdate { s ->
                            if (mode == FrameMode.RANDOM) s.copy(collageFramePool = FrameMix.toggled(mix, frame.id, ofEvent.map { it.id }.toSet()))
                            else s.copy(selectedFrameId = frame.id)
                        }
                    },
                    modifier = tileModifier,
                    backdrop = sample?.let { { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
                )
            }
            if (mode == FrameMode.RANDOM) {
                Text(
                    text = if (settings.collageFramePool.isEmpty()) stringResource(R.string.settings_frames_mix_event) else pluralStringResource(R.plurals.settings_frames_mix_count, mix.size, mix.size),
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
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
            enabled = mode != FrameMode.NONE,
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
