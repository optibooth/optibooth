package de.optibooth.ui.components


import de.optibooth.ui.BoothMotion
import de.optibooth.ui.StatusRed
import de.optibooth.ui.asString
import de.optibooth.ui.UiText
import androidx.compose.material.icons.rounded.SdCardAlert
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import de.optibooth.ui.OptionDropdownRow
import de.optibooth.camera.FocusProblem
import kotlinx.collections.immutable.ImmutableSet
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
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
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.GlassIconPill
import de.optibooth.ui.StatusPill
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush

@Composable
fun BoxScope.TopStatusAndQuickMenu(
    cameraState: CameraState,
    /** The connected model has not been checked on real hardware. */
    untestedCamera: Boolean,
    focusProblems: ImmutableSet<FocusProblem>,
    health: CameraHealth,
    storageWarning: UiText?,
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
            warning = health.warnings.isNotEmpty() || focusProblems.isNotEmpty() || storageWarning != null,
            onClick = onToggleStatusMenu,
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(min = 96.dp)
                .padding(end = if (isCompactWidth) 8.dp else 12.dp)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 6.dp else 10.dp)) {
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
                checked = isMirrored,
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
        enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 0.94f, animationSpec = BoothMotion.quick()),
        exit = fadeOut(BoothMotion.quick()) + scaleOut(targetScale = 0.94f),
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
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (cameraPicker.hasChoice) {
                        CameraDropdown(
                            cameraPicker = cameraPicker,
                            showTitle = false,
                            onSelect = {
                                onSelectCamera(it)
                                onDismissMenus()
                            }
                        )
                    } else {
                        Text(
                            text = cameraPicker.active?.displayName ?: stringResource(R.string.common_camera),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (untestedCamera) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Science, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.camera_untested), color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                    storageWarning?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.SdCardAlert, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(it.asString(), color = Color.White, fontSize = 12.sp)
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

/** Camera choice as a drop-down; shared by the quick menu and the settings. */
@Composable
internal fun CameraDropdown(cameraPicker: CameraPickerState, showTitle: Boolean = true, onSelect: (String) -> Unit) {
    OptionDropdownRow(
        title = stringResource(R.string.common_camera),
        options = cameraPicker.selectable,
        selected = cameraPicker.selectable.firstOrNull { it.active },
        optionLabel = {
            if (it.connected) it.info.displayName else stringResource(R.string.common_provider_disconnected, it.info.displayName)
        },
        onSelect = { onSelect(it.info.id) },
        enabled = cameraPicker.selectable.any { !it.active },
        showTitle = showTitle,
        optionIcon = { it.info.kind.icon }
    )
}
