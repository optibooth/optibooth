package de.optibooth.ui

import de.optibooth.R
import de.optibooth.render.frame.AdaptiveFrame
import de.optibooth.render.frame.FrameAnchor
import de.optibooth.render.frame.FrameFit
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Frame format editor: shows the auto-decomposed frame in all formats and applies part fixes. */
internal class FrameEditorController(
    private val frameCoordinator: FramePreviewCoordinator,
    private val scope: CoroutineScope,
    /** The editor's slice of the screen state; null = closed. */
    private val state: SubState<FrameEditorUiState?>,
    /** Live frame text (settings) the previews are rendered with. */
    private val frameText: () -> String,
    /** Display label of a frame from the screen's frame list. */
    private val frameLabel: (frameId: String) -> String?,
    /** A frame's adaptive layout changed: live overlay and frame tiles must reload. */
    private val onFrameChanged: () -> Unit,
    private val onBanner: (text: UiText, isError: Boolean) -> Unit
) {
    private var job: Job? = null
    private var writeJob: Job? = null

    fun open(frameId: String) {
        val label = frameLabel(frameId)
        state.update { FrameEditorUiState(frameId = frameId, label = label, isBusy = true) }
        job?.cancel()
        job = scope.launch {
            val text = frameText()
            val frame = frameCoordinator.loadAdaptiveFrame(frameId, text)
            if (frame == null) {
                state.update { null }
                onBanner(UiText.Res(R.string.banner_frame_analyze_failed), true)
                return@launch
            }
            val thumbs = frameCoordinator.renderPartThumbnails(frameId, text, frame)
            val selected = frame.parts.firstOrNull()?.id
            val previews = frameCoordinator.renderFormatPreviews(frameId, text, selected)
            state.update { cur ->
                val ed = cur?.takeIf { it.frameId == frameId } ?: return@update cur
                ed.copy(frame = frame, partThumbs = thumbs, previews = previews, selectedPartId = selected, isBusy = false)
            }
        }
    }

    fun close() {
        job?.cancel()
        state.update { null }
    }

    private fun refreshPreviews(frame: AdaptiveFrame? = null) {
        val ed = state.value ?: return
        job?.cancel()
        job = scope.launch {
            val text = frameText()
            val previews = frameCoordinator.renderFormatPreviews(ed.frameId, text, ed.selectedPartId)
            val thumbs = if (frame != null) frameCoordinator.renderPartThumbnails(ed.frameId, text, frame) else null
            state.update { cur ->
                val now = cur?.takeIf { it.frameId == ed.frameId } ?: return@update cur
                now.copy(previews = previews, partThumbs = thumbs ?: now.partThumbs, isBusy = false)
            }
        }
    }

    fun selectPart(partId: String) {
        state.update { it?.copy(selectedPartId = partId) }
        refreshPreviews()
    }

    fun updatePart(partId: String, anchor: FrameAnchor?, fit: FrameFit?) {
        val ed = state.value ?: return
        val frame = ed.frame ?: return
        val updated = frame.copy(parts = frame.parts.map { p ->
            if (p.id != partId) return@map p
            val newAnchor = anchor ?: p.anchor
            // corners / center only hold fixed motifs; edges accept every mode
            val newFit = if (!newAnchor.isEdge) FrameFit.FIXED else (fit ?: p.fit)
            p.copy(anchor = newAnchor, fit = newFit)
        })
        state.update { ed.copy(frame = updated, selectedPartId = partId, isBusy = true) }
        write {
            try {
                frameCoordinator.saveAdaptiveFrame(ed.frameId, updated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LogTags.APP, "FRAME_SAVE_FAIL", e)
                onBanner(UiText.Res(R.string.editor_error_save), true)
            }
            onFrameChanged()
            if (state.value?.frameId == ed.frameId) refreshPreviews()
        }
    }

    /** One after the other: the last change has to win. Not ended by [close], what was chosen is kept. */
    private fun write(block: suspend () -> Unit) {
        val before = writeJob
        writeJob = scope.launch {
            before?.join()
            block()
        }
    }

    fun redetect() {
        val ed = state.value ?: return
        state.update { ed.copy(isBusy = true) }
        write {
            val frame = frameCoordinator.redetectAdaptiveFrame(ed.frameId, frameText())
            if (frame != null) onFrameChanged()
            // Another frame may be open by now.
            if (state.value?.frameId != ed.frameId) return@write
            if (frame == null) {
                state.update { it?.copy(isBusy = false) }
                onBanner(UiText.Res(R.string.banner_frame_redetect_failed), true)
                return@write
            }
            state.update { it?.copy(frame = frame, selectedPartId = frame.parts.firstOrNull()?.id) }
            refreshPreviews(frame)
        }
    }
}
