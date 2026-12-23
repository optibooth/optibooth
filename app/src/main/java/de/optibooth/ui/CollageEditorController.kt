package de.optibooth.ui

import de.optibooth.core.LogTags
import de.optibooth.core.Log
import de.optibooth.R
import androidx.annotation.StringRes
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import de.optibooth.render.BitmapCodec
import de.optibooth.render.CollageLayout
import de.optibooth.render.CollageSlotData
import de.optibooth.render.FrameAssignment
import de.optibooth.render.OverlayRenderer
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_MIN
import de.optibooth.settings.MOSAIC_GRID_MAX
import de.optibooth.settings.OptiboothSettings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import de.optibooth.collage.CollageEditorConfig
import de.optibooth.collage.CollageEditorSnapshot
import de.optibooth.collage.CollageService
import de.optibooth.collage.CollageSlotState
import de.optibooth.collage.ResolvedSource

enum class CollageEditorTab(@param:StringRes val labelRes: Int) {
    LAYOUT(R.string.editor_tab_layout),
    FRAME(R.string.editor_tab_frame),
    LOOK_FX(R.string.editor_tab_look)
}

@Immutable
data class CollageEditorUiState(
    val isOpen: Boolean = false,
    val config: CollageEditorConfig = CollageEditorConfig(),
    val slots: ImmutableList<CollageSlotState> = persistentListOf(),
    val selectedSlotIndex: Int? = null,
    val swapSourceIndex: Int? = null,
    val activeTab: CollageEditorTab = CollageEditorTab.LAYOUT,
    val showPhotoPickerForSlot: Int? = null,
    val previewBitmap: Bitmap? = null,
    val previewCanvasWidth: Int = 960,
    val previewCanvasHeight: Int = 640,
    val previewSlotRects: ImmutableList<OverlayRenderer.SlotRect> = persistentListOf(),
    val isRenderingPreview: Boolean = false,
    val isSaving: Boolean = false,
    val canUndo: Boolean = false,
    val galleryFiles: ImmutableList<File> = persistentListOf(),
    val sourceFiles: ImmutableList<File> = persistentListOf(),
    val sourceSessionLoaded: Boolean = false,
    val editingSourceFile: File? = null
)

sealed interface CollageEditorAction {
    data object Close : CollageEditorAction
    data class SelectTab(val tab: CollageEditorTab) : CollageEditorAction
    data class SelectSlot(val index: Int?) : CollageEditorAction
    data class TapCanvasNormalized(val xNorm: Float, val yNorm: Float) : CollageEditorAction
    data class OpenPhotoPicker(val slotIndex: Int) : CollageEditorAction
    data object ClosePhotoPicker : CollageEditorAction
    data class AssignPhotoToSlot(val slotIndex: Int, val file: File) : CollageEditorAction
    data class ClearSlot(val slotIndex: Int) : CollageEditorAction
    data class ToggleSlotMirror(val slotIndex: Int) : CollageEditorAction
    /** Fixed frame for one slot; [slotIndex] null = every slot (and slots added later). */
    data class SetSlotFrame(val slotIndex: Int?, val frameId: String) : CollageEditorAction
    data class StartSwapSlot(val slotIndex: Int) : CollageEditorAction
    data object CancelSwap : CollageEditorAction
    data object AutoFillFromGallery : CollageEditorAction
    data object ShuffleSlots : CollageEditorAction
    data class ChangeMode(val mode: CaptureMode) : CollageEditorAction
    data class UpdateConfig(val transform: (CollageEditorConfig) -> CollageEditorConfig) : CollageEditorAction
    data object Undo : CollageEditorAction
    data object Reset : CollageEditorAction
    data class SaveCollage(val overwrite: Boolean = false) : CollageEditorAction
}

