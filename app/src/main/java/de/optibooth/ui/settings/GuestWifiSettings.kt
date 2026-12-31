package de.optibooth.ui.settings

import de.optibooth.ui.SettingsTransform

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.AnimatedVisibility
import de.optibooth.ui.components.RevealedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.WifiSecurity
import de.optibooth.share.AppHotspotState
import de.optibooth.share.GuestWifiCredentials
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.GuestWifiUiState
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.TextSecondary
import kotlinx.coroutines.flow.drop

/**
 * Guest network: which Wi-Fi the photo QR is preceded by. Manual entry (tablet hotspot or venue
 * router) or the app's own hotspot; the resulting `WIFI:` QR is previewed right here.
 */
@Composable
internal fun GuestWifiSection(
    settings: OptiboothSettings,
    guestWifi: GuestWifiUiState,
    textFieldColors: TextFieldColors,
    onUpdate: (SettingsTransform) -> Unit,
    onRetryHotspot: () -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.Wifi, title = stringResource(R.string.settings_wifi_section)) {
        Text(
            text = stringResource(R.string.settings_wifi_intro),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        val mode = settings.guestWifiMode.takeIf { it != GuestWifiMode.APP_HOTSPOT || guestWifi.canOpenHotspot } ?: GuestWifiMode.OFF
        Column(modifier = Modifier.selectableGroup()) {
            WifiModeRow(GuestWifiMode.OFF, Icons.Rounded.Block, R.string.settings_wifi_mode_off, R.string.settings_wifi_mode_off_hint, mode, settings, onUpdate)
            WifiModeRow(GuestWifiMode.MANUAL, Icons.Rounded.Edit, R.string.settings_wifi_mode_manual, R.string.settings_wifi_mode_manual_hint, mode, settings, onUpdate)
            if (guestWifi.canOpenHotspot) WifiModeRow(GuestWifiMode.APP_HOTSPOT, Icons.Rounded.WifiTethering, R.string.settings_wifi_mode_hotspot, R.string.settings_wifi_mode_hotspot_hint, mode, settings, onUpdate)
        }

        RevealedContent(visible = settings.guestWifiMode == GuestWifiMode.MANUAL) {
            ManualWifiFields(settings, textFieldColors, onUpdate)
        }
        RevealedContent(visible = guestWifi.canOpenHotspot && settings.guestWifiMode == GuestWifiMode.APP_HOTSPOT) {
            HotspotStatus(guestWifi.hotspot, onRetryHotspot)
        }
        AnimatedVisibility(visible = settings.guestWifiMode != GuestWifiMode.OFF && guestWifi.qr != null) {
            WifiQrPreview(guestWifi.qr, guestWifi.credentials)
        }
    }
}

