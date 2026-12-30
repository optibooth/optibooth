package de.optibooth.ui.settings

import androidx.compose.material3.Text
import de.optibooth.ui.TextSecondary
import androidx.compose.ui.unit.sp
import de.optibooth.ui.OptionDropdownRow
import de.optibooth.ui.OptionSegments
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.optibooth.R
import de.optibooth.settings.COLLAGE_REVIEW_RANGE_SEC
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

@Composable
internal fun CaptureSettingsTab(
    settings: OptiboothSettings,
    /** The camera takes many photos a second. */
    canBurst: Boolean,
    /** What the connected camera offers, see [de.optibooth.ui.photoQualities]. */
    photoQualities: List<PhotoQuality>,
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
            label = stringResource(R.string.settings_capture_collage_review),
            value = settings.collageReviewSec.coerceIn(COLLAGE_REVIEW_RANGE_SEC),
            range = COLLAGE_REVIEW_RANGE_SEC,
            zeroLabel = stringResource(R.string.common_off),
            onValueChange = { onUpdate { s -> s.copy(collageReviewSec = it) } }
        )
        Text(stringResource(R.string.settings_capture_collage_review_hint), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        Spacer(modifier = Modifier.height(8.dp))
        TimeStepperSlider(
            label = stringResource(R.string.settings_capture_inter_shot),
            value = settings.interShotSec.coerceIn(INTER_SHOT_RANGE_SEC),
            range = INTER_SHOT_RANGE_SEC,
            onValueChange = { onUpdate { s -> s.copy(interShotSec = it) } }
        )
    }

    SettingsSectionCard(icon = Icons.Rounded.HighQuality, title = stringResource(R.string.settings_camera_photo_quality)) {
        val quality = settings.photoQuality.takeIf { it in photoQualities } ?: PhotoQuality.MEDIUM
        OptionSegments(
            options = photoQualities,
            selected = quality,
            optionLabel = { stringResource(it.labelRes) },
            onSelect = { onUpdate { s -> s.copy(photoQuality = it) } }
        )
        Text(
            text = stringResource(
                when (quality) {
                    PhotoQuality.LOW -> R.string.quality_hint_low
                    PhotoQuality.MEDIUM -> R.string.quality_hint_medium
                    PhotoQuality.FULL -> R.string.quality_hint_full
                }
            ),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 4.dp, top = 6.dp)
        )
    }

    SettingsSectionCard(
        icon = Icons.Rounded.Compress,
        title = stringResource(R.string.settings_camera_file_format),
        summary = joinSummary(stringResource(settings.outputFormat.labelRes), stringResource(settings.maxFileSizePreset.labelRes))
    ) {
        OptionSegments(
            options = OutputFormat.entries,
            selected = settings.outputFormat,
            optionLabel = { stringResource(it.labelRes) },
            onSelect = { onUpdate { s -> s.copy(outputFormat = it) } }
        )
        Spacer(modifier = Modifier.height(6.dp))
        OptionDropdownRow(
            title = stringResource(R.string.settings_camera_max_size),
            options = MaxFileSizePreset.entries,
            selected = settings.maxFileSizePreset,
            optionLabel = { stringResource(it.labelRes) },
            onSelect = { onUpdate { s -> s.copy(maxFileSizePreset = it) } }
        )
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
