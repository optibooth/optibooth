package de.optibooth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R

/** Visual role of a photo-detail action; each layout maps it to its own button style. */
internal enum class DetailActionStyle {
    /** Main call to action (champagne fill). */
    Primary,
    /** Secondary tool (outlined, champagne content). */
    Secondary,
    /** Irreversible action (outlined, red content). */
    Destructive
}

/**
 * One action on the photo detail screen, rendered by both the compact bottom bar and the
 * landscape side panel.
 *
 * @param label full label shown in the side panel.
 * @param barLabel label in the bottom bar; with [barIconOnly] it becomes the contentDescription.
 * @param barOrder position in the bottom bar (the side panel uses list order).
 */
@Immutable
internal data class DetailAction(
    val icon: ImageVector?,
    val label: String,
    val barLabel: String = label,
    val barIconOnly: Boolean = false,
    val barOrder: Int,
    val style: DetailActionStyle,
    val onClick: () -> Unit
)

/** Builds the detail actions in side-panel order (share → collage → delete → done). */
@Composable
internal fun detailActions(
    actionLabel: String,
    onShare: (() -> Unit)?,
    onOpenCollage: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onDone: () -> Unit,
    isClip: Boolean = false
): List<DetailAction> {
    val shareLabel = stringResource(R.string.common_share)
    val collageLabel = stringResource(R.string.detail_edit_in_collage)
    val collageBarLabel = stringResource(R.string.detail_collage)
    val deleteLabel = stringResource(if (isClip) R.string.detail_delete_clip else R.string.detail_delete_photo)
    val deleteBarLabel = stringResource(R.string.common_delete)
    return buildList {
        if (onShare != null) {
            add(DetailAction(Icons.Rounded.Share, shareLabel, barIconOnly = true, barOrder = 1, style = DetailActionStyle.Primary, onClick = onShare))
        }
        if (onOpenCollage != null) {
            add(DetailAction(Icons.Rounded.AutoAwesomeMosaic, collageLabel, barLabel = collageBarLabel, barOrder = 0, style = DetailActionStyle.Secondary, onClick = onOpenCollage))
        }
        if (onDelete != null) {
            add(DetailAction(Icons.Rounded.DeleteOutline, deleteLabel, barLabel = deleteBarLabel, barIconOnly = true, barOrder = 2, style = DetailActionStyle.Destructive, onClick = onDelete))
        }
        add(DetailAction(null, actionLabel, barOrder = 3, style = DetailActionStyle.Primary, onClick = onDone))
    }
}

/**
 * Compact bottom-bar rendering: pill buttons, share/delete as icon-only. On phones ([isNarrow]) all
 * are icons and the exit, which the top bar has as well, is left out: the date needs the room.
 */
@Composable
internal fun DetailActionBar(actions: List<DetailAction>, modifier: Modifier = Modifier, isNarrow: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        actions.sortedBy { it.barOrder }
            .filter { !isNarrow || it.icon != null }
            .forEach { action -> DetailBarButton(if (isNarrow) action.copy(barIconOnly = true) else action) }
    }
}

@Composable
private fun DetailBarButton(action: DetailAction) {
    val shape = RoundedCornerShape(28.dp)
    when (action.style) {
        DetailActionStyle.Primary -> if (action.barIconOnly && action.icon != null) {
            FilledTonalIconButton(onClick = action.onClick, modifier = Modifier.size(48.dp)) {
                Icon(action.icon, contentDescription = action.barLabel)
            }
        } else {
            Button(
                onClick = action.onClick,
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                shape = shape
            ) {
                ActionIcon(action, spacing = 6)
                Text(action.barLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        DetailActionStyle.Secondary, DetailActionStyle.Destructive -> {
            val tint = if (action.style == DetailActionStyle.Destructive) StatusRed else AccentChampagne
            OutlinedButton(onClick = action.onClick, shape = shape) {
                if (action.barIconOnly && action.icon != null) {
                    Icon(action.icon, contentDescription = action.barLabel, tint = tint, modifier = Modifier.size(18.dp))
                } else {
                    ActionIcon(action, spacing = 6, tint = tint)
                    Text(action.barLabel, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Side-panel rendering: full-width stacked buttons with full labels. */
@Composable
internal fun DetailActionColumn(actions: List<DetailAction>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEach { action -> DetailPanelButton(action) }
    }
}

@Composable
private fun DetailPanelButton(action: DetailAction) {
    val shape = RoundedCornerShape(24.dp)
    val fullWidth = Modifier.fillMaxWidth()
    when (action.style) {
        DetailActionStyle.Primary -> Button(
            onClick = action.onClick,
            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
            shape = shape,
            modifier = fullWidth
        ) {
            ActionIcon(action, spacing = 8)
            // The icon-less "done" action is the screen's exit and reads a bit larger.
            Text(action.label, fontSize = if (action.icon == null) 15.sp else 14.sp, fontWeight = FontWeight.SemiBold)
        }
        DetailActionStyle.Secondary -> OutlinedButton(onClick = action.onClick, shape = shape, modifier = fullWidth) {
            ActionIcon(action, spacing = 8, tint = AccentChampagne)
            Text(action.label, color = AccentChampagne, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        DetailActionStyle.Destructive -> OutlinedButton(onClick = action.onClick, shape = shape, modifier = fullWidth) {
            ActionIcon(action, spacing = 6, tint = StatusRed)
            Text(action.label, color = StatusRed, fontSize = 14.sp)
        }
    }
}

/** Leading 18dp icon (decorative: the label carries the meaning) plus its gap to the label. */
@Composable
private fun ActionIcon(action: DetailAction, spacing: Int, tint: Color? = null) {
    val icon = action.icon ?: return
    if (tint != null) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    } else {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    Spacer(modifier = Modifier.width(spacing.dp))
}
