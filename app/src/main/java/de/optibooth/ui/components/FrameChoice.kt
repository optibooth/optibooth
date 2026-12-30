package de.optibooth.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.optibooth.R
import de.optibooth.render.CollageStyles
import de.optibooth.render.CollageTemplates
import de.optibooth.render.ColorMath
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameStore
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.isSingleFrame
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.FramePreviewTile
import de.optibooth.ui.SurfaceElevated

/**
 * The frame of the template at hand. A collage can go without the frame of the single photos, so "none"
 * there only takes it off the collages, and a frame chosen there shows on them.
 */
internal object FrameChoice {
    /** Whether photos of [mode] can have a frame at all. */
    fun isPossible(mode: CaptureMode): Boolean = CollageTemplates.framesApply(mode, framesOnCollages = true)

    fun shown(s: OptiboothSettings): String = if (hidden(s)) LookQuickControlState.NO_FRAME_ID else s.selectedFrameId

    private fun hidden(s: OptiboothSettings) = !s.captureMode.isSingleFrame && isPossible(s.captureMode) && !s.framesOnCollages

    fun select(s: OptiboothSettings, id: String): OptiboothSettings = when {
        s.captureMode.isSingleFrame || !isPossible(s.captureMode) -> s.copy(selectedFrameId = id)
        id == LookQuickControlState.NO_FRAME_ID -> s.copy(framesOnCollages = false)
        else -> s.copy(selectedFrameId = id, framesOnCollages = true)
    }

    /** Whether a color makes a difference to the frame [id]; "random" has some that wear it. */
    fun wearsColor(id: String, available: List<FrameOption>): Boolean =
        id == FrameStore.RANDOM_FRAME_ID || available.any { it.id == FrameDesigns.plain(id) && it.paper != null }
}

/** One row of frames to swipe through; opens at the chosen one. */
@Composable
internal fun FrameRow(
    frames: List<FrameOption>,
    selectedId: String,
    color: CollageColor?,
    frameText: String,
    tileWidth: Dp,
    onLoadPreview: FramePreviewLoader,
    onSelect: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    /** What the frames go around; null: a sample photo. */
    backdrop: (@Composable () -> Unit)? = null
) {
    val sample = if (backdrop == null) rememberSamplePhoto() else null
    val chosen = (frames.indexOfFirst { it.id == selectedId } - 1).coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = chosen)
    LaunchedEffect(chosen) { list.animateScrollToItem(chosen) }
    LazyRow(
        state = list,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup()
    ) {
        items(frames, key = { it.id }) { frame ->
            FramePreviewTile(
                frame = frame,
                selected = frame.id == selectedId,
                color = color,
                frameText = frameText,
                onLoadPreview = onLoadPreview,
                onClick = { onSelect(frame.id) },
                modifier = Modifier.width(tileWidth),
                backdrop = backdrop ?: sample?.takeIf { frame.isFrame }?.let {
                    { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
            )
        }
    }
}

typealias FramePreviewLoader = suspend (frameId: String, frameText: String) -> android.graphics.Bitmap?

/**
 * What the frame [frameId] can wear: its own colors first, then those of the collages. A frame that lives from its
 * own colors dims the row: nothing jumps when the choice moves on.
 */
@Composable
internal fun FrameColorChoice(
    frameId: String,
    available: List<FrameOption>,
    color: CollageColor?,
    onSelect: (CollageColor?) -> Unit,
    modifier: Modifier = Modifier,
    dotSize: Dp = 28.dp
) {
    val enabled = FrameChoice.wearsColor(frameId, available)
    val own = available.firstOrNull { it.id == FrameDesigns.plain(frameId) }?.paper
    Row(modifier.graphicsLayer { alpha = if (enabled) 1f else 0.25f }.selectableGroup()) {
        ColorDot(own?.let(::Color) ?: SurfaceElevated, stringResource(R.string.color_original), enabled && color == null, dotSize, enabled, { onSelect(null) }) {
            val onDark = own == null || ColorMath.lightness(own) < 0.5f
            Icon(Icons.Rounded.FormatColorReset, contentDescription = null, tint = if (onDark) Color.White else Color.Black, modifier = Modifier.size(dotSize * 0.6f))
        }
        for (c in CollageColor.entries) {
            ColorDot(Color(CollageStyles.palette(c).paper), stringResource(c.labelRes), enabled && c == color, dotSize, enabled, { onSelect(c) })
        }
    }
}

/** A color to choose; the chosen one has a ring. */
@Composable
internal fun ColorDot(
    color: Color,
    name: String,
    selected: Boolean,
    size: Dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {}
) {
    Box(
        Modifier
            .size(size + 12.dp)
            .selectable(
                selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick,
                interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = size * 0.7f)
            )
            .semantics { contentDescription = name }
            .border(2.dp, if (selected) AccentChampagne else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).background(color).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}
