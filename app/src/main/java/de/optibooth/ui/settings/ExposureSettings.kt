package de.optibooth.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.ExposureControl
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.TextSecondary

/**
 * Exposure controls of the active camera: everything the body lets us change, as option chips;
 * values fixed by the camera (mode dial, auto modes) are shown with a lock.
 */
@Composable
internal fun ExposureSection(
    exposure: ExposureState?,
    chipColors: SelectableChipColors,
    onSet: (ExposureParam, Long) -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.Exposure, title = stringResource(R.string.settings_exposure_section)) {
        if (exposure == null) {
            Text(
                stringResource(R.string.settings_exposure_unavailable),
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            return@SettingsSectionCard
        }
        exposure.controls.forEachIndexed { idx, control ->
            ExposureRow(control, chipColors) { onSet(control.param, it) }
            if (idx < exposure.controls.lastIndex) HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        }
    }
}

@Composable
private fun exposureLabel(control: ExposureControl, value: Long = control.current): String =
    control.nameRes(value)?.let { stringResource(it) } ?: control.label(value)

@Composable
private fun ExposureRow(control: ExposureControl, chipColors: SelectableChipColors, onSelect: (Long) -> Unit) {
    val title = stringResource(
        when (control.param) {
            ExposureParam.MODE -> R.string.exposure_mode
            ExposureParam.APERTURE -> R.string.exposure_aperture
            ExposureParam.SHUTTER -> R.string.exposure_shutter
            ExposureParam.ISO -> R.string.exposure_iso
            ExposureParam.EV -> R.string.exposure_ev
            ExposureParam.WHITE_BALANCE -> R.string.exposure_wb
            ExposureParam.FLASH -> R.string.exposure_flash
        }
    )
    val lockedHint = stringResource(R.string.settings_exposure_locked)
    val currentLabel = exposureLabel(control)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (!control.writable) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                currentLabel,
                color = AccentChampagne,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { if (!control.writable) contentDescription = "$title: $currentLabel, $lockedHint" }
            )
        }
        if (!control.writable) {
            Text(lockedHint, color = TextSecondary, fontSize = 12.sp)
            return@Column
        }
        val listState = rememberLazyListState()
        val selectedIndex = control.options.indexOf(control.current)
        LaunchedEffect(control.param, selectedIndex) {
            if (selectedIndex >= 0) listState.animateScrollToItem((selectedIndex - 2).coerceAtLeast(0))
        }
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        ) {
            itemsIndexed(control.options, key = { _, v -> v }) { _, value ->
                FilterChip(
                    selected = value == control.current,
                    onClick = { if (value != control.current) onSelect(value) },
                    label = { Text(exposureLabel(control, value)) },
                    colors = chipColors
                )
            }
        }
    }
}