internal class CollageEditorController(
    private val collages: CollageService,
    private val dispatchers: DispatcherProvider,
    private val scope: CoroutineScope,
    private val onSaved: (File) -> Unit,
    private val onMessage: (text: UiText, isError: Boolean) -> Unit,
    /** Wall clock for undo coalescing (injectable for tests). */
    private val clock: () -> Long = System::currentTimeMillis,
    /** The editor's slice of the screen state (detached in isolated tests). */
    val state: SubState<CollageEditorUiState> = SubState.detached(CollageEditorUiState())
) {

    private val undoStack = ArrayDeque<CollageEditorSnapshot>()
    private var initialSnapshot: CollageEditorSnapshot? = null
    private var bufferedSlots: List<CollageSlotState> = emptyList()
    private var previewJob: Job? = null
    private var saveJob: Job? = null

    /** Preview renders run one at a time; a newer request cancels (conflates) older ones. */
    private val previewDispatcher by lazy { dispatchers.default.limitedParallelism(1) }

    /** Downscaled, upright source bitmaps for previews, keyed by path + mtime + size. */
    private val previewSources = PreviewSourceCache(PREVIEW_CACHE_BYTES)

    private var lastUndoKey: String? = null
    private var lastUndoAt: Long = 0L

    fun openFromGallery(settings: OptiboothSettings, galleryFiles: List<File>, initialPhoto: File? = null) {
        undoStack.clear()
        lastUndoKey = null
        scope.launch {
            // disk IO (source listing, recipe lookups) off the main thread
            val (sources, initialSlots) = withContext(dispatchers.io) {
                buildInitialSlots(settings, galleryFiles, initialPhoto)
            }
            showFreshSession(settings, galleryFiles, sources, initialSlots)
        }
    }

    private fun buildInitialSlots(
        settings: OptiboothSettings,
        galleryFiles: List<File>,
        initialPhoto: File?
    ): Pair<List<File>, List<CollageSlotState>> {
        val initialConfig = CollageEditorConfig.fromSettings(settings, forceMultiMode = true)
        val shotCount = initialConfig.photoCount
        val frame = initialConfig.frameId
        val sources = collages.listSourcePhotos()
        val initialSlots = if (initialPhoto != null) {
            val resolved = collages.resolveCleanSource(initialPhoto)
            List(shotCount) { idx ->
                CollageSlotState(
                    index = idx,
                    file = if (idx == 0) resolved.file else null,
                    mirrored = if (idx == 0) resolved.mirrored else false,
                    frameId = frame
                )
            }
        } else {
            val pool = sources.map { ResolvedSource(it, false) }
                .ifEmpty { galleryFiles.map { collages.resolveCleanSource(it) } }
            val prefill = pool.take(shotCount)
            List(shotCount) { idx ->
                val item = prefill.getOrNull(idx)
                CollageSlotState(index = idx, file = item?.file, mirrored = item?.mirrored ?: false, frameId = frame)
            }
        }
        return sources to initialSlots
    }

    private fun showFreshSession(
        settings: OptiboothSettings,
        galleryFiles: List<File>,
        sources: List<File>,
        initialSlots: List<CollageSlotState>
    ) {
        val config = CollageEditorConfig.fromSettings(settings, forceMultiMode = true)
        val snapshot = CollageEditorSnapshot(config = config, slots = initialSlots.toImmutableList())
        initialSnapshot = snapshot
        bufferedSlots = initialSlots
        state.update {
            CollageEditorUiState(
                isOpen = true,
                config = config,
                slots = initialSlots.toImmutableList(),
                selectedSlotIndex = 0,
                galleryFiles = galleryFiles.toImmutableList(),
                sourceFiles = sources.toImmutableList(),
                sourceSessionLoaded = false,
                editingSourceFile = null,
                canUndo = false
            )
        }
        schedulePreviewRender(immediate = true)
    }

    fun openFromPhoto(
        photoFile: File,
        settings: OptiboothSettings,
        galleryFiles: List<File>
    ) {
        undoStack.clear()
        lastUndoKey = null
        scope.launch {
            val (session, sources) = withContext(dispatchers.io) {
                collages.loadCollageSession(photoFile) to collages.listSourcePhotos()
            }
            if (session != null && session.slots.isNotEmpty()) {
                val config = session.config
                val targetCount = config.photoCount
                val normalizedSlots = List(targetCount) { idx ->
                    session.slots.getOrNull(idx)?.copy(index = idx) ?: CollageSlotState(index = idx, frameId = config.frameId)
                }.toImmutableList()
                val snapshot = CollageEditorSnapshot(config = config, slots = normalizedSlots)
                initialSnapshot = snapshot
                bufferedSlots = normalizedSlots
                state.update {
                    CollageEditorUiState(
                        isOpen = true,
                        config = config,
                        slots = normalizedSlots,
                        selectedSlotIndex = 0,
                        galleryFiles = galleryFiles.toImmutableList(),
                        sourceFiles = sources.toImmutableList(),
                        sourceSessionLoaded = true,
                        editingSourceFile = photoFile,
                        canUndo = false
                    )
                }
                schedulePreviewRender(immediate = true)
            } else {
                val (fresh, initialSlots) = withContext(dispatchers.io) {
                    buildInitialSlots(settings, galleryFiles, photoFile)
                }
                showFreshSession(settings, galleryFiles, fresh, initialSlots)
            }
        }
    }

    fun refreshGalleryFiles(files: List<File>) {
        if (!state.value.isOpen) return
        scope.launch {
            val sources = withContext(dispatchers.io) { collages.listSourcePhotos() }
            state.update {
                if (!it.isOpen) it else it.copy(
                    galleryFiles = files.toImmutableList(),
                    sourceFiles = sources.toImmutableList()
                )
            }
        }
    }

    fun onAction(action: CollageEditorAction) {
        when (action) {
            CollageEditorAction.Close -> close()
            is CollageEditorAction.SelectTab -> state.update { it.copy(activeTab = action.tab) }
            is CollageEditorAction.SelectSlot -> handleSelectSlot(action.index)
            is CollageEditorAction.TapCanvasNormalized -> handleCanvasTap(action.xNorm, action.yNorm)
            is CollageEditorAction.OpenPhotoPicker -> state.update {
                it.copy(showPhotoPickerForSlot = action.slotIndex, swapSourceIndex = null)
            }
            CollageEditorAction.ClosePhotoPicker -> state.update { it.copy(showPhotoPickerForSlot = null) }
            is CollageEditorAction.AssignPhotoToSlot -> assignPhoto(action.slotIndex, action.file)
            is CollageEditorAction.ClearSlot -> clearSlot(action.slotIndex)
            is CollageEditorAction.ToggleSlotMirror -> toggleSlotMirror(action.slotIndex)
            is CollageEditorAction.SetSlotFrame -> setSlotFrame(action.slotIndex, action.frameId)
            is CollageEditorAction.StartSwapSlot -> state.update {
                val nextSwap = if (it.swapSourceIndex == action.slotIndex) null else action.slotIndex
                it.copy(swapSourceIndex = nextSwap, selectedSlotIndex = action.slotIndex)
            }
            CollageEditorAction.CancelSwap -> state.update { it.copy(swapSourceIndex = null) }
            CollageEditorAction.AutoFillFromGallery -> autoFillFromGallery()
            CollageEditorAction.ShuffleSlots -> shuffleSlots()
            is CollageEditorAction.ChangeMode -> changeMode(action.mode)
            is CollageEditorAction.UpdateConfig -> updateConfig(action.transform)
            CollageEditorAction.Undo -> undo()
            CollageEditorAction.Reset -> reset()
            is CollageEditorAction.SaveCollage -> saveCollage(action.overwrite)
        }
    }

    private fun close() {
        previewJob?.cancel()
        saveJob = null
        undoStack.clear()
        lastUndoKey = null
        bufferedSlots = emptyList()
        state.update { CollageEditorUiState(isOpen = false) }
    }

    private fun handleSelectSlot(index: Int?) {
        val current = state.value
        val swapSrc = current.swapSourceIndex
        if (swapSrc != null && index != null && swapSrc != index) {
            swapSlots(swapSrc, index)
            return
        }
        state.update { it.copy(selectedSlotIndex = index, swapSourceIndex = null) }
    }

    private fun handleCanvasTap(xNorm: Float, yNorm: Float) {
        val current = state.value
        val px = xNorm * current.previewCanvasWidth
        val py = yNorm * current.previewCanvasHeight
        // topmost slot in paint order, honoring rotation and polaroid card margins
        val hit = CollageLayout.hitTest(current.config.mode, current.previewSlotRects, px, py)
        if (hit != null) {
            val swapSrc = current.swapSourceIndex
            if (swapSrc != null && swapSrc != hit.shotIndex) {
                swapSlots(swapSrc, hit.shotIndex)
            } else if (current.slots.getOrNull(hit.shotIndex)?.file == null) {
                state.update {
                    it.copy(
                        selectedSlotIndex = hit.shotIndex,
                        showPhotoPickerForSlot = hit.shotIndex,
                        swapSourceIndex = null
                    )
                }
            } else {
                state.update {
                    it.copy(selectedSlotIndex = hit.shotIndex, swapSourceIndex = null)
                }
            }
        } else {
            state.update { it.copy(selectedSlotIndex = null, swapSourceIndex = null) }
        }
    }

    /**
     * Records the current state for undo. Consecutive edits with the same [coalesceKey] within
     * [UNDO_COALESCE_MS] (e.g. typing the title) collapse into one undo step.
     */
    private fun pushUndoSnapshot(coalesceKey: String? = null) {
        val now = clock()
        if (coalesceKey != null && coalesceKey == lastUndoKey && now - lastUndoAt < UNDO_COALESCE_MS) {
            lastUndoAt = now
            return
        }
        lastUndoKey = coalesceKey
        lastUndoAt = now
        val current = state.value
        if (undoStack.size >= 20) {
            undoStack.removeFirst()
        }
        undoStack.addLast(CollageEditorSnapshot(config = current.config, slots = current.slots))
    }

    private fun assignPhoto(slotIndex: Int, file: File) {
        if (slotIndex !in state.value.slots.indices) return
        scope.launch {
            val resolved = withContext(dispatchers.io) { collages.resolveCleanSource(file) }
            applyAssignedPhoto(slotIndex, resolved)
        }
    }

    private fun applyAssignedPhoto(slotIndex: Int, resolved: ResolvedSource) {
        val current = state.value
        if (!current.isOpen || slotIndex !in current.slots.indices) return
        pushUndoSnapshot()
        val updated = current.slots.mapIndexed { idx, slot ->
            if (idx == slotIndex) slot.copy(file = resolved.file, mirrored = resolved.mirrored) else slot
        }.toImmutableList()
        updateBufferedSlots(updated)
        state.update {
            it.copy(
                slots = updated,
                selectedSlotIndex = slotIndex,
                showPhotoPickerForSlot = null,
                canUndo = undoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    private fun clearSlot(slotIndex: Int) {
        val current = state.value
        if (slotIndex !in current.slots.indices) return
        if (current.slots[slotIndex].file == null) return
        pushUndoSnapshot()
        val updated = current.slots.mapIndexed { idx, slot ->
            if (idx == slotIndex) slot.copy(file = null, mirrored = false) else slot
        }.toImmutableList()
        updateBufferedSlots(updated)
        state.update {
            it.copy(slots = updated, swapSourceIndex = null, canUndo = undoStack.isNotEmpty())
        }
        schedulePreviewRender(immediate = true)
    }

    private fun toggleSlotMirror(slotIndex: Int) {
        val current = state.value
        if (slotIndex !in current.slots.indices) return
        pushUndoSnapshot()
        val updated = current.slots.mapIndexed { idx, slot ->
            if (idx == slotIndex) slot.copy(mirrored = !slot.mirrored) else slot
        }.toImmutableList()
        updateBufferedSlots(updated)
        state.update {
            it.copy(slots = updated, canUndo = undoStack.isNotEmpty())
        }
        schedulePreviewRender(immediate = true)
    }

    private fun setSlotFrame(slotIndex: Int?, frameId: String) {
        val current = state.value
        if (!current.isOpen || (slotIndex != null && slotIndex !in current.slots.indices)) return
        val frame = FrameAssignment.fixed(frameId)
        val updated = current.slots.mapIndexed { idx, slot ->
            if (slotIndex == null || idx == slotIndex) slot.copy(frameId = frame) else slot
        }.toImmutableList()
        val config = current.config.let { cfg ->
            // picking a frame must show it: re-enable collage frames if they were switched off
            val withFrames = if (frame != "none" && !cfg.framesOnCollages) cfg.copy(framesOnCollages = true) else cfg
            if (slotIndex == null) withFrames.copy(frameId = frame) else withFrames
        }
        if (updated == current.slots && config == current.config) return
        pushUndoSnapshot()
        updateBufferedSlots(updated)
        state.update { it.copy(slots = updated, config = config, canUndo = undoStack.isNotEmpty()) }
        schedulePreviewRender(immediate = true)
    }

    private fun swapSlots(fromIndex: Int, toIndex: Int) {
        val current = state.value
        if (fromIndex !in current.slots.indices || toIndex !in current.slots.indices) return
        pushUndoSnapshot()
        val a = current.slots[fromIndex]
        val b = current.slots[toIndex]
        val updated = current.slots.mapIndexed { idx, slot ->
            when (idx) {
                fromIndex -> b.copy(index = fromIndex)
                toIndex -> a.copy(index = toIndex)
                else -> slot
            }
        }.toImmutableList()
        updateBufferedSlots(updated)
        state.update {
            it.copy(
                slots = updated,
                selectedSlotIndex = toIndex,
                swapSourceIndex = null,
                canUndo = undoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    private fun autoFillFromGallery() {
        val snapshot = state.value
        if (snapshot.sourceFiles.isNotEmpty()) {
            applyAutoFill(snapshot.sourceFiles.map { ResolvedSource(it, false) })
            return
        }
        scope.launch {
            val pool = withContext(dispatchers.io) { snapshot.galleryFiles.map { collages.resolveCleanSource(it) } }
            applyAutoFill(pool)
        }
    }

    private fun applyAutoFill(pool: List<ResolvedSource>) {
        val current = state.value
        if (!current.isOpen) return
        if (pool.isEmpty()) {
            onMessage(UiText.Res(R.string.editor_error_gallery_empty), true)
            return
        }
        val used = current.slots.mapNotNull { it.file?.absolutePath }.toMutableSet()
        val candidates = pool.filter { it.file.absolutePath !in used }.ifEmpty { pool }
        var cursor = 0
        var changed = false
        val updated = current.slots.map { slot ->
            if (slot.file == null) {
                changed = true
                val chosen = candidates[cursor % candidates.size]
                cursor++
                slot.copy(file = chosen.file, mirrored = chosen.mirrored)
            } else {
                slot
            }
        }
        if (!changed) return
        pushUndoSnapshot()
        updateBufferedSlots(updated)
        state.update {
            it.copy(slots = updated.toImmutableList(), canUndo = undoStack.isNotEmpty())
        }
        schedulePreviewRender(immediate = true)
    }

    private fun shuffleSlots() {
        val current = state.value
        val filled = current.slots.filter { it.file != null }
        if (filled.size < 2) return
        pushUndoSnapshot()
        // a photo keeps its frame when it moves (same as swapping)
        val shuffled = filled.shuffled()
        var pairIdx = 0
        val updated = current.slots.map { slot ->
            if (slot.file != null) {
                val moved = shuffled[pairIdx++]
                slot.copy(file = moved.file, mirrored = moved.mirrored, frameId = moved.frameId)
            } else {
                slot
            }
        }.toImmutableList()
        updateBufferedSlots(updated)
        state.update {
            it.copy(slots = updated, swapSourceIndex = null, canUndo = undoStack.isNotEmpty())
        }
        schedulePreviewRender(immediate = true)
    }

    private fun changeMode(mode: CaptureMode) {
        val current = state.value
        if (current.config.mode == mode) return
        pushUndoSnapshot()
        updateBufferedSlots(current.slots)
        val targetCount = current.config.copy(mode = mode).photoCount
        val newSlots = List(targetCount) { idx ->
            current.slots.getOrNull(idx)?.copy(index = idx)
                ?: bufferedSlots.getOrNull(idx)?.copy(index = idx)
                ?: CollageSlotState(index = idx, file = null, frameId = current.config.frameId)
        }.toImmutableList()
        state.update {
            it.copy(
                config = it.config.copy(mode = mode),
                slots = newSlots,
                selectedSlotIndex = it.selectedSlotIndex?.coerceIn(0, targetCount - 1),
                swapSourceIndex = null,
                canUndo = undoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    private fun updateBufferedSlots(visibleSlots: List<CollageSlotState>) {
        val maxLen = maxOf(bufferedSlots.size, visibleSlots.size)
        bufferedSlots = List(maxLen) { idx ->
            visibleSlots.getOrNull(idx) ?: bufferedSlots.getOrNull(idx)
                ?: CollageSlotState(index = idx, frameId = state.value.config.frameId)
        }
    }

    private fun updateConfig(transform: (CollageEditorConfig) -> CollageEditorConfig) {
        val current = state.value
        val next = transform(current.config).let {
            it.copy(mosaicGrid = it.mosaicGrid.coerceIn(MOSAIC_GRID_MIN, MOSAIC_GRID_MAX))
        }
        if (next == current.config) return
        // typing the title must not create one undo step per character
        val textOnly = next.frameText != current.config.frameText && next == current.config.copy(frameText = next.frameText)
        pushUndoSnapshot(coalesceKey = if (textOnly) "frameText" else null)
        if (next.photoCount != current.slots.size) {
            // photo count changed (mosaic 1..5): keep filled slots, restore buffered ones when growing
            updateBufferedSlots(current.slots)
            val target = next.photoCount
            val resized = List(target) { idx ->
                current.slots.getOrNull(idx)?.copy(index = idx)
                    ?: bufferedSlots.getOrNull(idx)?.copy(index = idx)
                    ?: CollageSlotState(index = idx, file = null, frameId = next.frameId)
            }.toImmutableList()
            state.update {
                it.copy(
                    config = next,
                    slots = resized,
                    selectedSlotIndex = it.selectedSlotIndex?.coerceIn(0, target - 1),
                    swapSourceIndex = null,
                    canUndo = undoStack.isNotEmpty()
                )
            }
            schedulePreviewRender(immediate = true)
            return
        }
        state.update {
            it.copy(config = next, canUndo = undoStack.isNotEmpty())
        }
        schedulePreviewRender(immediate = false)
    }

    private fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        lastUndoKey = null
        updateBufferedSlots(prev.slots)
        state.update {
            it.copy(
                config = prev.config,
                slots = prev.slots,
                selectedSlotIndex = it.selectedSlotIndex?.coerceIn(0, prev.slots.lastIndex.coerceAtLeast(0)),
                swapSourceIndex = null,
                canUndo = undoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    private fun reset() {
        val initial = initialSnapshot ?: return
        pushUndoSnapshot()
        updateBufferedSlots(initial.slots)
        state.update {
            it.copy(
                config = initial.config,
                slots = initial.slots,
                selectedSlotIndex = 0,
                swapSourceIndex = null,
                canUndo = undoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    private fun schedulePreviewRender(immediate: Boolean) {
        previewJob?.cancel()
        previewJob = scope.launch {
            if (!immediate) {
                delay(45L)
            }
            val snapshot = state.value
            if (!snapshot.isOpen) return@launch
            state.update { it.copy(isRenderingPreview = true) }
            // single-lane dispatcher: renders never pile up; a cancelled render stops at the next
            // checkpoint and withContext discards its result
            val result = withContext(previewDispatcher) {
                val slotInputs = snapshot.slots.map { slot ->
                    ensureActive()
                    val file = slot.file ?: return@map null
                    val (key, bmp) = previewSources.load(file) ?: return@map null
                    CollageSlotData(bytes = EMPTY_BYTES, mirrored = slot.mirrored, decoded = bmp, sourceKey = key)
                }
                ensureActive()
                collages.buildCollageEditorPreview(
                    slots = slotInputs,
                    slotFrames = snapshot.slots.map { it.frameId },
                    config = snapshot.config,
                    maxW = 960,
                    maxH = 720
                )
            }
            state.update {
                it.copy(
                    previewBitmap = result.bitmap,
                    previewCanvasWidth = result.canvasWidth,
                    previewCanvasHeight = result.canvasHeight,
                    previewSlotRects = result.slotRects.toImmutableList(),
                    isRenderingPreview = false
                )
            }
        }
    }

    private fun saveCollage(overwrite: Boolean) {
        val current = state.value
        if (current.isSaving) return
        val hasAnyImage = current.slots.any { it.file != null }
        if (!hasAnyImage) {
            onMessage(UiText.Res(R.string.editor_error_no_picture), true)
            return
        }
        val targetOverwrite = if (overwrite) current.editingSourceFile else null
        state.update { it.copy(isSaving = true) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = withContext(dispatchers.io) {
                val slotInputs = current.slots.map { slot ->
                    val file = slot.file ?: return@map null
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@map null
                    // same source key as the preview → cached faces, identical crops
                    CollageSlotData(bytes = bytes, mirrored = slot.mirrored, sourceKey = PreviewSourceCache.keyFor(file))
                }
                collages.saveEditedCollage(slotInputs, current.slots, current.config, overwriteFile = targetOverwrite)
            }
            // Closed while saving: the guest has moved on, nothing may open over a running session.
            val stillOpen = saveJob === coroutineContext[Job]
            if (stillOpen) state.update { it.copy(isSaving = false) }
            result.onSuccess { savedFile ->
                if (stillOpen) {
                    close()
                    onSaved(savedFile)
                } else {
                    onMessage(UiText.Res(R.string.banner_collage_saved), false)
                }
            }.onFailure { err ->
                Log.w(LogTags.APP, "COLLAGE_SAVE_FAIL", err)
                onMessage(UiText.Res(R.string.editor_error_save), true)
            }
        }
        saveJob = job
        job.start()
    }

    private companion object {
        const val UNDO_COALESCE_MS = 1500L
        const val PREVIEW_CACHE_BYTES = 64L * 1024 * 1024
        val EMPTY_BYTES = ByteArray(0)
    }
}

/**
 * Byte-bounded LRU of downscaled (≤ [MAX_DIM] px), upright preview sources. Replaces the former
 * decode → JPEG re-encode → decode round trip per edit. Evicted bitmaps are only dropped (an
 * in-flight render may still read them), never recycled.
 */
internal class PreviewSourceCache(private val maxBytes: Long) {
    private val map = LinkedHashMap<String, Bitmap>(16, 0.75f, true)
    private var bytes = 0L

    /** (cache key, bitmap) for [file], decoding on miss; null if undecodable. */
    fun load(file: File): Pair<String, Bitmap>? {
        val key = keyFor(file)
        synchronized(this) { map[key]?.takeIf { !it.isRecycled }?.let { return key to it } }
        val bmp = BitmapCodec.decodeSampledBitmap(file, MAX_DIM) ?: return null
        synchronized(this) {
            map.put(key, bmp)?.let { bytes -= it.allocationByteCount }
            bytes += bmp.allocationByteCount
            val it = map.entries.iterator()
            while (bytes > maxBytes && map.size > 1 && it.hasNext()) {
                val e = it.next()
                if (e.key == key) continue
                bytes -= e.value.allocationByteCount
                it.remove()
            }
        }
        return key to bmp
    }

    companion object {
        const val MAX_DIM = 960

        /** Stable identity of a source file version (also used as face-cache key). */
        fun keyFor(file: File): String = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
    }
}
