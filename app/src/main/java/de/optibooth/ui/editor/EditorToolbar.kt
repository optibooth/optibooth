package de.optibooth.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.CollageEditorAction
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassIconPill
import de.optibooth.ui.TextSecondary

/** Top bar: close, title + fill progress, quick actions (auto-fill, shuffle, undo, reset) and save. */
@Composable
internal fun EditorTopToolbar(
    filledCount: Int,
    totalCount: Int,
    sourceSessionLoaded: Boolean,
    canUndo: Boolean,
    hasEmptySlot: Boolean,
    canShuffle: Boolean,
    isSaving: Boolean,
    isCompact: Boolean,
    onAction: (CollageEditorAction) -> Unit,
    onRequestClose: () -> Unit,
    onRequestSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xD9101218))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        ) {
            GlassIconPill(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = if (isCompact) null else stringResource(R.string.common_back),
                contentDescription = stringResource(R.string.cd_editor_close),
                tint = Color.White,
                highlighted = false,
                onClick = onRequestClose
            )
            Column {
                Text(
                    text = stringResource(if (isCompact) R.string.gallery_collage_short else R.string.common_collage_studio),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Color.White,
                    fontSize = if (isCompact) 16.sp else 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (sourceSessionLoaded) {
                        pluralStringResource(R.plurals.editor_session_photo_count, totalCount, filledCount, totalCount)
                    } else {
                        pluralStringResource(R.plurals.editor_photo_count_filled, totalCount, filledCount, totalCount)
                    },
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!isCompact) {
                if (hasEmptySlot) {
                    GlassIconPill(
                        icon = Icons.Rounded.AutoFixHigh,
                        label = stringResource(R.string.editor_auto_fill),
                        contentDescription = stringResource(R.string.cd_editor_auto_fill),
                        tint = AccentChampagne,
                        highlighted = false,
                        onClick = { onAction(CollageEditorAction.AutoFillFromGallery) }
                    )
                }
                if (canShuffle) {
                    GlassIconPill(
                        icon = Icons.Rounded.Shuffle,
                        label = stringResource(R.string.common_shuffle),
                        contentDescription = stringResource(R.string.cd_editor_shuffle),
                        tint = Color.White,
                        highlighted = false,
                        onClick = { onAction(CollageEditorAction.ShuffleSlots) }
                    )
                }
            }
            if (canUndo) {
                GlassIconPill(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    label = if (isCompact) null else stringResource(R.string.editor_undo),
                    contentDescription = stringResource(R.string.cd_editor_undo),
                    tint = Color.White,
                    highlighted = false,
                    onClick = { onAction(CollageEditorAction.Undo) }
                )
            }
            GlassIconPill(
                icon = Icons.Rounded.RestartAlt,
                label = null,
                contentDescription = stringResource(R.string.common_reset),
                tint = Color.White.copy(alpha = 0.8f),
                highlighted = false,
                onClick = { onAction(CollageEditorAction.Reset) }
            )
            Button(
                onClick = onRequestSave,
                enabled = !isSaving && filledCount > 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentChampagne,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(24.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(if (isSaving) R.string.editor_saving else R.string.common_save),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}
