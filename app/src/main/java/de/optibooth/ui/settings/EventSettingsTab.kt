package de.optibooth.ui.settings

import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene
import de.optibooth.settings.BoothStyle
import de.optibooth.ui.captureModeIcon
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import de.optibooth.settings.CollageChoice
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.settings.isMosaic
import de.optibooth.ui.components.CollageColorChoice
import de.optibooth.ui.components.MosaicTilesChoice
import de.optibooth.ui.components.CollageStyleChoice
import de.optibooth.settings.CaptureMode
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import de.optibooth.ui.OptionDropdownRow
import de.optibooth.ui.SettingsTransform

import de.optibooth.ui.components.RevealedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.optibooth.ui.components.BoomerangLengthChoice
import de.optibooth.R
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SurfaceElevated
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import de.optibooth.settings.EventProfile
import de.optibooth.settings.EventProfileArchive
import de.optibooth.settings.EventProfilesState
import de.optibooth.settings.EventSettings
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.components.ConfirmDeleteDialog

/** Idle delays offered for the attract slideshow (seconds). */
internal val ATTRACT_IDLE_CHOICES = listOf(15, 30, 60, 120, 300)

/** Seconds without a touch until the choices of guests are reset; 0 = never. */
internal val GUEST_RESET_CHOICES = listOf(0, 30, 60, 120, 300, 600)

@Composable
internal fun AttractModeSection(settings: OptiboothSettings, onUpdate: (SettingsTransform) -> Unit) {
    SettingsSectionCard(
        icon = Icons.Rounded.Slideshow,
        title = stringResource(R.string.settings_attract_section),
        summary = if (settings.attractModeEnabled) {
            stringResource(R.string.settings_attract_summary, attractIdleLabel(settings.attractIdleSec))
        } else {
            stringResource(R.string.common_off)
        }
    ) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_attract),
            subtitle = stringResource(R.string.settings_attract_hint),
            checked = settings.attractModeEnabled,
            onCheckedChange = { onUpdate { s -> s.copy(attractModeEnabled = it) } }
        )
        RevealedContent(visible = settings.attractModeEnabled) {
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            OptionDropdownRow(
                title = stringResource(R.string.settings_attract_idle),
                options = ATTRACT_IDLE_CHOICES,
                selected = ATTRACT_IDLE_CHOICES.minBy { kotlin.math.abs(it - settings.attractIdleSec) },
                optionLabel = { attractIdleLabel(it) },
                onSelect = { onUpdate { s -> s.copy(attractIdleSec = it) } }
            )
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            AttractSceneChoice(settings.attractScenes) { onUpdate { s -> s.copy(attractScenes = it) } }
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            OptionDropdownRow(
                title = stringResource(R.string.settings_attract_mood),
                options = AttractMood.entries,
                selected = settings.attractMood,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { onUpdate { s -> s.copy(attractMood = it) } },
                optionIcon = { if (it == AttractMood.CALM) Icons.Rounded.SelfImprovement else Icons.Rounded.Celebration }
            )
            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
            SettingsSwitchRow(
                title = stringResource(R.string.settings_attract_photos),
                subtitle = stringResource(
                    if (settings.attractShowPhotos) R.string.settings_attract_photos_on else R.string.settings_attract_photos_off
                ),
                checked = settings.attractShowPhotos,
                onCheckedChange = { onUpdate { s -> s.copy(attractShowPhotos = it) } }
            )
        }
    }
}

