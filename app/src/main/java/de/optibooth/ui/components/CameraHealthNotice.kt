package de.optibooth.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SdCardAlert
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraWarning
import de.optibooth.ui.StatusRed
import de.optibooth.ui.TextSecondary

/** Warnings about the camera body first, then battery and free space. */
@Composable
internal fun CameraHealthNotice(health: CameraHealth) {
    val warnings = health.warnings
    for (warning in warnings) HealthLine(warning.icon, stringResource(warning.textRes), StatusRed, Color.White)
    health.batteryPercent?.let { HealthLine(Icons.Rounded.BatteryFull, stringResource(R.string.camera_battery, it)) }
    if (health.savesToCard && health.card == CameraHealth.Card.READY) {
        health.photosLeftOnCard?.takeIf { it > 0 }?.let { HealthLine(Icons.Rounded.SdCard, stringResource(R.string.camera_photos_left, it)) }
    }
}

@Composable
private fun HealthLine(icon: ImageVector, text: String, tint: Color = TextSecondary, color: Color = TextSecondary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text, color = color, fontSize = 12.sp)
    }
}

private val CameraWarning.icon: ImageVector
    get() = when (this) {
        CameraWarning.BATTERY_LOW -> Icons.Rounded.BatteryAlert
        CameraWarning.OVERHEATING -> Icons.Rounded.DeviceThermostat
        CameraWarning.MOVIE_MODE -> Icons.Rounded.Videocam
        CameraWarning.NOT_SENT, CameraWarning.NO_CARD, CameraWarning.CARD_FULL, CameraWarning.CARD_ERROR -> Icons.Rounded.SdCardAlert
    }

@get:StringRes
private val CameraWarning.textRes: Int
    get() = when (this) {
        CameraWarning.BATTERY_LOW -> R.string.camera_warn_battery_low
        CameraWarning.OVERHEATING -> R.string.camera_warn_overheating
        CameraWarning.MOVIE_MODE -> R.string.camera_warn_movie_mode
        CameraWarning.NOT_SENT -> R.string.camera_warn_not_sent
        CameraWarning.NO_CARD -> R.string.camera_warn_no_card
        CameraWarning.CARD_FULL -> R.string.camera_warn_card_full
        CameraWarning.CARD_ERROR -> R.string.camera_warn_card_error
    }
