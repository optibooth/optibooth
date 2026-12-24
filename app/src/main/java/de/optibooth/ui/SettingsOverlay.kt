package de.optibooth.ui

import de.optibooth.camera.CameraHealth
import de.optibooth.camera.FocusProblem
import kotlinx.collections.immutable.ImmutableSet
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.AiPreset
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.components.modalScrim
import de.optibooth.ui.components.modalSurface
import de.optibooth.ui.settings.AiPresetsSection
import de.optibooth.ui.settings.AttractModeSection
import de.optibooth.ui.settings.CameraSettingsTab
import de.optibooth.ui.settings.CaptureSettingsTab
import de.optibooth.ui.settings.EventProfilesSection
import de.optibooth.ui.settings.FramesSettingsTab
import de.optibooth.ui.settings.ShareSettingsTab
import de.optibooth.ui.settings.SystemSettingsTab

private val SETTINGS_MAX_WIDTH = 1120.dp
private val SETTINGS_MAX_HEIGHT = 1100.dp

/** Most used first; everything technical is in the last two. */
private enum class SettingsTab(@StringRes val label: Int, val icon: ImageVector) {
    EVENT(R.string.settings_tab_event, Icons.Rounded.Celebration),
    CAPTURE(R.string.settings_tab_capture, Icons.Rounded.Timer),
    FRAMES(R.string.common_frame, Icons.Rounded.FilterFrames),
    SHARE(R.string.settings_tab_share, Icons.Rounded.QrCode2),
    CAMERA(R.string.common_camera, Icons.Rounded.CameraAlt),
    SYSTEM(R.string.settings_tab_system, Icons.Rounded.AdminPanelSettings)
}

