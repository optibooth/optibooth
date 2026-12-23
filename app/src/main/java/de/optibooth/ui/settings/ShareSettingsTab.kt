package de.optibooth.ui.settings

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.foundation.Image
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.RemoteTriggerAccess
import androidx.compose.material.icons.Icons
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.GuestWifiUiState
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.components.icon
import de.optibooth.ui.joinSummary
import de.optibooth.ui.text
import kotlin.math.max

/** How guests get their photos; links for the operator and other devices are the exception and collapsed. */
@Composable
internal fun ShareSettingsTab(
    settings: OptiboothSettings,
    serverIp: String?,
    frameUploadQr: Bitmap?,
    frameUploadUrl: String?,
    galleryQr: Bitmap?,
    galleryUrl: String?,
    remoteTriggerQr: Bitmap?,
    remoteTriggerUrl: String?,
    onRenewRemoteTriggerLink: () -> Unit,
    guestWifi: GuestWifiUiState,
    wallQr: Bitmap?,
    wallUrl: String?,
    onRenewFrameUploadLink: () -> Unit,
    onRenewWallLink: () -> Unit,
    onRevokeAllLinks: () -> Unit,
    onRetryHotspot: () -> Unit,
    textFieldColors: TextFieldColors,
    onUpdate: (SettingsTransform) -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.QrCode2, title = stringResource(R.string.settings_share_section_wifi)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_share_qr_download),
            subtitle = if (serverIp != null) {
                stringResource(R.string.settings_share_active_in_network, serverIp)
            } else {
                stringResource(R.string.settings_share_no_wifi)
            },
            checked = settings.httpShareEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(httpShareEnabled = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_share_guest_gallery),
            subtitle = stringResource(
                if (settings.guestGalleryEnabled) {
                    R.string.settings_share_guest_gallery_on
                } else {
                    R.string.settings_share_guest_gallery_off
                }
            ),
            checked = settings.guestGalleryEnabled,
            enabled = settings.httpShareEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(guestGalleryEnabled = it) } }
        )
    }

    GuestWifiSection(
        settings = settings,
        guestWifi = guestWifi,
        textFieldColors = textFieldColors,
        onUpdate = onUpdate,
        onRetryHotspot = onRetryHotspot
    )

    val off = stringResource(R.string.common_off)
    SettingsSectionCard(
        icon = Icons.Rounded.Devices,
        title = stringResource(R.string.settings_share_section_links),
        summary = joinSummary(
            stringResource(R.string.settings_remote_trigger).takeIf { settings.remoteTriggerAccess != RemoteTriggerAccess.OFF },
            stringResource(R.string.settings_wall).takeIf { settings.photoWallEnabled && settings.httpShareEnabled },
            stringResource(R.string.settings_share_frame_upload_browser).takeIf { settings.frameUploadWebEnabled },
            stringResource(R.string.settings_share_gallery_browser).takeIf { settings.galleryIndexEnabled && settings.httpShareEnabled }
        ).ifEmpty { off }
    ) {
        RemoteTriggerSetting(
            access = settings.remoteTriggerAccess,
            sharePagesEnabled = settings.httpShareEnabled,
            qr = remoteTriggerQr,
            url = remoteTriggerUrl,
            onAccessChange = { onUpdate { s -> s.copy(remoteTriggerAccess = it) } },
            canRenew = !settings.shareOpenAccess,
            onRenewLink = onRenewRemoteTriggerLink
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        PhotoWallSetting(
            settings = settings,
            wallQr = wallQr,
            wallUrl = wallUrl,
            onUpdate = onUpdate,
            onRenewLink = onRenewWallLink
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_share_frame_upload_browser),
            subtitle = if (settings.frameUploadWebEnabled) {
                frameUploadUrl ?: stringResource(R.string.settings_share_no_wifi)
            } else {
                stringResource(R.string.settings_share_frame_upload_off)
            },
            checked = settings.frameUploadWebEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(frameUploadWebEnabled = it) } }
        )
        AnimatedVisibility(visible = settings.frameUploadWebEnabled) {
            OperatorQrCard(
                qr = frameUploadQr,
                title = stringResource(R.string.settings_share_frame_upload_phone),
                url = frameUploadUrl,
                contentDescription = stringResource(R.string.cd_settings_qr_frame_upload),
                trailing = {
                    IconButton(onClick = onRenewFrameUploadLink, enabled = frameUploadUrl != null && !settings.shareOpenAccess) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.settings_share_frame_renew),
                            tint = AccentChampagne
                        )
                    }
                }
            )
        }
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_share_gallery_browser),
            subtitle = if (settings.galleryIndexEnabled) {
                stringResource(R.string.settings_share_gallery_operator_only)
            } else {
                stringResource(R.string.settings_share_gallery_off)
            },
            checked = settings.galleryIndexEnabled,
            enabled = settings.httpShareEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(galleryIndexEnabled = it) } }
        )
        AnimatedVisibility(visible = settings.galleryIndexEnabled && settings.httpShareEnabled) {
            OperatorQrCard(
                qr = galleryQr,
                title = stringResource(R.string.settings_share_gallery_open_phone),
                url = galleryUrl,
                contentDescription = stringResource(R.string.cd_settings_qr_gallery)
            )
        }
    }

    LinkProtectionSection(settings = settings, onUpdate = onUpdate, onRevokeAllLinks = onRevokeAllLinks)
}