/** Any number of scenes, at least one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttractSceneChoice(chosen: Set<AttractScene>, onChoose: (Set<AttractScene>) -> Unit) {
    val scenes = chosen.ifEmpty { AttractScene.DEFAULT }
    val colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = AccentChampagne,
        selectedLabelColor = Color.Black,
        selectedLeadingIconColor = Color.Black,
        labelColor = Color.White,
        iconColor = AccentChampagne
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Text(stringResource(R.string.settings_attract_scenes), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AttractScene.entries.forEach { scene ->
                val isOn = scene in scenes
                FilterChip(
                    selected = isOn,
                    onClick = {
                        // The last one stays: without any there would be nothing to show.
                        val next = if (isOn) scenes - scene else scenes + scene
                        if (next.isNotEmpty()) onChoose(next)
                    },
                    label = { Text(stringResource(scene.labelRes)) },
                    leadingIcon = { Icon(attractSceneIcon(scene), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = colors
                )
            }
        }
    }
}

private fun attractSceneIcon(scene: AttractScene): ImageVector = when (scene) {
    AttractScene.FLOATING_PRINTS -> Icons.Rounded.PhotoLibrary
    AttractScene.MIRROR -> Icons.Rounded.AutoFixHigh
    AttractScene.PRINT_RAIN -> Icons.Rounded.Style
}

@Composable
private fun attractIdleLabel(sec: Int): String =
    if (sec < 60) stringResource(R.string.settings_attract_idle_sec, sec)
    else stringResource(R.string.settings_attract_idle_min, sec / 60)

/**
 * Event profiles: pick the event (applies look, templates, texts, timing), save the current setup
 * as a new profile, write changes back, export/import as a file (incl. own frames).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventProfilesSection(
    settings: OptiboothSettings,
    profiles: EventProfilesState,
    textFieldColors: TextFieldColors,
    onAction: (OptiboothAction) -> Unit
) {
    var nameDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDiscard by rememberSaveable { mutableStateOf<String?>(null) }
    val current = EventSettings.of(settings)
    val active = profiles.active
    val modified = active != null && profiles.isModified(active, current)

    SettingsSectionCard(icon = Icons.Rounded.Celebration, title = stringResource(R.string.settings_profiles_section)) {
        Text(
            text = stringResource(R.string.settings_profiles_intro),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
        Spacer(modifier = Modifier.padding(top = 6.dp))
        profiles.all.forEachIndexed { idx, profile ->
            ProfileRow(
                profile = profile,
                shown = profiles.settingsOf(profile, current),
                active = profile.id == profiles.activeId,
                modified = profiles.isModified(profile, current),
                onApply = { onAction(OptiboothAction.ApplyProfile(profile.id)) },
                onExport = { onAction(OptiboothAction.ExportProfile(profile.id)) },
                onRename = { renameId = profile.id; nameDialog = profile.name },
                onDiscard = { pendingDiscard = profile.id },
                onDelete = { pendingDelete = profile.id }
            )
            if (idx < profiles.all.lastIndex) HorizontalDivider(color = GlassBorder)
        }
        Spacer(modifier = Modifier.padding(top = 8.dp))
        EventTextField(settings, textFieldColors) { onAction(OptiboothAction.UpdateSettings(it)) }
        Spacer(modifier = Modifier.padding(top = 10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (modified && !active.builtIn) {
                Button(
                    onClick = { onAction(OptiboothAction.UpdateActiveProfile) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_profiles_update, active.name))
                }
            }
            if (modified) {
                OutlinedButton(onClick = { pendingDiscard = active.id }) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_profiles_discard), color = Color.White)
                }
            }
            OutlinedButton(onClick = { renameId = null; nameDialog = "" }) {
                Icon(Icons.Rounded.SaveAs, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_profiles_save_as), color = AccentChampagne)
            }
            OutlinedButton(onClick = { onAction(OptiboothAction.ImportProfile) }) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_profiles_import), color = Color.White)
            }
        }
    }

    nameDialog?.let { initial ->
        var text by rememberSaveable(initial) { mutableStateOf(initial) }
        val editing = renameId
        AlertDialog(
            onDismissRequest = { nameDialog = null },
            containerColor = SurfaceCard,
            titleContentColor = Color.White,
            title = { Text(stringResource(if (editing != null) R.string.settings_profiles_rename_title else R.string.settings_profiles_save_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(EventProfileArchive.MAX_NAME) },
                    label = { Text(stringResource(R.string.settings_profiles_name)) },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = text.isNotBlank(),
                    onClick = {
                        if (editing != null) onAction(OptiboothAction.RenameProfile(editing, text))
                        else onAction(OptiboothAction.SaveProfileAs(text))
                        nameDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { nameDialog = null }) { Text(stringResource(R.string.common_cancel), color = Color.White) }
            }
        )
    }
    pendingDiscard?.let { id ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.settings_profiles_discard_title, profiles.all.firstOrNull { it.id == id }?.name.orEmpty()),
            confirmLabel = stringResource(R.string.common_discard),
            icon = Icons.Rounded.Restore,
            onConfirm = {
                pendingDiscard = null
                onAction(OptiboothAction.DiscardProfileChanges(id))
            },
            onDismiss = { pendingDiscard = null }
        )
    }
    pendingDelete?.let { id ->
        val name = profiles.all.firstOrNull { it.id == id }?.name.orEmpty()
        ConfirmDeleteDialog(
            title = stringResource(R.string.settings_profiles_delete_title, name),
            onConfirm = {
                pendingDelete = null
                onAction(OptiboothAction.DeleteProfile(id))
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun ProfileRow(
    profile: EventProfile,
    /** Its settings including unsaved changes. */
    shown: EventSettings,
    active: Boolean,
    modified: Boolean,
    onApply: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDiscard: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = active, role = Role.RadioButton, onClick = onApply)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (active) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (active) AccentChampagne else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false) // the badges stay visible
                )
                if (profile.builtIn) ProfileBadge(stringResource(R.string.settings_profiles_builtin), AccentChampagne)
                if (modified) ProfileBadge(stringResource(R.string.settings_profiles_modified), Color(0xFFFBBF24))
            }
            Text(profileSummary(shown), color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_settings_profile_menu, profile.name), tint = Color.White)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(12.dp), containerColor = SurfaceElevated) {
                @Composable
                fun Entry(icon: ImageVector, label: String, color: Color = Color.White, onClick: () -> Unit) = DropdownMenuItem(
                    text = { Text(label, color = color) },
                    leadingIcon = { Icon(icon, contentDescription = null, tint = color) },
                    onClick = {
                        menuOpen = false
                        onClick()
                    }
                )
                if (modified) Entry(Icons.Rounded.Restore, stringResource(R.string.settings_profiles_discard), onClick = onDiscard)
                Entry(Icons.Rounded.IosShare, stringResource(R.string.settings_profiles_export), onClick = onExport)
                if (!profile.builtIn) {
                    Entry(Icons.Rounded.Edit, stringResource(R.string.settings_profiles_rename), onClick = onRename)
                    Entry(Icons.Rounded.DeleteOutline, stringResource(R.string.common_delete), StatusRed, onDelete)
                }
            }
        }
    }
}

