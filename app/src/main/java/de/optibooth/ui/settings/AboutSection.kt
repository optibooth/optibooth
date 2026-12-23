package de.optibooth.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.BuildConfig
import de.optibooth.R
import de.optibooth.share.QrCodeGenerator
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.LocalDispatchers
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.TextSecondary
import kotlinx.coroutines.withContext

/**
 * Version, privacy notice and open-source licenses. The privacy text is offline (kiosk tablets are
 * often without internet); the full policy is a QR code away when a URL was built in.
 */
@Composable
internal fun AboutSection(onAction: (OptiboothAction) -> Unit) {
    SettingsSectionCard(icon = Icons.Rounded.Info, title = stringResource(R.string.settings_about_section), summary = BuildConfig.VERSION_NAME) {
        AboutRow(
            icon = Icons.Rounded.Tag,
            title = stringResource(R.string.settings_about_version),
            value = stringResource(R.string.settings_about_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        AboutRow(
            icon = Icons.Rounded.PrivacyTip,
            title = stringResource(R.string.settings_about_privacy),
            value = stringResource(R.string.settings_about_privacy_summary)
        )
        val policyUrl = stringResource(R.string.privacy_policy_url)
        if (policyUrl.isNotBlank()) PrivacyPolicyLink(policyUrl)
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        OutlinedButton(
            onClick = { onAction(OptiboothAction.OpenLicenses) },
            modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Icon(Icons.Rounded.Gavel, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.settings_about_licenses), color = AccentChampagne)
        }
    }
}

@Composable
private fun PrivacyPolicyLink(url: String) {
    val dispatchers = LocalDispatchers.current
    val qr by produceState<Bitmap?>(null, url) {
        value = withContext(dispatchers.default) { QrCodeGenerator.generate(url, sizePx = 240) }
    }
    val uriHandler = LocalUriHandler.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 4.dp)
    ) {
        qr?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = stringResource(R.string.settings_about_privacy_qr),
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(8.dp))
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Opening a browser is blocked in lock-task (kiosk) mode; the QR code still works.
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(url) } }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_about_privacy_open), color = AccentChampagne)
            }
            Text(url, color = TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AboutRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(value, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        }
    }
}
