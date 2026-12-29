package de.optibooth.ui.components

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import de.optibooth.ui.text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PhotoCameraBack
import androidx.compose.material.icons.rounded.PhotoCameraFront
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraKind
import de.optibooth.camera.CameraState
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.CameraOption
import de.optibooth.ui.CameraPickerState
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.operatorHint
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CameraUnavailableOverlay(
    visible: Boolean,
    cameraState: CameraState,
    picker: CameraPickerState,
    savedCount: Int,
    onRequestCameraPermission: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onForceReconnect: () -> Unit,
    onSelectCameraProvider: (String) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(200))
    ) {
        val activeProviderInfo = picker.active
        val providerName = activeProviderInfo?.displayName ?: stringResource(R.string.common_camera)
        val isUsbProvider = activeProviderInfo == null || activeProviderInfo.kind == CameraKind.USB_PTP
        val idlePulse = rememberInfiniteTransition(label = "disconnectedPulse")
        val iconAlpha = idlePulse.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "iconAlpha"
        )

        // Physically present cameras the booth can fall back to. Offered once the active camera
        // has failed (error, or still no device after a grace period) and stays up through retry
        // cycles, so the list does not flicker while a provider bounces Connecting <-> Error.
        val activeId = activeProviderInfo?.id
        val alternatives = picker.alternatives
        val failed = cameraState is CameraState.Error || cameraState is CameraState.Disconnected
        var offerAlternatives by remember(activeId) { mutableStateOf(false) }
        LaunchedEffect(activeId, failed) {
            if (failed && !offerAlternatives) {
                if (cameraState !is CameraState.Error) delay(CAMERA_PICKER_GRACE_MS)
                offerAlternatives = true
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SurfaceDark.copy(alpha = 0.95f))
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = AccentChampagne,
                    modifier = Modifier
                        .size(48.dp)
                        .graphicsLayer { alpha = iconAlpha.value }
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.booth_brand_title),
                    color = AccentChampagne,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 6.sp
                )
                Spacer(modifier = Modifier.height(28.dp))
                if (cameraState is CameraState.Error) {
                    Text(
                        text = cameraState.text(),
                        color = StatusRed,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center
                    )
                    cameraState.operatorHint()?.let { hint ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(hint),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    CircularProgressIndicator(color = AccentChampagne, strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = when (cameraState) {
                            is CameraState.Connecting -> stringResource(R.string.booth_connecting_to, providerName)
                            else -> if (isUsbProvider) {
                                stringResource(R.string.booth_disconnected_usb)
                            } else {
                                stringResource(R.string.booth_provider_disconnected, providerName)
                            }
                        },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
                AnimatedVisibility(
                    visible = offerAlternatives && alternatives.isNotEmpty(),
                    enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                ) {
                    AvailableCameraList(
                        cameras = alternatives,
                        onSelect = onSelectCameraProvider
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (cameraState is CameraState.Error &&
                        cameraState.reason == CameraErrorReason.USB_PERMISSION_DENIED
                    ) {
                        Button(
                            onClick = onForceReconnect,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.booth_allow_usb_access), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (cameraState is CameraState.Error && cameraState.reason == CameraErrorReason.CAMERA_PERMISSION) {
                        Button(
                            onClick = onRequestCameraPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Text(stringResource(R.string.booth_grant_camera_permission), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (savedCount > 0) {
                        OutlinedButton(onClick = onOpenGallery, shape = RoundedCornerShape(24.dp)) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.common_gallery_count, savedCount), color = AccentChampagne)
                        }
                    }
                    OutlinedButton(onClick = onOpenSettings, shape = RoundedCornerShape(24.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.common_settings), color = AccentChampagne)
                    }
                    OutlinedButton(onClick = onForceReconnect, shape = RoundedCornerShape(24.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.common_reconnect), color = Color.White)
                    }
                }
            }
        }
    }
}

private const val CAMERA_PICKER_GRACE_MS = 1_500L

@Composable
private fun AvailableCameraList(
    cameras: List<CameraOption>,
    onSelect: (String) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = 28.dp)
    ) {
        Text(
            text = stringResource(R.string.booth_available_cameras).uppercase(),
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 2.sp,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(12.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.width(IntrinsicSize.Max)
        ) {
            cameras.forEach { option ->
                val camera = option.info
                Surface(
                    onClick = { onSelect(camera.id) },
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.07f),
                    border = BorderStroke(1.dp, AccentChampagne.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(min = 300.dp)
                        .heightIn(min = 56.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Icon(
                            imageVector = camera.kind.icon,
                            contentDescription = null,
                            tint = AccentChampagne,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = camera.displayName,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Icon per camera kind; shared by every camera picker. */
internal val CameraKind.icon: ImageVector
    get() = when (this) {
        CameraKind.USB_PTP -> Icons.Rounded.Usb
        CameraKind.FRONT -> Icons.Rounded.PhotoCameraFront
        CameraKind.BACK -> Icons.Rounded.PhotoCameraBack
    }
