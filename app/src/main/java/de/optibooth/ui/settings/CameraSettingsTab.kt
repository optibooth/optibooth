package de.optibooth.ui.settings

import de.optibooth.ui.components.CameraHealthNotice
import de.optibooth.ui.components.FocusProblemNotice
import de.optibooth.camera.FocusProblem
import kotlinx.collections.immutable.ImmutableSet
import androidx.annotation.OptIn
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Troubleshoot
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState
import de.optibooth.settings.LiveViewQuality
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.CameraPickerState
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.components.icon
import de.optibooth.ui.text
import kotlin.math.min

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CameraSettingsTab(
    settings: OptiboothSettings,
    cameraPicker: CameraPickerState,
    onSelectCamera: (String) -> Unit,
    ptpDiagnosticsText: String?,
    /** False while the camera is still being read. */
    canShareDiagnostics: Boolean,
    exposure: ExposureState?,
    focusProblems: ImmutableSet<FocusProblem>,
    health: CameraHealth,
    onSetExposure: (ExposureParam, Long) -> Unit,
    chipColors: SelectableChipColors,
    onUpdate: (SettingsTransform) -> Unit,
    onForceReconnect: () -> Unit,
    onOpenPtpDiagnostics: () -> Unit,
    onClosePtpDiagnostics: () -> Unit,
    onShareDiagnostics: () -> Unit,
    onOpenSupportedDevices: () -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.CameraAlt, title = stringResource(R.string.common_camera)) {
        SettingsSubLabel(stringResource(R.string.common_connected_cameras))
        if (cameraPicker.selectable.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_camera_none_connected),
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                cameraPicker.selectable.forEach { option ->
                    val provider = option.info
                    val isConnected = option.connected
                    FilterChip(
                        selected = option.active,
                        onClick = { onSelectCamera(provider.id) },
                        leadingIcon = { Icon(provider.kind.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = {
                            Text(
                                if (isConnected) provider.displayName
                                else stringResource(R.string.common_provider_disconnected, provider.displayName)
                            )
                        },
                        colors = chipColors
                    )
                }
            }
        }
        if (health != CameraHealth.UNKNOWN) {
            Spacer(modifier = Modifier.height(8.dp))
            CameraHealthNotice(health)
        }
        if (focusProblems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            FocusProblemNotice(focusProblems)
        }
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onForceReconnect,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_camera_reconnect), color = Color.White)
            }
            OutlinedButton(
                onClick = onOpenSupportedDevices,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Devices, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.common_supported_devices), color = AccentChampagne)
            }
        }
    }

    ExposureSection(exposure = exposure, chipColors = chipColors, onSet = onSetExposure)

    SettingsSectionCard(
        icon = Icons.Rounded.Troubleshoot,
        title = stringResource(R.string.settings_camera_section_live),
        summary = stringResource(settings.liveViewQuality.labelRes)
    ) {
        SettingsSubLabel(stringResource(R.string.settings_camera_live_quality))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LiveViewQuality.entries.forEach { lvq ->
                FilterChip(
                    selected = settings.liveViewQuality == lvq,
                    onClick = { onUpdate { s -> s.copy(liveViewQuality = lvq) } },
                    label = { Text(stringResource(lvq.labelRes)) },
                    colors = chipColors
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (ptpDiagnosticsText == null) onOpenPtpDiagnostics() else onClosePtpDiagnostics()
            },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(
                    if (ptpDiagnosticsText == null) R.string.settings_camera_diagnostics_open else R.string.settings_camera_diagnostics_close
                ),
                color = AccentChampagne
            )
        }
        if (ptpDiagnosticsText != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.settings_camera_diagnostics_live),
                            color = AccentChampagne,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onShareDiagnostics,
                            enabled = canShareDiagnostics,
                            colors = IconButtonDefaults.iconButtonColors(contentColor = AccentChampagne)
                        ) {
                            Icon(Icons.Rounded.IosShare, contentDescription = stringResource(R.string.cd_diagnostics_share), modifier = Modifier.size(20.dp))
                        }
                    }
                    Text(
                        text = ptpDiagnosticsText,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}
