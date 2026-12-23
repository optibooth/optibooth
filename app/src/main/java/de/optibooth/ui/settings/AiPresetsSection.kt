package de.optibooth.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.AiPreset
import androidx.compose.material.icons.Icons
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SettingsSectionCard
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.components.ConfirmDeleteDialog
import de.optibooth.ui.components.icon
import de.optibooth.ui.text

/** Prompts offered when a photo is sent to Gemini. The draft lives in the overlay (unsaved-changes guard). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiPresetsSection(
    aiPresets: List<AiPreset>,
    showPresetForm: Boolean,
    onShowPresetFormChange: (Boolean) -> Unit,
    editingPresetId: String?,
    onEditingPresetIdChange: (String?) -> Unit,
    draftPresetName: String,
    onDraftPresetNameChange: (String) -> Unit,
    draftPresetPrompt: String,
    onDraftPresetPromptChange: (String) -> Unit,
    textFieldColors: TextFieldColors,
    onSaveAiPreset: (AiPreset) -> Unit,
    onDeleteAiPreset: (String) -> Unit,
    onResetAiPresets: () -> Unit
) {
    var showConfirmResetDialog by remember { mutableStateOf(false) }
    var pendingPresetDelete by remember { mutableStateOf<AiPreset?>(null) }
    pendingPresetDelete?.let { preset ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.preset_delete_confirm_title, preset.name),
            onConfirm = {
                pendingPresetDelete = null
                onDeleteAiPreset(preset.id)
            },
            onDismiss = { pendingPresetDelete = null }
        )
    }

    SettingsSectionCard(
        icon = Icons.Rounded.AutoAwesome,
        title = stringResource(R.string.settings_share_section_presets),
        summary = aiPresets.size.toString()
    ) {
        aiPresets.forEachIndexed { idx, preset ->
            val isEditingThis = editingPresetId == preset.id
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEditingThis) stringResource(R.string.settings_share_preset_editing, preset.name) else preset.name,
                        color = AccentChampagne,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = preset.prompt,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    IconButton(onClick = {
                        onEditingPresetIdChange(preset.id)
                        onDraftPresetNameChange(preset.name)
                        onDraftPresetPromptChange(preset.prompt)
                        onShowPresetFormChange(true)
                    }) {
                        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.preset_form_title_edit), tint = AccentChampagne, modifier = Modifier.size(18.dp))
                    }
                    if (aiPresets.size > 1) {
                        IconButton(onClick = {
                            if (editingPresetId == preset.id) {
                                onEditingPresetIdChange(null)
                                onDraftPresetNameChange("")
                                onDraftPresetPromptChange("")
                            }
                            pendingPresetDelete = preset
                        }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.common_delete), tint = StatusRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (idx < aiPresets.lastIndex) {
                HorizontalDivider(color = GlassBorder)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                if (!showPresetForm) {
                    onEditingPresetIdChange(null)
                    onDraftPresetNameChange("")
                    onDraftPresetPromptChange("")
                }
                onShowPresetFormChange(!showPresetForm)
            }) {
                Text(
                    text = if (showPresetForm && editingPresetId == null) {
                        stringResource(R.string.settings_share_preset_form_close)
                    } else {
                        stringResource(R.string.settings_share_preset_new_button)
                    },
                    color = AccentChampagne,
                    fontSize = 12.sp
                )
            }
            OutlinedButton(onClick = { showConfirmResetDialog = true }) {
                Text(
                    text = stringResource(R.string.settings_share_preset_defaults),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp
                )
            }
        }

        AnimatedVisibility(visible = showPresetForm || editingPresetId != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (editingPresetId != null) {
                            stringResource(R.string.preset_form_title_edit)
                        } else {
                            stringResource(R.string.preset_new)
                        },
                        color = AccentChampagne,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = draftPresetName,
                        onValueChange = onDraftPresetNameChange,
                        label = { Text(stringResource(R.string.preset_name_label)) },
                        singleLine = true,
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = draftPresetPrompt,
                        onValueChange = onDraftPresetPromptChange,
                        label = { Text(stringResource(R.string.preset_prompt_label)) },
                        minLines = 2,
                        maxLines = 4,
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = {
                            onEditingPresetIdChange(null)
                            onDraftPresetNameChange("")
                            onDraftPresetPromptChange("")
                            onShowPresetFormChange(false)
                        }) {
                            Text(stringResource(R.string.common_cancel), color = Color.White, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (draftPresetName.isNotBlank() && draftPresetPrompt.isNotBlank()) {
                                    val preset = if (editingPresetId != null) {
                                        AiPreset(id = editingPresetId, name = draftPresetName.trim(), prompt = draftPresetPrompt.trim())
                                    } else {
                                        AiPreset(name = draftPresetName.trim(), prompt = draftPresetPrompt.trim())
                                    }
                                    onSaveAiPreset(preset)
                                    onEditingPresetIdChange(null)
                                    onDraftPresetNameChange("")
                                    onDraftPresetPromptChange("")
                                    onShowPresetFormChange(false)
                                }
                            },
                            enabled = draftPresetName.isNotBlank() && draftPresetPrompt.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
                        ) {
                            Text(
                                stringResource(
                                    if (editingPresetId != null) R.string.common_save else R.string.settings_share_preset_add
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfirmResetDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmResetDialog = false },
            containerColor = SurfaceCard,
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.8f),
            title = { Text(stringResource(R.string.settings_share_reset_presets_title)) },
            text = { Text(stringResource(R.string.settings_share_reset_presets_text)) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmResetDialog = false
                        onEditingPresetIdChange(null)
                        onDraftPresetNameChange("")
                        onDraftPresetPromptChange("")
                        onShowPresetFormChange(false)
                        onResetAiPresets()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.common_reset))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showConfirmResetDialog = false }) {
                    Text(stringResource(R.string.common_cancel), color = Color.White)
                }
            }
        )
    }
}
