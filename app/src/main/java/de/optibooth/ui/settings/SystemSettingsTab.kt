package de.optibooth.ui.settings

import android.os.Build
import de.optibooth.ui.components.RevealedContent
import de.optibooth.ui.components.ConfirmDeleteDialog
import de.optibooth.ui.OptionDropdownRow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.OptiboothSettings
import androidx.compose.material.icons.Icons
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SystemStatus
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.TimeStepperSlider
import de.optibooth.ui.components.NewAdminPinDialog
import de.optibooth.ui.components.icon
import de.optibooth.ui.text
import kotlin.math.min

/** The device itself: who may operate it, power, storage, health and app info. */
@Composable
internal fun SystemSettingsTab(
    settings: OptiboothSettings,
    systemStatus: SystemStatus?,
    savedCount: Int,
    storageUsageBytes: Long?,
    photosBusy: Boolean,
    onUpdate: (SettingsTransform) -> Unit,
    onSetAdminPin: (String?) -> Unit,
    onDeleteAllPhotos: () -> Unit,
    onAction: (OptiboothAction) -> Unit
) {
    AccessSection(settings, onUpdate, onSetAdminPin)
    SystemStatusSection(status = systemStatus, savedCount = savedCount, onAction = onAction)
    StorageSection(settings, savedCount, storageUsageBytes, photosBusy, onUpdate, onDeleteAllPhotos, onRestorePhotos = { onAction(OptiboothAction.RestorePhotos) })
    PowerSavingSection(settings, onUpdate)
    HelpSection(onAction = onAction)
    AboutSection(onAction = onAction)
}

/** Keeps guests in the app (kiosk) and out of the settings (PIN). */
@Composable
private fun AccessSection(
    settings: OptiboothSettings,
    onUpdate: (SettingsTransform) -> Unit,
    onSetAdminPin: (String?) -> Unit
) {
    var showPinDialog by remember { mutableStateOf(false) }
    var confirmPinRemoval by remember { mutableStateOf(false) }
    SettingsSectionCard(icon = Icons.Rounded.Lock, title = stringResource(R.string.settings_system_section_access)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_capture_admin_pin), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    stringResource(
                        if (settings.adminPinHash != null) R.string.settings_capture_pin_protected else R.string.settings_capture_pin_open
                    ),
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
            if (settings.adminPinHash != null) {
                IconButton(onClick = { confirmPinRemoval = true }) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = stringResource(R.string.cd_settings_pin_remove), tint = Color.White)
                }
            }
            OutlinedButton(onClick = { showPinDialog = true }) {
                Icon(Icons.Rounded.Password, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    stringResource(
                        if (settings.adminPinHash != null) R.string.settings_capture_pin_change else R.string.settings_capture_pin_set
                    ),
                    color = AccentChampagne
                )
            }
        }
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_kiosk),
            subtitle = stringResource(R.string.settings_capture_kiosk_hint),
            checked = settings.kioskModeEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(kioskModeEnabled = it) } }
        )
    }
    if (showPinDialog) {
        NewAdminPinDialog(
            onSave = { pin ->
                showPinDialog = false
                onSetAdminPin(pin)
            },
            onDismiss = { showPinDialog = false }
        )
    }
    if (confirmPinRemoval) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.settings_capture_pin_remove_title),
            text = stringResource(R.string.settings_capture_pin_remove_hint),
            confirmLabel = stringResource(R.string.settings_frames_remove),
            icon = Icons.Rounded.LockOpen,
            onConfirm = {
                confirmPinRemoval = false
                onSetAdminPin(null)
            },
            onDismiss = { confirmPinRemoval = false }
        )
    }
}

