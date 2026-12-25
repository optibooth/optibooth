package de.optibooth.ui.settings

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import de.optibooth.R
import de.optibooth.settings.INTER_SHOT_RANGE_SEC
import de.optibooth.settings.MaxFileSizePreset
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.OutputFormat
import de.optibooth.settings.PhotoQuality
import androidx.compose.material.icons.Icons
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.TimeStepperSlider
import de.optibooth.ui.components.icon
import de.optibooth.ui.joinSummary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaptureSettingsTab(
    settings: OptiboothSettings,
    /** The camera takes many photos a second. */
    canBurst: Boolean,
    chipColors: SelectableChipColors,
    onUpdate: (SettingsTransform) -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.Timer, title = stringResource(R.string.settings_capture_section_timing)) {
        TimeStepperSlider(
            label = stringResource(R.string.settings_capture_countdown),
            value = settings.countdownSec.coerceIn(1, 10),
            range = 1..10,
            onValueChange = { onUpdate { s -> s.copy(countdownSec = it) } }
        )
        Spacer(modifier = Modifier.height(8.dp))
        TimeStepperSlider(
            label = stringResource(R.string.settings_capture_review),
            value = settings.reviewSec.coerceIn(2, 30),
            range = 2..30,
            onValueChange = { onUpdate { s -> s.copy(reviewSec = it) } }
        )
        Spacer(modifier = Modifier.height(8.dp))
        TimeStepperSlider(
            label = stringResource(R.string.settings_capture_inter_shot),
            value = settings.interShotSec.coerceIn(INTER_SHOT_RANGE_SEC),
            range = INTER_SHOT_RANGE_SEC,
            onValueChange = { onUpdate { s -> s.copy(interShotSec = it) } }
        )
    }

    SettingsSectionCard(icon = Icons.Rounded.HighQuality, title = stringResource(R.string.settings_camera_photo_quality)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PhotoQuality.entries.forEach { qual ->
                FilterChip(
                    selected = settings.photoQuality == qual,
                    onClick = { onUpdate { s -> s.copy(photoQuality = qual) } },
                    label = { Text(stringResource(qual.labelRes)) },
                    colors = chipColors
                )
            }
        }
    }

    SettingsSectionCard(
        icon = Icons.Rounded.Compress,
        title = stringResource(R.string.settings_camera_file_format),
        summary = joinSummary(stringResource(settings.outputFormat.labelRes), stringResource(settings.maxFileSizePreset.labelRes))
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutputFormat.entries.forEach { fmt ->
                FilterChip(
                    selected = settings.outputFormat == fmt,
                    onClick = { onUpdate { s -> s.copy(outputFormat = fmt) } },
                    label = { Text(stringResource(fmt.labelRes)) },
                    colors = chipColors
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MaxFileSizePreset.entries.forEach { preset ->
                FilterChip(
                    selected = settings.maxFileSizePreset == preset,
                    onClick = { onUpdate { s -> s.copy(maxFileSizePreset = preset) } },
                    label = { Text(stringResource(preset.labelRes)) },
                    colors = chipColors
                )
            }
        }
    }

    SettingsSectionCard(icon = Icons.Rounded.Tune, title = stringResource(R.string.settings_capture_section_trigger)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_af),
            subtitle = stringResource(R.string.settings_capture_af_hint),
            checked = settings.afBeforeShutter,
            onCheckedChange = { onUpdate { s -> s.copy(afBeforeShutter = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        if (canBurst) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_capture_burst),
                subtitle = stringResource(R.string.settings_capture_burst_hint),
                checked = settings.burstBoomerang,
                onCheckedChange = { onUpdate { s -> s.copy(burstBoomerang = it) } }
            )
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        }
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_sound),
            subtitle = stringResource(R.string.settings_capture_sound_hint),
            checked = settings.soundEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(soundEnabled = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_remote),
            subtitle = stringResource(R.string.settings_capture_remote_hint),
            checked = settings.remoteShutterKeysEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(remoteShutterKeysEnabled = it) } }
        )
    }
}