@Composable
private fun ProfileBadge(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.16f), modifier = Modifier.padding(start = 8.dp)) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun profileSummary(s: EventSettings): String =
    listOf(stringResource(s.captureMode.labelRes), stringResource(s.photoLook.labelRes), s.frameText)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

/** Where guests start: the template to begin with, and whether their own choices last. */
@Composable
internal fun GuestStartSection(
    settings: OptiboothSettings,
    /** What was chosen on the booth screen instead; see [OptiboothUiState.screenStyle]. */
    screenStyle: BoothStyle?,
    onUpdate: (SettingsTransform) -> Unit
) {
    SettingsSectionCard(icon = Icons.Rounded.Groups, title = stringResource(R.string.settings_guest_start_section)) {
        OptionDropdownRow(
            title = stringResource(R.string.common_template),
            options = CollageChoice.forGuests(settings.occasion, settings.captureMode),
            selected = settings.captureMode,
            optionLabel = { stringResource(it.labelRes) },
            onSelect = { onUpdate { s -> s.copy(captureMode = it) } },
            optionIcon = ::captureModeIcon
        )
        SettingsSubLabel(stringResource(R.string.style_title))
        CollageStyleChoice(
            settings.collageLook, { onUpdate { s -> s.copy(collageStyle = it) } },
            Modifier.horizontalScroll(rememberScrollState()), dotSize = 48.dp
        )
        CollageColorChoice(settings.collageLook, { onUpdate { s -> s.copy(collageColor = it) } }, Modifier.horizontalScroll(rememberScrollState()))
        if (settings.captureMode == CaptureMode.BOOMERANG) {
            SettingsSubLabel(stringResource(R.string.boomerang_length_title))
            BoomerangLengthChoice(settings.boomerangSec, { onUpdate { s -> s.copy(boomerangSec = it) } })
        }
        if (settings.captureMode.isMosaic) MosaicTilesChoice(settings.collageLook.mosaicColumns, { onUpdate { s -> s.copy(mosaicGrid = it) } })
        HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 4.dp))
        OptionDropdownRow(
            title = stringResource(R.string.settings_guest_reset),
            options = GUEST_RESET_CHOICES,
            selected = GUEST_RESET_CHOICES.minBy { kotlin.math.abs(it - settings.guestResetSec) },
            optionLabel = { if (it == 0) stringResource(R.string.settings_guest_reset_never) else attractIdleLabel(it) },
            onSelect = { onUpdate { s -> s.copy(guestResetSec = it) } }
        )
        // Looks are chosen on the booth screen only: from here they become the start.
        if (screenStyle != null && screenStyle.applyTo(settings) != settings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_guest_style_differs),
                    color = AccentChampagne, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onUpdate(screenStyle::applyTo) }) {
                    Text(stringResource(R.string.settings_guest_style_adopt))
                }
            }
        }
    }
}
