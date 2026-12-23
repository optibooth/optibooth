package de.optibooth.ui.editor

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary

/** Asks before closing the editor with unsaved changes. */
@Composable
internal fun EditorDiscardDialog(
    onDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        textContentColor = TextSecondary,
        title = { Text(stringResource(R.string.editor_discard_title)) },
        text = { Text(stringResource(R.string.editor_discard_message)) },
        confirmButton = {
            Button(
                onClick = onDiscard,
                colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
            ) {
                Text(stringResource(R.string.common_discard))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.editor_keep_editing), color = Color.White)
            }
        }
    )
}

/** Editing a saved collage: overwrite the original or save a new copy. */
@Composable
internal fun EditorSaveChoiceDialog(
    onOverwrite: () -> Unit,
    onSaveCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        textContentColor = TextSecondary,
        title = { Text(stringResource(R.string.editor_save_title)) },
        text = { Text(stringResource(R.string.editor_save_message)) },
        confirmButton = {
            Button(
                onClick = onOverwrite,
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
            ) {
                Text(stringResource(R.string.editor_save_overwrite))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onSaveCopy) {
                Text(stringResource(R.string.editor_save_copy), color = AccentChampagne)
            }
        }
    )
}
