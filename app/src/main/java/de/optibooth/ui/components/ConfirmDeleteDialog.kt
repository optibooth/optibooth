package de.optibooth.ui.components

import de.optibooth.ui.TextSecondary
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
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
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard

/** Confirmation for what cannot be undone (deleting frames and profiles, dropping changes). */
@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    text: String? = null,
    confirmLabel: String = stringResource(R.string.common_delete),
    icon: ImageVector = Icons.Rounded.DeleteOutline,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        icon = { Icon(icon, contentDescription = null, tint = StatusRed) },
        title = { Text(title) },
        text = text?.let { { Text(it, color = TextSecondary) } },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = Color.White) }
        }
    )
}
