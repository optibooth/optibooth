package de.optibooth.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.TextSecondary

/** Guide, feedback to the developer and the first steps once more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HelpSection(onAction: (OptiboothAction) -> Unit) {
    SettingsSectionCard(icon = Icons.AutoMirrored.Rounded.HelpOutline, title = stringResource(R.string.settings_help_section)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HelpButton(Icons.Rounded.MailOutline, stringResource(R.string.settings_help_feedback)) { onAction(OptiboothAction.SendFeedback) }
            HelpButton(Icons.AutoMirrored.Rounded.MenuBook, stringResource(R.string.settings_help_guide)) { onAction(OptiboothAction.OpenGuide) }
            HelpButton(Icons.Rounded.AutoFixHigh, stringResource(R.string.setup_title)) { onAction(OptiboothAction.OpenSetup) }
        }
        Text(
            stringResource(R.string.settings_help_feedback_hint),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp)
        )
    }
}

@Composable
private fun HelpButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Icon(icon, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, color = AccentChampagne)
    }
}
