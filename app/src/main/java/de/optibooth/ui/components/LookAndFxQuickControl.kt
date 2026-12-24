package de.optibooth.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraLooks
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.SkinSmoothing
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBg
import de.optibooth.ui.SHUTTER_SIZE
import de.optibooth.ui.SettingsTransform
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.LookAndFxQuickControl(
    /** Live view in front and idle (camera ready, no capture/countdown, no overlay). */
    canShow: Boolean,
    settings: OptiboothSettings,
    availableFrames: List<FrameOption>,
    cameraLooks: CameraLooks,
    isCompactWidth: Boolean,
    fxExpanded: Boolean,
    onToggleFxMenu: () -> Unit,
    onDismissFxMenu: () -> Unit,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    val randomLabel = stringResource(R.string.common_random)
    val summary = LookQuickControlState.pillSummary(settings, availableFrames, randomLabel, cameraLooks)

    if (isCompactWidth && fxExpanded && canShow) {
        val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(
            onDismissRequest = onDismissFxMenu,
            sheetState = sheetState,
            containerColor = SurfaceCard,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                LookAndFxPanelContent(
                    settings = settings,
                    availableFrames = availableFrames,
                    cameraLooks = cameraLooks,
                    summary = summary,
                    onUpdateSettings = onUpdateSettings
                )
            }
        }
    }

    val startPadding = if (isCompactWidth) 12.dp else 24.dp
    AnimatedVisibility(
        visible = canShow,
        enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.85f),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.85f),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .safeDrawingPadding()
            .padding(
                start = startPadding,
                bottom = if (isCompactWidth) 18.dp else 22.dp
            )
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            AnimatedVisibility(
                visible = !isCompactWidth && fxExpanded,
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.92f),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.92f)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xEB14161D),
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .padding(bottom = 10.dp)
                        .widthIn(min = 320.dp, max = 420.dp)
                        .heightIn(max = 520.dp)
                        .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        LookAndFxPanelContent(
                            settings = settings,
                            availableFrames = availableFrames,
                            cameraLooks = cameraLooks,
                            summary = summary,
                            onUpdateSettings = onUpdateSettings
                        )
                    }
                }
            }

            val pillDescription = stringResource(R.string.cd_look_quick_control)
            val panelTitle = stringResource(R.string.look_panel_title)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GlassBg,
                modifier = Modifier
                    .leftOfShutter(startPadding)
                    .heightIn(min = 48.dp)
                    .border(
                        1.dp,
                        glassBorderBrush(highlighted = summary.hasActiveCustomisation || fxExpanded),
                        RoundedCornerShape(24.dp)
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onToggleFxMenu() }
                    .semantics {
                        role = Role.Button
                        contentDescription = pillDescription
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(
                        horizontal = if (isCompactWidth) 12.dp else 16.dp,
                        vertical = 10.dp
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (summary.hasActiveCustomisation || fxExpanded) AccentChampagne else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(18.dp)
                    )
                    if (!isCompactWidth) {
                        Spacer(modifier = Modifier.width(8.dp))
                        val pillLabel = buildList {
                            summary.lookLabel?.let { add(stringResource(it)) }
                            summary.frameLabel?.let { add(it) }
                        }.joinToString(" · ").ifEmpty { panelTitle }
                        Text(
                            text = pillLabel,
                            color = if (summary.hasActiveCustomisation) AccentChampagne else Color.White.copy(alpha = 0.95f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (fxExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                            contentDescription = null,
                            tint = AccentChampagne,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Long look/frame/template names must not cover the shutter: they end in an ellipsis instead. */
private fun Modifier.leftOfShutter(start: Dp): Modifier = layout { measurable, constraints ->
    val maxWidth = LookQuickControlState.pillMaxWidth(
        available = constraints.maxWidth,
        start = start.roundToPx(),
        clearance = (SHUTTER_SIZE / 2 + 12.dp).roundToPx()
    )
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxWidth))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookAndFxPanelContent(
    settings: OptiboothSettings,
    availableFrames: List<FrameOption>,
    cameraLooks: CameraLooks,
    summary: LookQuickControlState.PillSummary,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = AccentChampagne,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.look_panel_title),
                color = AccentChampagne,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (summary.hasActiveCustomisation) {
            TextButton(
                onClick = { onUpdateSettings(LookQuickControlState::resetSettings) }
            ) {
                Text(stringResource(R.string.common_reset), color = TextSecondary, fontSize = 12.sp)
            }
        }
    }

    Spacer(modifier = Modifier.height(10.dp))
    SectionHeader(icon = Icons.Rounded.Palette, title = stringResource(R.string.common_photo_look))
    Spacer(modifier = Modifier.height(6.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val cameraLook = LookQuickControlState.activeCameraLook(settings, cameraLooks)
        PhotoLook.entries.forEach { look ->
            LookChip(
                label = stringResource(look.labelRes),
                selected = settings.photoLook == look && cameraLook == null,
                onClick = { onUpdateSettings { s -> LookQuickControlState.withPhotoLook(s, look) } }
            )
        }
        val fromCamera = stringResource(R.string.cd_look_from_camera)
        LookQuickControlState.cameraLookChoices(cameraLooks).forEach { look ->
            LookChip(
                label = stringResource(look.labelRes),
                selected = cameraLook == look,
                onClick = { onUpdateSettings { s -> LookQuickControlState.withCameraLook(s, look) } },
                leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = fromCamera, modifier = Modifier.size(16.dp)) }
            )
        }
    }

    if (cameraLooks.skin.isNotEmpty()) {
        Spacer(modifier = Modifier.height(12.dp))
        SectionHeader(icon = Icons.Rounded.Face, title = stringResource(R.string.look_skin))
        Spacer(modifier = Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            cameraLooks.skin.forEachIndexed { i, level ->
                SegmentedButton(
                    selected = (settings.skinSmoothing ?: SkinSmoothing.OFF) == level,
                    onClick = { onUpdateSettings { s -> s.copy(skinSmoothing = level) } },
                    shape = SegmentedButtonDefaults.itemShape(i, cameraLooks.skin.size),
                    icon = {},
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = AccentChampagne,
                        activeContentColor = Color.Black,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = Color.White
                    ),
                    label = { Text(stringResource(level.labelRes), fontSize = 12.sp, maxLines = 1) }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Spacer(modifier = Modifier.height(12.dp))

    SectionHeader(icon = Icons.Rounded.FilterFrames, title = stringResource(R.string.common_frame))
    Spacer(modifier = Modifier.height(6.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LookQuickControlState.quickControlFrames(
            availableFrames,
            noneLabel = stringResource(R.string.common_none),
            randomLabel = stringResource(R.string.common_random)
        ).forEach { frame ->
            val selected = settings.selectedFrameId == frame.id
            FilterChip(
                selected = selected,
                onClick = { onUpdateSettings { s -> s.copy(selectedFrameId = frame.id) } },
                leadingIcon = {
                    Icon(
                        imageVector = frameChipIcon(frame.id),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(frame.label, fontSize = 12.sp) },
                modifier = Modifier.heightIn(min = 44.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AccentChampagne,
                    selectedLabelColor = Color.Black,
                    selectedLeadingIconColor = Color.Black,
                    labelColor = Color.White,
                    iconColor = Color.White.copy(alpha = 0.85f)
                )
            )
        }
    }
}

@Composable
private fun LookChip(label: String, selected: Boolean, onClick: () -> Unit, leadingIcon: (@Composable () -> Unit)? = null) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = leadingIcon,
        label = { Text(label, fontSize = 12.sp) },
        modifier = Modifier.heightIn(min = 44.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AccentChampagne,
            selectedLabelColor = Color.Black,
            selectedLeadingIconColor = Color.Black,
            labelColor = Color.White,
            iconColor = Color.White.copy(alpha = 0.85f)
        )
    )
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            color = TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun frameChipIcon(frameId: String): ImageVector = when (frameId) {
    LookQuickControlState.NO_FRAME_ID -> Icons.Rounded.VisibilityOff
    LookQuickControlState.RANDOM_FRAME_ID -> Icons.Rounded.Shuffle
    else -> Icons.Rounded.FilterFrames
}