/** One switch for all pages (trusted networks) and the way to end every link handed out so far. */
@Composable
private fun LinkProtectionSection(
    settings: OptiboothSettings,
    onUpdate: (SettingsTransform) -> Unit,
    onRevokeAllLinks: () -> Unit
) {
    var confirmRevoke by rememberSaveable { mutableStateOf(false) }
    SettingsSectionCard(icon = Icons.Rounded.Lock, title = stringResource(R.string.settings_share_section_protection)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_share_open),
            subtitle = stringResource(if (settings.shareOpenAccess) R.string.settings_share_open_on else R.string.settings_share_open_off),
            checked = settings.shareOpenAccess,
            danger = true,
            onCheckedChange = { onUpdate { s -> s.copy(shareOpenAccess = it) } }
        )
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        TextButton(onClick = { confirmRevoke = true }, enabled = !settings.shareOpenAccess) {
            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.settings_share_revoke_all))
        }
    }
    if (confirmRevoke) {
        AlertDialog(
            onDismissRequest = { confirmRevoke = false },
            containerColor = SurfaceCard,
            titleContentColor = Color.White,
            textContentColor = TextSecondary,
            title = { Text(stringResource(R.string.settings_share_revoke_all)) },
            text = { Text(stringResource(R.string.settings_share_revoke_all_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRevoke = false
                    onRevokeAllLinks()
                }) { Text(stringResource(R.string.settings_share_revoke_all_confirm), color = StatusRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRevoke = false }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
}

/**
 * Web remote shutter: who may trigger from a phone. The QR (operator link) is shown whenever the
 * remote is on; with "Everyone" every guest download page additionally links the remote.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteTriggerSetting(
    access: RemoteTriggerAccess,
    sharePagesEnabled: Boolean,
    qr: Bitmap?,
    url: String?,
    onAccessChange: (RemoteTriggerAccess) -> Unit,
    canRenew: Boolean,
    onRenewLink: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp)) {
        Text(stringResource(R.string.settings_remote_trigger), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            text = stringResource(
                when (access) {
                    RemoteTriggerAccess.OFF -> R.string.settings_remote_trigger_off
                    RemoteTriggerAccess.QR_ONLY -> R.string.settings_remote_trigger_qr_only
                    RemoteTriggerAccess.EVERYONE -> if (sharePagesEnabled) {
                        R.string.settings_remote_trigger_everyone
                    } else {
                        R.string.settings_remote_trigger_everyone_no_share
                    }
                }
            ),
            color = TextSecondary,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        val options = listOf(
            Triple(RemoteTriggerAccess.OFF, Icons.Rounded.Block, R.string.settings_remote_trigger_option_off),
            Triple(RemoteTriggerAccess.QR_ONLY, Icons.Rounded.QrCode2, R.string.settings_remote_trigger_option_qr),
            Triple(RemoteTriggerAccess.EVERYONE, Icons.Rounded.Groups, R.string.settings_remote_trigger_option_everyone)
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            options.forEachIndexed { idx, (option, icon, label) ->
                SegmentedButton(
                    selected = option == access,
                    onClick = { onAccessChange(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = AccentChampagne,
                        activeContentColor = Color.Black,
                        inactiveContainerColor = SurfaceElevated,
                        inactiveContentColor = Color.White
                    ),
                    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
                ) {
                    Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    AnimatedVisibility(visible = access != RemoteTriggerAccess.OFF) {
        OperatorQrCard(
            qr = qr,
            title = stringResource(R.string.settings_remote_trigger_open_phone),
            url = url,
            contentDescription = stringResource(R.string.cd_settings_qr_remote_trigger),
            trailing = {
                IconButton(onClick = onRenewLink, enabled = url != null && canRenew) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.settings_remote_trigger_renew),
                        tint = AccentChampagne
                    )
                }
            }
        )
    }
}

@Composable
internal fun OperatorQrCard(
    qr: Bitmap?,
    title: String,
    url: String?,
    contentDescription: String,
    trailing: (@Composable () -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceElevated,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .border(1.dp, AccentChampagne.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (qr != null) {
                val image = remember(qr) { qr.asImageBitmap() }
                Surface(shape = RoundedCornerShape(10.dp), color = Color.White) {
                    Image(
                        bitmap = image,
                        contentDescription = contentDescription,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(88.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, color = AccentChampagne, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = url ?: stringResource(R.string.settings_share_enable_wifi_hint),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp
                )
            }
            trailing?.invoke()
        }
    }
}