@Composable
internal fun SettingsOverlay(
    settings: OptiboothSettings,
    cameraPicker: CameraPickerState,
    availableFrames: List<FrameOption>,
    aiPresets: List<AiPreset>,
    serverIp: String?,
    frameUploadQr: Bitmap?,
    frameUploadUrl: String?,
    galleryQr: Bitmap?,
    galleryUrl: String?,
    remoteTriggerQr: Bitmap?,
    remoteTriggerUrl: String?,
    exposureSummary: String?,
    savedCount: Int,
    storageUsageBytes: Long?,
    ptpDiagnosticsText: String?,
    canShareDiagnostics: Boolean,
    onUpdate: (SettingsTransform) -> Unit,
    onRenewRemoteTriggerLink: () -> Unit,
    guestWifi: GuestWifiUiState,
    wallQr: Bitmap?,
    wallUrl: String?,
    onRenewFrameUploadLink: () -> Unit,
    onRevokeAllLinks: () -> Unit,
    onRenewWallLink: () -> Unit,
    onRetryHotspot: () -> Unit,
    profiles: de.optibooth.settings.EventProfilesState,
    exposureControls: de.optibooth.camera.ExposureState?,
    focusProblems: ImmutableSet<FocusProblem>,
    cameraHealth: CameraHealth,
    canBurst: Boolean,
    systemStatus: SystemStatus?,
    onAction: (OptiboothAction) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onDeleteCustomOverlay: (String) -> Unit,
    onSaveAiPreset: (AiPreset) -> Unit,
    onDeleteAiPreset: (String) -> Unit,
    onResetAiPresets: () -> Unit,
    onForceReconnect: () -> Unit,
    onOpenPtpDiagnostics: () -> Unit,
    onClosePtpDiagnostics: () -> Unit,
    onOpenSupportedDevices: () -> Unit,
    onDeleteAllPhotos: () -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onAdjustFrame: (String) -> Unit,
    onSetAdminPin: (String?) -> Unit,
    onClose: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(SettingsTab.EVENT) }
    var showPresetForm by remember { mutableStateOf(false) }
    var editingPresetId by remember { mutableStateOf<String?>(null) }
    var draftPresetName by remember { mutableStateOf("") }
    var draftPresetPrompt by remember { mutableStateOf("") }
    var showUnsavedGuard by remember { mutableStateOf(false) }

    val origEditingPreset = editingPresetId?.let { id -> aiPresets.firstOrNull { it.id == id } }
    val hasUnsavedPresetChanges = if (origEditingPreset != null) {
        draftPresetName.trim() != origEditingPreset.name.trim() ||
            draftPresetPrompt.trim() != origEditingPreset.prompt.trim()
    } else {
        draftPresetName.isNotBlank() || draftPresetPrompt.isNotBlank()
    }

    fun requestCloseSettings() {
        if (hasUnsavedPresetChanges) {
            showUnsavedGuard = true
        } else {
            onClose()
        }
    }

    BackHandler {
        when {
            showUnsavedGuard -> showUnsavedGuard = false
            showPresetForm || editingPresetId != null -> {
                if (hasUnsavedPresetChanges) {
                    showUnsavedGuard = true
                } else {
                    editingPresetId = null
                    draftPresetName = ""
                    draftPresetPrompt = ""
                    showPresetForm = false
                }
            }
            ptpDiagnosticsText != null -> onClosePtpDiagnostics()
            else -> requestCloseSettings()
        }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = AccentChampagne,
        unfocusedBorderColor = GlassBorder,
        focusedLabelColor = AccentChampagne,
        unfocusedLabelColor = Color.White.copy(alpha = 0.6f)
    )

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = AccentChampagne,
        selectedLabelColor = Color.Black,
        selectedLeadingIconColor = Color.Black,
        labelColor = Color.White,
        iconColor = AccentChampagne
    )

    val settingsTitle = stringResource(R.string.common_settings)

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.74f))
                .modalScrim(onDismiss = { requestCloseSettings() })
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            // Window size classes (M3): compact width -> top tabs; compact width or height ->
            // full-screen sheet; otherwise a large floating dialog that scales with the window.
            val isCompactWidth = maxWidth < 600.dp
            val isCompactHeight = maxHeight < 480.dp
            val isFullScreen = isCompactWidth || isCompactHeight

            Surface(
                shape = if (isFullScreen) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp),
                color = SurfaceCard,
                modifier = Modifier
                    .then(
                        if (isFullScreen) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier
                                .padding(if (maxWidth < 840.dp) 16.dp else 24.dp)
                                .widthIn(max = SETTINGS_MAX_WIDTH)
                                .heightIn(max = SETTINGS_MAX_HEIGHT)
                                .fillMaxSize()
                                .border(1.dp, glassBorderBrush(), RoundedCornerShape(24.dp))
                        }
                    )
                    .modalSurface(settingsTitle)
            ) {
                Column(modifier = Modifier.padding(if (isFullScreen) 14.dp else 20.dp)) {
                    // Pinned Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                tint = AccentChampagne,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = settingsTitle,
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!exposureSummary.isNullOrBlank() && !isCompactWidth) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AccentChampagne.copy(alpha = 0.14f),
                                    modifier = Modifier.border(1.dp, AccentChampagne.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                ) {
                                    Text(
                                        text = exposureSummary,
                                        color = AccentChampagne,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            IconButton(onClick = { requestCloseSettings() }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                            }
                        }
                    }

                    if (isCompactWidth) {
                        Spacer(modifier = Modifier.height(6.dp))
                        SecondaryScrollableTabRow(
                            selectedTabIndex = selectedTab.ordinal,
                            containerColor = SurfaceDark,
                            contentColor = AccentChampagne,
                            edgePadding = 4.dp,
                            indicator = {
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(selectedTab.ordinal),
                                    color = AccentChampagne
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                        ) {
                            SettingsTab.entries.forEach { tab ->
                                val isSelected = selectedTab == tab
                                Tab(
                                    selected = isSelected,
                                    onClick = { selectedTab = tab },
                                    text = {
                                        Text(
                                            text = stringResource(tab.label),
                                            color = if (isSelected) AccentChampagne else TextSecondary,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = null,
                                            tint = if (isSelected) AccentChampagne else TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = GlassBorder)
                    }

                    // Body: NavigationRail (Expanded) + Scrollable Tab Content
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = true)
                            .fillMaxWidth()
                    ) {
                        if (!isCompactWidth) {
                            NavigationRail(
                                containerColor = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    // short windows (landscape phone / split screen): rail scrolls
                                    .verticalScroll(rememberScrollState())
                                    .padding(top = 8.dp, end = 8.dp)
                            ) {
                                SettingsTab.entries.forEach { tab ->
                                    val isSelected = selectedTab == tab
                                    NavigationRailItem(
                                        selected = isSelected,
                                        onClick = { selectedTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = tab.icon,
                                                contentDescription = stringResource(tab.label),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(tab.label),
                                                fontSize = 12.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = Color.Black,
                                            selectedTextColor = AccentChampagne,
                                            indicatorColor = AccentChampagne,
                                            unselectedIconColor = TextSecondary,
                                            unselectedTextColor = TextSecondary
                                        )
                                    )
                                }
                            }
                            VerticalDivider(color = GlassBorder, modifier = Modifier.padding(end = 16.dp))
                        }

                        // Every tab starts at its top instead of the scroll offset of the previous one.
                        val scroll = key(selectedTab) { rememberScrollState() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(scroll)
                                .padding(top = if (isCompactWidth) 0.dp else 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (selectedTab) {
                                SettingsTab.EVENT -> {
                                    EventProfilesSection(
                                        settings = settings,
                                        profiles = profiles,
                                        textFieldColors = textFieldColors,
                                        onAction = onAction
                                    )
                                    AttractModeSection(settings = settings, onUpdate = onUpdate)
                                }

                                SettingsTab.CAPTURE -> CaptureSettingsTab(
                                    settings = settings,
                                    canBurst = canBurst,
                                    chipColors = chipColors,
                                    onUpdate = onUpdate
                                )

                                SettingsTab.FRAMES -> FramesSettingsTab(
                                    settings = settings,
                                    availableFrames = availableFrames,
                                    chipColors = chipColors,
                                    textFieldColors = textFieldColors,
                                    onUpdate = onUpdate,
                                    onPickCustomOverlay = onPickCustomOverlay,
                                    onDeleteCustomOverlay = onDeleteCustomOverlay,
                                    onLoadFramePreview = onLoadFramePreview,
                                    onAdjustFrame = onAdjustFrame
                                )

                                SettingsTab.SHARE -> {
                                    ShareSettingsTab(
                                        settings = settings,
                                        serverIp = serverIp,
                                        frameUploadQr = frameUploadQr,
                                        frameUploadUrl = frameUploadUrl,
                                        galleryQr = galleryQr,
                                        galleryUrl = galleryUrl,
                                        remoteTriggerQr = remoteTriggerQr,
                                        remoteTriggerUrl = remoteTriggerUrl,
                                        onRenewRemoteTriggerLink = onRenewRemoteTriggerLink,
                                        guestWifi = guestWifi,
                                        wallQr = wallQr,
                                        wallUrl = wallUrl,
                                        onRenewFrameUploadLink = onRenewFrameUploadLink,
                                        onRevokeAllLinks = onRevokeAllLinks,
                                        onRenewWallLink = onRenewWallLink,
                                        onRetryHotspot = onRetryHotspot,
                                        textFieldColors = textFieldColors,
                                        onUpdate = onUpdate
                                    )
                                    AiPresetsSection(
                                        aiPresets = aiPresets,
                                        showPresetForm = showPresetForm,
                                        onShowPresetFormChange = { showPresetForm = it },
                                        editingPresetId = editingPresetId,
                                        onEditingPresetIdChange = { editingPresetId = it },
                                        draftPresetName = draftPresetName,
                                        onDraftPresetNameChange = { draftPresetName = it },
                                        draftPresetPrompt = draftPresetPrompt,
                                        onDraftPresetPromptChange = { draftPresetPrompt = it },
                                        textFieldColors = textFieldColors,
                                        onSaveAiPreset = onSaveAiPreset,
                                        onDeleteAiPreset = onDeleteAiPreset,
                                        onResetAiPresets = onResetAiPresets
                                    )
                                }

                                SettingsTab.CAMERA -> CameraSettingsTab(
                                    settings = settings,
                                    cameraPicker = cameraPicker,
                                    onSelectCamera = { onAction(OptiboothAction.SelectCamera(it)) },
                                    ptpDiagnosticsText = ptpDiagnosticsText,
                                    canShareDiagnostics = canShareDiagnostics,
                                    exposure = exposureControls,
                                    focusProblems = focusProblems,
                                    health = cameraHealth,
                                    onSetExposure = { p, v -> onAction(OptiboothAction.SetExposure(p, v)) },
                                    chipColors = chipColors,
                                    onUpdate = onUpdate,
                                    onForceReconnect = onForceReconnect,
                                    onOpenPtpDiagnostics = onOpenPtpDiagnostics,
                                    onClosePtpDiagnostics = onClosePtpDiagnostics,
                                    onShareDiagnostics = { onAction(OptiboothAction.SharePtpDiagnostics) },
                                    onOpenSupportedDevices = onOpenSupportedDevices
                                )

                                SettingsTab.SYSTEM -> SystemSettingsTab(
                                    settings = settings,
                                    systemStatus = systemStatus,
                                    savedCount = savedCount,
                                    storageUsageBytes = storageUsageBytes,
                                    onUpdate = onUpdate,
                                    onSetAdminPin = onSetAdminPin,
                                    onDeleteAllPhotos = onDeleteAllPhotos,
                                    onAction = onAction
                                )
                            }
                        }
                    }

                    // Pinned footer; dropped on short windows (close button in the header remains).
                    if (!isCompactHeight) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = GlassBorder)
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (serverIp != null && settings.httpShareEnabled) {
                                    stringResource(R.string.settings_footer_qr_active, serverIp)
                                } else {
                                    ""
                                },
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Button(
                                onClick = { requestCloseSettings() },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Text(stringResource(R.string.common_done), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (showUnsavedGuard) {
                UnsavedChangesDialog(
                    onSaveAndProceed = {
                        if (draftPresetName.isNotBlank() && draftPresetPrompt.isNotBlank()) {
                            val preset = if (editingPresetId != null) {
                                AiPreset(id = editingPresetId!!, name = draftPresetName.trim(), prompt = draftPresetPrompt.trim())
                            } else {
                                AiPreset(name = draftPresetName.trim(), prompt = draftPresetPrompt.trim())
                            }
                            onSaveAiPreset(preset)
                        }
                        editingPresetId = null
                        draftPresetName = ""
                        draftPresetPrompt = ""
                        showPresetForm = false
                        showUnsavedGuard = false
                        onClose()
                    },
                    onDiscardAndProceed = {
                        editingPresetId = null
                        draftPresetName = ""
                        draftPresetPrompt = ""
                        showPresetForm = false
                        showUnsavedGuard = false
                        onClose()
                    },
                    onCancel = { showUnsavedGuard = false }
                )
            }
        }
    }
}
