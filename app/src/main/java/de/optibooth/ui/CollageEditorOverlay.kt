package de.optibooth.ui

import de.optibooth.ui.components.TemplateLoader
import androidx.compose.foundation.layout.Box
import de.optibooth.ui.components.reportsTouches
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import de.optibooth.ui.editor.CollageStageArea
import de.optibooth.ui.editor.EditorDiscardDialog
import de.optibooth.ui.editor.EditorInspectorPanel
import de.optibooth.ui.editor.EditorSaveChoiceDialog
import de.optibooth.ui.editor.EditorTopToolbar
import de.optibooth.ui.editor.SlotFilmstripBar
import de.optibooth.ui.editor.SlotPhotoPickerSheet

/**
 * Collage Studio entry point: layout (wide = stage + side inspector, narrow = stacked), back
 * handling and the modal layers. The building blocks live in [de.optibooth.ui.editor].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollageEditorOverlay(
    state: CollageEditorUiState,
    availableFrames: List<FrameOption>,
    onAction: (CollageEditorAction) -> Unit,
    onImportPhoto: () -> Unit,
    onPickCustomOverlay: () -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onLoadTemplatePreview: TemplateLoader
) {
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showSaveChoiceDialog by remember { mutableStateOf(false) }

    val requestClose = {
        if (state.canUndo) {
            showDiscardConfirm = true
        } else {
            onAction(CollageEditorAction.Close)
        }
    }

    val requestSave = {
        if (state.editingSourceFile != null && state.sourceSessionLoaded) {
            showSaveChoiceDialog = true
        } else {
            onAction(CollageEditorAction.SaveCollage(overwrite = false))
        }
    }

    BackHandler(enabled = state.isOpen) {
        when {
            showDiscardConfirm -> showDiscardConfirm = false
            showSaveChoiceDialog -> showSaveChoiceDialog = false
            state.showPhotoPickerForSlot != null -> onAction(CollageEditorAction.ClosePhotoPicker)
            state.swapSourceIndex != null -> onAction(CollageEditorAction.CancelSwap)
            else -> requestClose()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .safeDrawingPadding()
    ) {
        // A phone held sideways has no height for a panel below the stage.
        val isWide = maxWidth >= 840.dp || (maxWidth > maxHeight && maxWidth >= 600.dp)
        val panelWidth = minOf(380.dp, maxWidth * 0.46f)
        val isCompact = maxWidth < 600.dp
        val filledCount = state.slots.count { it.file != null }

        Column(modifier = Modifier.fillMaxSize()) {
            EditorTopToolbar(
                filledCount = filledCount,
                totalCount = state.slots.size,
                sourceSessionLoaded = state.sourceSessionLoaded,
                canUndo = state.canUndo,
                hasEmptySlot = filledCount < state.slots.size,
                canShuffle = filledCount >= 2,
                isSaving = state.isSaving,
                isCompact = isCompact,
                onAction = onAction,
                onRequestClose = requestClose,
                onRequestSave = requestSave
            )

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CollageStageArea(
                            state = state,
                            onAction = onAction,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                        SlotFilmstripBar(
                            slots = state.slots,
                            selectedIndex = state.selectedSlotIndex,
                            swapSourceIndex = state.swapSourceIndex,
                            onAction = onAction
                        )
                    }

                    EditorInspectorPanel(
                        state = state,
                        availableFrames = availableFrames,
                        isCompact = false,
                        onAction = onAction,
                        onPickCustomOverlay = onPickCustomOverlay,
                        onLoadFramePreview = onLoadFramePreview,
                        onLoadTemplatePreview = onLoadTemplatePreview,
                        modifier = Modifier
                            .width(panelWidth)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CollageStageArea(
                        state = state,
                        onAction = onAction,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    SlotFilmstripBar(
                        slots = state.slots,
                        selectedIndex = state.selectedSlotIndex,
                        swapSourceIndex = state.swapSourceIndex,
                        onAction = onAction
                    )
                    EditorInspectorPanel(
                        state = state,
                        availableFrames = availableFrames,
                        isCompact = true,
                        onAction = onAction,
                        onPickCustomOverlay = onPickCustomOverlay,
                        onLoadFramePreview = onLoadFramePreview,
                        onLoadTemplatePreview = onLoadTemplatePreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp, max = 330.dp)
                    )
                }
            }
        }

        val pickerSlot = state.showPhotoPickerForSlot
        if (pickerSlot != null) {
            val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
            ModalBottomSheet(
                onDismissRequest = { onAction(CollageEditorAction.ClosePhotoPicker) },
                sheetState = sheetState,
                containerColor = SurfaceCard,
                contentColor = Color.White
            ) {
                Box(Modifier.reportsTouches()) {
                    SlotPhotoPickerSheet(
                        slotIndex = pickerSlot,
                        sourceFiles = state.sourceFiles,
                        galleryFiles = state.galleryFiles,
                        onSelectFile = { file ->
                            onAction(CollageEditorAction.AssignPhotoToSlot(pickerSlot, file))
                        },
                        onImportPhoto = onImportPhoto
                    )
                }
            }
        }

        if (showDiscardConfirm) {
            EditorDiscardDialog(
                onDiscard = {
                    showDiscardConfirm = false
                    onAction(CollageEditorAction.Close)
                },
                onDismiss = { showDiscardConfirm = false }
            )
        }

        if (showSaveChoiceDialog) {
            EditorSaveChoiceDialog(
                onOverwrite = {
                    showSaveChoiceDialog = false
                    onAction(CollageEditorAction.SaveCollage(overwrite = true))
                },
                onSaveCopy = {
                    showSaveChoiceDialog = false
                    onAction(CollageEditorAction.SaveCollage(overwrite = false))
                },
                onDismiss = { showSaveChoiceDialog = false }
            )
        }
    }
}
