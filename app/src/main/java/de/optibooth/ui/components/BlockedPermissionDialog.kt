package de.optibooth.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.SurfaceCard

/** A permission the user permanently denied: explain why and offer the system settings. */
@Composable
internal fun BlockedPermissionDialog(
    title: String,
    text: String,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        textContentColor = Color.White.copy(alpha = 0.8f),
        icon = { Icon(Icons.Rounded.Settings, contentDescription = null, tint = AccentChampagne) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = onOpenSettings,
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
            ) { Text(stringResource(R.string.dialog_open_app_settings)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_later), color = Color.White) }
        }
    )
}
