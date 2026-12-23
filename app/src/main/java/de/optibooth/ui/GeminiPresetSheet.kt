package de.optibooth.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.AiPreset
import de.optibooth.ui.components.ConfirmDeleteDialog
import de.optibooth.ui.components.inertUnderModal
import de.optibooth.ui.components.modalScrim
import de.optibooth.ui.components.modalSurface
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GeminiPresetSheet(
    file: File,
    presets: List<AiPreset>,
    onLaunch: (prompt: String, preferGeminiApp: Boolean) -> Unit,
    onSavePreset: (AiPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPresetId by remember { mutableStateOf(presets.firstOrNull()?.id) }
    val selectedPreset = presets.firstOrNull { it.id == selectedPresetId } ?: presets.firstOrNull()
    var promptText by remember(selectedPreset?.id) { mutableStateOf(selectedPreset?.prompt ?: "") }
    var editingPresetMode by remember { mutableStateOf<String?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftPrompt by remember { mutableStateOf("") }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var pendingPresetDelete by remember { mutableStateOf<AiPreset?>(null) }
    pendingPresetDelete?.let { preset ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.preset_delete_confirm_title, preset.name),
            onConfirm = {
                pendingPresetDelete = null
                onDeletePreset(preset.id)
            },
            onDismiss = { pendingPresetDelete = null }
        )
    }
    var pendingActionAfterDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }

    val hasUnsavedPromptEdit = selectedPreset != null && promptText.trim() != selectedPreset.prompt.trim()
    val hasUnsavedFormEdit = editingPresetMode != null && (
        if (editingPresetMode == "new") {
            draftName.isNotBlank() || draftPrompt.isNotBlank()
        } else {
            val orig = presets.firstOrNull { it.id == editingPresetMode }
            orig != null && (draftName.trim() != orig.name.trim() || draftPrompt.trim() != orig.prompt.trim())
        }
    )
    val hasUnsavedChanges = hasUnsavedPromptEdit || hasUnsavedFormEdit

    fun requestActionWithGuard(action: () -> Unit) {
        if (hasUnsavedChanges) {
            pendingActionAfterDiscard = action
            showUnsavedDialog = true
        } else {
            action()
        }
    }

    // Back runs through the unsaved-changes guard like the close button does.
    BackHandler {
        if (showUnsavedDialog) showUnsavedDialog = false else requestActionWithGuard(onDismiss)
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = AccentChampagne,
        unfocusedBorderColor = GlassBorder,
        focusedLabelColor = AccentChampagne,
        unfocusedLabelColor = Color.White.copy(alpha = 0.6f)
    )

    val sheetTitle = stringResource(R.string.preset_sheet_title)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().modalScrim { requestActionWithGuard(onDismiss) })
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 620.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                .modalSurface(sheetTitle)
        ) {
            Column(
                modifier = Modifier
                    .inertUnderModal(showUnsavedDialog)
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState())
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
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = sheetTitle,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(onClick = { requestActionWithGuard(onDismiss) }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPreset?.id == preset.id,
                            onClick = {
                                if (selectedPreset?.id != preset.id) {
                                    requestActionWithGuard {
                                        selectedPresetId = preset.id
                                        promptText = preset.prompt
                                        editingPresetMode = null
                                    }
                                }
                            },
                            label = { Text(preset.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentChampagne,
                                selectedLabelColor = Color.Black,
                                labelColor = Color.White
                            )
                        )
                    }
                    if (selectedPreset != null) {
                        OutlinedButton(onClick = {
                            editingPresetMode = selectedPreset.id
                            draftName = selectedPreset.name
                            draftPrompt = promptText
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.preset_edit), color = AccentChampagne, fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(onClick = {
                        editingPresetMode = "new"
                        draftName = ""
                        draftPrompt = promptText
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.preset_new), color = AccentChampagne, fontSize = 12.sp)
                    }
                }

                if (editingPresetMode != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, AccentChampagne.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(
                                    if (editingPresetMode == "new") R.string.preset_form_title_new else R.string.preset_form_title_edit
                                ),
                                color = AccentChampagne,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = draftName,
                                onValueChange = { draftName = it },
                                label = { Text(stringResource(R.string.preset_name_label)) },
                                singleLine = true,
                                colors = textFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = draftPrompt,
                                onValueChange = { draftPrompt = it },
                                label = { Text(stringResource(R.string.preset_prompt_label)) },
                                minLines = 2,
                                maxLines = 4,
                                colors = textFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (draftName.isNotBlank() && draftPrompt.isNotBlank()) {
                                            val saved = if (editingPresetMode == "new") {
                                                AiPreset(name = draftName.trim(), prompt = draftPrompt.trim())
                                            } else {
                                                AiPreset(id = editingPresetMode!!, name = draftName.trim(), prompt = draftPrompt.trim())
                                            }
                                            onSavePreset(saved)
                                            selectedPresetId = saved.id
                                            promptText = saved.prompt
                                            editingPresetMode = null
                                        }
                                    },
                                    enabled = draftName.isNotBlank() && draftPrompt.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                                ) {
                                    Text(stringResource(R.string.preset_save))
                                }
                                OutlinedButton(onClick = { editingPresetMode = null }) {
                                    Text(stringResource(R.string.common_cancel), color = Color.White)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text(stringResource(R.string.preset_active_prompt_label)) },
                    minLines = 3,
                    maxLines = 5,
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasUnsavedPromptEdit) {
                    val presetToUpdate = selectedPreset
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.preset_unsaved_prompt),
                            color = AccentChampagne,
                            fontSize = 12.sp
                        )
                        OutlinedButton(onClick = {
                            if (promptText.isNotBlank()) {
                                onSavePreset(presetToUpdate.copy(prompt = promptText.trim()))
                            }
                        }) {
                            Text(stringResource(R.string.preset_save_into, presetToUpdate.name), color = AccentChampagne, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onLaunch(promptText, true) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.preset_launch_gemini), fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onLaunch(promptText, false) },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.preset_choose_app), color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activePreset = presets.firstOrNull { it.id == selectedPresetId }
                    if (activePreset != null && presets.size > 1) {
                        OutlinedButton(onClick = { pendingPresetDelete = activePreset }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.preset_delete), color = StatusRed, fontSize = 12.sp)
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    OutlinedButton(onClick = { onLaunch("", false) }) {
                        Text(stringResource(R.string.preset_share_image_only), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }
        }

        if (showUnsavedDialog) {
            UnsavedChangesDialog(
                onSaveAndProceed = {
                    if (hasUnsavedFormEdit && draftName.isNotBlank() && draftPrompt.isNotBlank()) {
                        val saved = if (editingPresetMode == "new") {
                            AiPreset(name = draftName.trim(), prompt = draftPrompt.trim())
                        } else {
                            AiPreset(id = editingPresetMode!!, name = draftName.trim(), prompt = draftPrompt.trim())
                        }
                        onSavePreset(saved)
                        editingPresetMode = null
                    } else if (hasUnsavedPromptEdit && promptText.isNotBlank()) {
                        onSavePreset(selectedPreset.copy(prompt = promptText.trim()))
                    }
                    showUnsavedDialog = false
                    pendingActionAfterDiscard?.invoke()
                    pendingActionAfterDiscard = null
                },
                onDiscardAndProceed = {
                    showUnsavedDialog = false
                    editingPresetMode = null
                    pendingActionAfterDiscard?.invoke()
                    pendingActionAfterDiscard = null
                },
                onCancel = {
                    showUnsavedDialog = false
                    pendingActionAfterDiscard = null
                }
            )
        }
    }
}

@Composable
internal fun UnsavedChangesDialog(
    onSaveAndProceed: () -> Unit,
    onDiscardAndProceed: () -> Unit,
    onCancel: () -> Unit
) {
    val title = stringResource(R.string.preset_unsaved_title)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().modalScrim(onCancel))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SurfaceCard,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 440.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(20.dp))
                .modalSurface(title)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = title,
                    color = AccentChampagne,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.preset_unsaved_message),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onCancel) {
                        Text(stringResource(R.string.common_cancel), color = Color.White)
                    }
                    OutlinedButton(onClick = onDiscardAndProceed) {
                        Text(stringResource(R.string.common_discard), color = StatusRed)
                    }
                    Button(
                        onClick = onSaveAndProceed,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}