@Composable
private fun PowerSavingSection(settings: OptiboothSettings, onUpdate: (SettingsTransform) -> Unit) {
    SettingsSectionCard(
        icon = Icons.Rounded.Bedtime,
        title = stringResource(R.string.settings_capture_section_power),
        summary = if (settings.powerSavingEnabled) idleLabel(settings.powerSavingIdleSec) else stringResource(R.string.common_off)
    ) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_capture_blackout),
            subtitle = stringResource(R.string.settings_capture_blackout_hint),
            checked = settings.powerSavingEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(powerSavingEnabled = it) } }
        )
        RevealedContent(visible = settings.powerSavingEnabled) {
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            Spacer(modifier = Modifier.height(4.dp))
            OptionDropdownRow(
                title = stringResource(R.string.settings_capture_idle),
                options = IDLE_PRESETS_SEC,
                selected = settings.powerSavingIdleSec,
                optionLabel = { idleLabel(it) },
                onSelect = { onUpdate { s -> s.copy(powerSavingIdleSec = it) } }
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingsSwitchRow(
                title = stringResource(R.string.settings_capture_dim),
                subtitle = stringResource(R.string.settings_capture_dim_hint),
                checked = settings.powerSavingDimBrightnessEnabled,
                onCheckedChange = { onUpdate { s -> s.copy(powerSavingDimBrightnessEnabled = it) } }
            )
            RevealedContent(visible = settings.powerSavingDimBrightnessEnabled) {
                Spacer(modifier = Modifier.height(4.dp))
                TimeStepperSlider(
                    label = stringResource(R.string.settings_capture_min_brightness),
                    value = settings.powerSavingMinBrightnessPercent.coerceIn(0, 20),
                    range = 0..20,
                    unit = "%",
                    onValueChange = { onUpdate { s -> s.copy(powerSavingMinBrightnessPercent = it) } }
                )
            }
        }
    }
}

@Composable
private fun idleLabel(sec: Int): String = if (sec < 60) {
    stringResource(R.string.settings_capture_idle_seconds, sec)
} else {
    stringResource(R.string.settings_capture_idle_minutes, sec / 60)
}

private val IDLE_PRESETS_SEC = listOf(30, 60, 120, 300, 600)

@Composable
private fun StorageSection(
    settings: OptiboothSettings,
    savedCount: Int,
    storageUsageBytes: Long?,
    photosBusy: Boolean,
    onUpdate: (SettingsTransform) -> Unit,
    onDeleteAllPhotos: () -> Unit,
    onRestorePhotos: () -> Unit
) {
    var showConfirmClearDialog by remember { mutableStateOf(false) }
    SettingsSectionCard(icon = Icons.Rounded.Storage, title = stringResource(R.string.settings_share_section_storage)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_share_public_folder),
                subtitle = stringResource(R.string.settings_share_public_folder_hint),
                checked = settings.exportToSystemGallery,
                onCheckedChange = { onUpdate { s -> s.copy(exportToSystemGallery = it) } }
            )
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(if (photosBusy) R.string.settings_share_photos_busy else R.string.settings_share_restore_hint),
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onRestorePhotos, enabled = !photosBusy) {
                    if (photosBusy) {
                        CircularProgressIndicator(color = AccentChampagne, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.SettingsBackupRestore, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_share_restore), color = AccentChampagne)
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_share_system_gallery),
                subtitle = stringResource(R.string.settings_share_system_gallery_hint),
                checked = settings.exportToSystemGallery,
                onCheckedChange = { onUpdate { s -> s.copy(exportToSystemGallery = it) } }
            )
        } else {
            Text(stringResource(R.string.settings_share_app_only), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
        }
        if (savedCount > 0) {
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val photoCount = pluralStringResource(R.plurals.settings_photo_count, savedCount, savedCount)
                Text(
                    text = if (storageUsageBytes != null) {
                        stringResource(R.string.settings_share_storage_summary, photoCount, formatStorage(storageUsageBytes))
                    } else {
                        photoCount
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
                OutlinedButton(onClick = { showConfirmClearDialog = true }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_share_delete_all), color = StatusRed)
                }
            }
        }
    }

    if (showConfirmClearDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmClearDialog = false },
            containerColor = SurfaceCard,
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.8f),
            title = { Text(pluralStringResource(R.plurals.settings_share_delete_all_title, savedCount, savedCount)) },
            text = { Text(stringResource(R.string.settings_share_delete_all_text)) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmClearDialog = false
                        onDeleteAllPhotos()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.settings_share_delete_all))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showConfirmClearDialog = false }) {
                    Text(stringResource(R.string.common_cancel), color = Color.White)
                }
            }
        )
    }
}

@Composable
private fun formatStorage(bytes: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) {
        stringResource(R.string.settings_share_storage_gb, String.format(locale, "%.1f", mb / 1024))
    } else {
        stringResource(R.string.settings_share_storage_mb, String.format(locale, "%.0f", mb))
    }
}
