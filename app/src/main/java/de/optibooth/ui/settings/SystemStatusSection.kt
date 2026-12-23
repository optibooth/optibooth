package de.optibooth.ui.settings

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SystemStatus
import de.optibooth.ui.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Operator health check: free storage, last crash (shareable), self-healing note. */
@Composable
internal fun SystemStatusSection(status: SystemStatus?, savedCount: Int, onAction: (OptiboothAction) -> Unit) {
    SettingsSectionCard(icon = Icons.Rounded.HealthAndSafety, title = stringResource(R.string.settings_status_section)) {
        if (status != null) {
            val tone = when {
                status.storageFull -> StatusRed
                status.storageLow -> Color(0xFFFBBF24)
                else -> StatusGreen
            }
            StatusRow(
                icon = if (status.storageLow) Icons.Rounded.WarningAmber else Icons.Rounded.SdStorage,
                tint = tone,
                title = stringResource(R.string.settings_status_storage),
                value = stringResource(
                    R.string.settings_status_storage_value,
                    formatBytes(status.freeBytes, LocalConfiguration.current.locales[0]),
                    pluralStringResource(R.plurals.settings_photo_count, savedCount, savedCount)
                ),
                hint = stringResource(
                    when {
                        status.storageFull -> R.string.settings_status_storage_full
                        status.storageLow -> R.string.settings_status_storage_low
                        else -> R.string.settings_status_storage_ok
                    }
                )
            )
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            val crash = status.lastCrash
            if (crash == null) {
                StatusRow(Icons.Rounded.CheckCircle, StatusGreen, stringResource(R.string.settings_status_crash), stringResource(R.string.settings_status_no_crash), null)
            } else {
                val time = DateTimeFormatter.ofPattern(stringResource(R.string.settings_status_crash_time_pattern), LocalConfiguration.current.locales[0])
                    .format(Instant.ofEpochMilli(crash.timeMillis).atZone(ZoneId.systemDefault()))
                StatusRow(Icons.Rounded.BugReport, StatusRed, stringResource(R.string.settings_status_crash), time, crash.summary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 36.dp, bottom = 4.dp)) {
                    OutlinedButton(onClick = { onAction(OptiboothAction.ShareCrashReport) }) {
                        Icon(Icons.Rounded.IosShare, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_status_crash_share), color = AccentChampagne)
                    }
                    TextButton(onClick = { onAction(OptiboothAction.DismissCrashReport) }) {
                        Text(stringResource(R.string.settings_status_crash_dismiss), color = Color.White)
                    }
                }
            }
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                StatusRow(Icons.Rounded.Description, AccentChampagne, stringResource(R.string.app_log_title), stringResource(R.string.app_log_hint), null)
            }
            OutlinedButton(onClick = { onAction(OptiboothAction.OpenAppLog) }) {
                Text(stringResource(R.string.app_log_open), color = AccentChampagne)
            }
        }
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        Text(
            stringResource(R.string.settings_status_watchdog),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun StatusRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, value: String, hint: String?) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(value, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            if (hint != null) Text(hint, color = TextSecondary, fontSize = 12.sp, maxLines = 3)
        }
    }
}

private fun formatBytes(bytes: Long, locale: Locale): String {
    val gb = bytes / (1024.0 * 1024 * 1024)
    return if (gb >= 1) String.format(locale, "%.1f GB", gb) else String.format(locale, "%.0f MB", bytes / (1024.0 * 1024))
}
