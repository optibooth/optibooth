package de.optibooth.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush
import kotlinx.collections.immutable.ImmutableList

/** Level letter of a log line "MM-dd HH:mm:ss.SSS L Tag: message"; null for anything else. */
internal fun logLevelOf(line: String): Char? = line.getOrNull(LEVEL_AT)?.takeIf { it in "IWE" && line.getOrNull(LEVEL_AT + 1) == ' ' }

private const val LEVEL_AT = 19

/** The app log for the operator: newest entries at the bottom, like in a terminal. */
@Composable
internal fun AppLogDialog(lines: ImmutableList<String>, onAction: (OptiboothAction) -> Unit) {
    val onClose = { onAction(OptiboothAction.CloseAppLog) }
    BackHandler(onBack = onClose)
    val title = stringResource(R.string.app_log_title)
    var problemsOnly by rememberSaveable { mutableStateOf(false) }
    val shown = remember(lines, problemsOnly) { if (problemsOnly) lines.filter { logLevelOf(it) in setOf('W', 'E') } else lines }
    val listState = rememberLazyListState()
    LaunchedEffect(shown) { if (shown.isNotEmpty()) listState.scrollToItem(shown.lastIndex) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().modalScrim(onClose))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.94f)
                .widthIn(max = 1100.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                .modalSurface(title)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    ToolButton(Icons.Rounded.Refresh, R.string.app_log_refresh) { onAction(OptiboothAction.OpenAppLog) }
                    ToolButton(Icons.Rounded.IosShare, R.string.app_log_share, enabled = lines.isNotEmpty()) { onAction(OptiboothAction.ShareAppLog) }
                    ToolButton(Icons.Rounded.DeleteOutline, R.string.app_log_clear, enabled = lines.isNotEmpty()) { onAction(OptiboothAction.ClearAppLog) }
                    ToolButton(Icons.Rounded.Close, R.string.common_close, onClick = onClose)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !problemsOnly, onClick = { problemsOnly = false }, label = { Text(stringResource(R.string.app_log_filter_all)) })
                    FilterChip(selected = problemsOnly, onClick = { problemsOnly = true }, label = { Text(stringResource(R.string.app_log_filter_problems)) })
                }
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.app_log_empty), color = TextSecondary, fontSize = 14.sp)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
                        items(shown) { line -> LogLine(line) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLine(line: String) {
    Text(
        text = line,
        color = when (logLevelOf(line)) {
            'E' -> StatusRed
            'W' -> Color(0xFFFBBF24)
            else -> Color.White.copy(alpha = 0.8f)
        },
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
    )
}

@Composable
private fun ToolButton(icon: ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = stringResource(label), tint = Color.White.copy(alpha = if (enabled) 1f else 0.38f))
    }
}