/** The three ways differ in what the venue has to offer, which does not fit on a segment. */
@Composable
private fun WifiModeRow(
    mode: GuestWifiMode,
    icon: ImageVector,
    @StringRes title: Int,
    @StringRes hint: Int,
    current: GuestWifiMode,
    settings: OptiboothSettings,
    onUpdate: (SettingsTransform) -> Unit
) {
    val selected = current == mode
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, enabled = settings.httpShareEnabled, role = Role.RadioButton) {
                onUpdate { s -> s.copy(guestWifiMode = mode) }
            }
            .alpha(if (settings.httpShareEnabled) 1f else 0.45f)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) AccentChampagne else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(title), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(hint), color = TextSecondary, fontSize = 12.sp)
        }
        Icon(icon, contentDescription = null, tint = if (selected) AccentChampagne else TextSecondary, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualWifiFields(
    settings: OptiboothSettings,
    textFieldColors: TextFieldColors,
    onUpdate: (SettingsTransform) -> Unit
) {
    var showPassword by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = settings.guestWifiSsid,
            onValueChange = { onUpdate { s -> s.copy(guestWifiSsid = it.take(32)) } },
            label = { Text(stringResource(R.string.settings_wifi_ssid)) },
            leadingIcon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
            singleLine = true,
            colors = textFieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        val passwordOk = GuestWifiCredentials.isValidPassword(settings.guestWifiPassword, settings.guestWifiSecurity)
        if (settings.guestWifiSecurity != WifiSecurity.OPEN) {
            val password = rememberTextFieldState(settings.guestWifiPassword)
            LaunchedEffect(password) {
                snapshotFlow { password.text.toString() }.drop(1).collect { onUpdate { s -> s.copy(guestWifiPassword = it) } }
            }
            OutlinedSecureTextField(
                state = password,
                inputTransformation = InputTransformation.maxLengthTrim(63),
                label = { Text(stringResource(R.string.settings_wifi_password)) },
                isError = settings.guestWifiPassword.isNotEmpty() && !passwordOk,
                supportingText = if (settings.guestWifiPassword.isNotEmpty() && !passwordOk) {
                    { Text(stringResource(R.string.settings_wifi_password_invalid)) }
                } else {
                    null
                },
                textObfuscationMode = if (showPassword) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = stringResource(
                                if (showPassword) R.string.cd_settings_wifi_hide_password else R.string.cd_settings_wifi_show_password
                            )
                        )
                    }
                },
                colors = textFieldColors,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsSubLabel(stringResource(R.string.settings_wifi_security))
        val securities = WifiSecurity.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            securities.forEachIndexed { idx, sec ->
                SegmentedButton(
                    selected = settings.guestWifiSecurity == sec,
                    onClick = { onUpdate { s -> s.copy(guestWifiSecurity = sec) } },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = securities.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = AccentChampagne,
                        activeContentColor = Color.Black,
                        inactiveContainerColor = SurfaceElevated,
                        inactiveContentColor = Color.White
                    )
                ) {
                    Text(
                        stringResource(
                            when (sec) {
                                WifiSecurity.WPA -> R.string.settings_wifi_security_wpa
                                WifiSecurity.WPA3 -> R.string.settings_wifi_security_wpa3
                                WifiSecurity.OPEN -> R.string.settings_wifi_security_open
                            }
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun HotspotStatus(state: AppHotspotState, onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (state) {
            AppHotspotState.Starting -> CircularProgressIndicator(
                color = AccentChampagne,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            is AppHotspotState.Failed -> Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusRed, modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Rounded.WifiTethering, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(20.dp))
        }
        Text(
            text = stringResource(
                when (state) {
                    AppHotspotState.Off -> R.string.settings_wifi_hotspot_off
                    AppHotspotState.Starting -> R.string.settings_wifi_hotspot_starting
                    is AppHotspotState.Active -> R.string.settings_wifi_hotspot_active
                    is AppHotspotState.Failed -> when (state.reason) {
                        AppHotspotState.Reason.PERMISSION -> R.string.settings_wifi_hotspot_failed_permission
                        AppHotspotState.Reason.INCOMPATIBLE_MODE -> R.string.settings_wifi_hotspot_failed_mode
                        AppHotspotState.Reason.NO_CHANNEL -> R.string.settings_wifi_hotspot_failed_channel
                        AppHotspotState.Reason.GENERIC -> R.string.settings_wifi_hotspot_failed
                    }
                }
            ),
            color = if (state is AppHotspotState.Failed) StatusRed else Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
        )
        if (state is AppHotspotState.Failed || state == AppHotspotState.Off) {
            OutlinedButton(onClick = onRetry) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.common_retry), color = AccentChampagne, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun WifiQrPreview(qr: Bitmap?, credentials: GuestWifiCredentials?) {
    if (qr == null || credentials == null) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceElevated,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .border(1.dp, AccentChampagne.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val image = remember(qr) { qr.asImageBitmap() }
            Surface(shape = RoundedCornerShape(10.dp), color = Color.White) {
                Image(
                    bitmap = image,
                    contentDescription = stringResource(R.string.cd_wifi_qr, credentials.ssid),
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.padding(6.dp).size(88.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_wifi_qr_title), color = AccentChampagne, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(credentials.ssid, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.settings_wifi_qr_hint), color = TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

/** Photo wall switch + operator QR (for a TV or laptop browser). */
@Composable
internal fun PhotoWallSetting(
    settings: OptiboothSettings,
    wallQr: Bitmap?,
    wallUrl: String?,
    network: GuestWifiCredentials?,
    onUpdate: (SettingsTransform) -> Unit,
    onRenewLink: () -> Unit
) {
    de.optibooth.ui.SettingsSwitchRow(
        title = stringResource(R.string.settings_wall),
        subtitle = stringResource(if (settings.photoWallEnabled) R.string.settings_wall_on else R.string.settings_wall_off),
        checked = settings.photoWallEnabled,
        enabled = settings.httpShareEnabled,
        onCheckedChange = { onUpdate { s -> s.copy(photoWallEnabled = it) } }
    )
    RevealedContent(visible = settings.photoWallEnabled && settings.httpShareEnabled) {
        OperatorQrCard(
            qr = wallQr,
            title = stringResource(R.string.settings_wall_open),
            url = wallUrl,
            contentDescription = stringResource(R.string.cd_settings_qr_wall),
            network = network,
            trailing = {
                IconButton(onClick = onRenewLink, enabled = wallUrl != null && !settings.shareOpenAccess) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.settings_wall_renew), tint = AccentChampagne)
                }
            }
        )
    }
    HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
}
