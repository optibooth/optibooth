package de.optibooth.ui.components


import de.optibooth.camera.FocusProblem
import kotlinx.collections.immutable.ImmutableSet
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.CameraPickerState
import de.optibooth.camera.CameraHealth
import de.optibooth.camera.CameraState
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AfStatus
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.GlassIconPill
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.StatusPill
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.TopStatusAndQuickMenu(
    cameraState: CameraState,
    /** False: nothing to focus on, the focus button is hidden. */
    hasLiveView: Boolean,
    /** The connected model has not been checked on real hardware. */
    untestedCamera: Boolean,
    focusProblems: ImmutableSet<FocusProblem>,
    health: CameraHealth,
    afStatus: AfStatus?,
    savedCount: Int,
    /** A captured photo is flying into the gallery pill (bounce). */
    isPhotoFlying: Boolean,
    isMirrored: Boolean,
    settings: OptiboothSettings,
    cameraPicker: CameraPickerState,
    exposureSummary: String?,
    serverIp: String?,
    /** False while settings, gallery or a countdown cover the status menu. */
    quickMenuAllowed: Boolean,
    isCompactWidth: Boolean,
    statusMenuExpanded: Boolean,
    onToggleStatusMenu: () -> Unit,
    onDismissMenus: () -> Unit,
    onGalleryTargetPositioned: (Float, Float) -> Unit,
    onAfClick: () -> Unit,
    onOpenGallery: () -> Unit,
    onToggleMirror: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupportedDevices: () -> Unit,
    onSelectCamera: (String) -> Unit,
    onForceReconnect: () -> Unit
) {
    val horizPad = if (isCompactWidth) 12.dp else 24.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .safeDrawingPadding()
            .padding(horizontal = horizPad, vertical = 12.dp)
            .align(Alignment.TopCenter),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusPill(
            cameraState = cameraState,
            highlighted = statusMenuExpanded,
            warning = health.warnings.isNotEmpty(),
            onClick = onToggleStatusMenu,
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(min = 96.dp)
                .padding(end = if (isCompactWidth) 8.dp else 12.dp)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 6.dp else 10.dp)) {
            if (cameraState is CameraState.Ready && hasLiveView) {
                GlassIconPill(
                    icon = when (afStatus) {
                        AfStatus.SUCCESS -> Icons.Rounded.CheckCircle
                        AfStatus.FAILED -> Icons.Rounded.CenterFocusWeak
                        else -> Icons.Rounded.CenterFocusStrong
                    },
                    label = null,
                    contentDescription = stringResource(
                        when (afStatus) {
                            AfStatus.FOCUSING -> R.string.cd_af_focusing
                            AfStatus.SUCCESS -> R.string.cd_af_success
                            AfStatus.FAILED -> R.string.cd_af_failed
                            AfStatus.FIXED_FOCUS -> R.string.cd_af_fixed
                            AfStatus.IDLE, null -> R.string.cd_af_idle
                        }
                    ),
                    tint = when (afStatus) {
                        AfStatus.FOCUSING, AfStatus.FIXED_FOCUS -> AccentChampagne
                        AfStatus.SUCCESS -> StatusGreen
                        AfStatus.FAILED -> StatusRed
                        AfStatus.IDLE, null -> Color.White
                    },
                    highlighted = afStatus != null,
                    onClick = onAfClick
                )
            }
            if (savedCount > 0) {
                val galleryScale by animateFloatAsState(
                    targetValue = if (isPhotoFlying) 1.18f else 1f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "galleryBounce"
                )
                Box(
                    modifier = Modifier
                        .scale(galleryScale)
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            onGalleryTargetPositioned(
                                pos.x + coords.size.width / 2f,
                                pos.y + coords.size.height / 2f
                            )
                        }
                ) {
                    GlassIconPill(
                        icon = Icons.Rounded.PhotoLibrary,
                        label = savedCount.toString(),
                        contentDescription = stringResource(R.string.cd_gallery),
                        tint = AccentChampagne,
                        highlighted = true,
                        onClick = onOpenGallery
                    )
                }
            }
            GlassIconPill(
                icon = Icons.Rounded.Flip,
                label = null,
                contentDescription = stringResource(R.string.common_mirror),
                tint = if (isMirrored) AccentChampagne else Color.White.copy(alpha = 0.75f),
                highlighted = isMirrored,
                onClick = onToggleMirror
            )
            GlassIconPill(
                icon = Icons.Rounded.Settings,
                label = null,
                contentDescription = stringResource(R.string.common_settings),
                tint = Color.White,
                highlighted = false,
                onClick = {
                    onDismissMenus()
                    onOpenSettings()
                }
            )
        }
    }

    AnimatedVisibility(
        visible = statusMenuExpanded && quickMenuAllowed,
        enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.94f, animationSpec = tween(170)),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.94f),
        modifier = Modifier
            .align(Alignment.TopStart)
            .safeDrawingPadding()
            .padding(start = horizPad, end = horizPad, top = 68.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SurfaceCard.copy(alpha = 0.96f),
            shadowElevation = 14.dp,
            modifier = Modifier
                .widthIn(min = 240.dp, max = 320.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = cameraPicker.active?.displayName ?: stringResource(R.string.common_camera),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (untestedCamera) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Science, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.camera_untested), color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                    CameraHealthNotice(health)
                    FocusProblemNotice(focusProblems)
                    val subInfo = buildString {
                        if (!exposureSummary.isNullOrBlank()) {
                            append(exposureSummary)
                        }
                        if (!serverIp.isNullOrBlank() && settings.httpShareEnabled) {
                            if (isNotEmpty()) append(" • ")
                            append(serverIp)
                        }
                    }
                    if (subInfo.isNotEmpty()) {
                        Text(
                            text = subInfo,
                            color = AccentChampagne,
                            fontSize = 12.sp
                        )
                    }
                }

                if (cameraPicker.hasChoice) {
                    HorizontalDivider(color = GlassBorder)
                    Text(
                        text = stringResource(R.string.common_connected_cameras),
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        cameraPicker.selectable.forEach { option ->
                            val provider = option.info
                            val isConnected = option.connected
                            FilterChip(
                                selected = option.active,
                                onClick = {
                                    onSelectCamera(provider.id)
                                    onDismissMenus()
                                },
                                leadingIcon = {
                                    Icon(provider.kind.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        text = if (isConnected) {
                                            provider.displayName
                                        } else {
                                            stringResource(R.string.common_provider_disconnected, provider.displayName)
                                        },
                                        fontSize = 12.sp
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentChampagne,
                                    selectedLabelColor = Color.Black,
                                    labelColor = Color.White
                                )
                            )
                        }
                    }
                }

                HorizontalDivider(color = GlassBorder)
                OutlinedButton(
                    onClick = {
                        onDismissMenus()
                        onOpenSupportedDevices()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.common_supported_devices), color = Color.White, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = {
                        onDismissMenus()
                        onForceReconnect()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.common_reconnect), color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}
