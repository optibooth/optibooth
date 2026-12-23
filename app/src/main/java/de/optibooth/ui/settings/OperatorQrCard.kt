package de.optibooth.ui.settings

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ShareCompat
import de.optibooth.R
import de.optibooth.settings.OptiboothSettings
import de.optibooth.share.AppHotspotState
import de.optibooth.share.GuestWifiCredentials
import de.optibooth.share.QrCodeGenerator
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.LocalDispatchers
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.TextSecondary
import kotlinx.coroutines.withContext

/**
 * Network a device has to join before it can open an operator link, null when its name is unknown.
 * Links prefer the hotspot interface, so a running app hotspot wins over the entered Wi-Fi.
 */
internal fun operatorNetwork(settings: OptiboothSettings, hotspot: AppHotspotState): GuestWifiCredentials? =
    (hotspot as? AppHotspotState.Active)?.credentials ?: GuestWifiCredentials.fromManualSettings(settings)

/** Link to a booth page for another device: QR (tap = large), address, share button. */
@Composable
internal fun OperatorQrCard(
    qr: Bitmap?,
    title: String,
    url: String?,
    contentDescription: String,
    network: GuestWifiCredentials?,
    trailing: (@Composable () -> Unit)? = null
) {
    var enlarged by rememberSaveable { mutableStateOf(false) }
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
                            .clickable(
                                onClickLabel = stringResource(R.string.settings_share_link_enlarge),
                                role = Role.Button
                            ) { enlarged = true }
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
            if (url != null) ShareLinkButton(title, url)
            trailing?.invoke()
        }
    }
    if (enlarged) {
        OperatorQrDialog(
            title = title,
            url = url,
            contentDescription = contentDescription,
            network = network,
            onClose = { enlarged = false }
        )
    }
}

/** Stays open without a network ([url] null): the code returns with the new address. */
@Composable
private fun OperatorQrDialog(
    title: String,
    url: String?,
    contentDescription: String,
    network: GuestWifiCredentials?,
    onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(modifier = Modifier.safeDrawingPadding().padding(16.dp)) {
            val innerWidth = maxWidth - DIALOG_PADDING * 2
            val innerHeight = maxHeight - DIALOG_PADDING * 2 - HEADER_HEIGHT
            val sideBySide = maxWidth > maxHeight
            val qrSize = if (sideBySide) {
                minOf(innerHeight, innerWidth - DETAILS_WIDTH - DETAILS_GAP)
            } else {
                minOf(innerWidth, innerHeight * 0.65f)
            }.coerceAtLeast(MIN_QR_SIZE)
            val contentWidth = if (sideBySide) qrSize + DETAILS_GAP + DETAILS_WIDTH else maxOf(qrSize, minOf(innerWidth, DETAILS_WIDTH))
            Surface(shape = RoundedCornerShape(24.dp), color = SurfaceCard) {
                Column(modifier = Modifier.padding(DIALOG_PADDING).width(contentWidth)) {
                    Row(modifier = Modifier.height(HEADER_HEIGHT), verticalAlignment = Alignment.Top) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            modifier = Modifier.weight(1f).align(Alignment.CenterVertically)
                        )
                        if (url != null) ShareLinkButton(title, url)
                        IconButton(onClick = onClose) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                        }
                    }
                    if (sideBySide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(DETAILS_GAP)) {
                            SharpQr(url, qrSize, contentDescription)
                            LinkDetails(url, network, Modifier.weight(1f).height(qrSize))
                        }
                    } else {
                        SharpQr(url, qrSize, contentDescription, Modifier.align(Alignment.CenterHorizontally))
                        Spacer(modifier = Modifier.height(16.dp))
                        LinkDetails(url, network, Modifier.weight(1f, fill = false))
                    }
                }
            }
        }
    }
}

/** Address and the network it works in; a known network brings its own code to join. */
@Composable
private fun LinkDetails(url: String?, network: GuestWifiCredentials?, modifier: Modifier) {
    Column(modifier = modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (url == null) {
            Text(stringResource(R.string.settings_share_enable_wifi_hint), color = Color.White, fontSize = 14.sp)
            return@Column
        }
        SelectionContainer {
            Text(url, color = Color.White, fontSize = 14.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                Icons.Rounded.Wifi,
                contentDescription = stringResource(R.string.detail_qr_step_wifi),
                tint = AccentChampagne,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = network?.ssid ?: stringResource(R.string.settings_share_link_same_wifi),
                color = if (network != null) Color.White else TextSecondary,
                fontSize = 14.sp
            )
        }
        if (network != null) {
            SharpQr(network.toQrPayload(), WIFI_QR_SIZE, stringResource(R.string.cd_wifi_qr, network.ssid))
        }
    }
}

/** QR rendered for its exact pixel size: every module is a whole number of pixels, nothing is scaled. */
@Composable
private fun SharpQr(content: String?, size: Dp, contentDescription: String, modifier: Modifier = Modifier) {
    val dispatchers = LocalDispatchers.current
    val density = LocalDensity.current
    // On top of the quiet zone in the code itself.
    val sizePx = with(density) { (size * 0.92f).roundToPx() }
    val image by produceState<ImageBitmap?>(null, content, sizePx) {
        value = content?.let { withContext(dispatchers.default) { QrCodeGenerator.generate(it, sizePx)?.asImageBitmap() } }
    }
    Surface(shape = RoundedCornerShape(12.dp), color = Color.White, modifier = modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) {
            image?.let {
                Image(
                    bitmap = it,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.None,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(with(density) { it.width.toDp() })
                )
            }
        }
    }
}

/** System share sheet for the link; hidden in kiosk mode, where no other activity may start. */
@Composable
private fun ShareLinkButton(title: String, url: String) {
    val context = LocalContext.current
    // Android reports lock task changes to nobody but the device owner: ask again with the window focus and on tap.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var locked by remember(windowFocused) { mutableStateOf(context.isLockTaskActive()) }
    if (locked) return
    IconButton(
        onClick = {
            locked = context.isLockTaskActive()
            if (!locked) context.shareLink(title, url)
        }
    ) {
        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.common_share), tint = AccentChampagne)
    }
}

private fun Context.isLockTaskActive(): Boolean =
    getSystemService(ActivityManager::class.java)?.lockTaskModeState.let { it != null && it != ActivityManager.LOCK_TASK_MODE_NONE }

private fun Context.shareLink(title: String, url: String) {
    runCatching {
        startActivity(
            ShareCompat.IntentBuilder(this)
                .setType("text/plain")
                .setSubject(title)
                .setText(url)
                .createChooserIntent()
        )
    }.onFailure { Toast.makeText(this, R.string.main_share_failed, Toast.LENGTH_SHORT).show() }
}

private val DIALOG_PADDING = 20.dp
private val HEADER_HEIGHT = 56.dp
private val DETAILS_WIDTH = 280.dp
private val DETAILS_GAP = 24.dp
private val MIN_QR_SIZE = 160.dp
private val WIFI_QR_SIZE = 180.dp
