package de.optibooth.ui.components

import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.flow.StateFlow
import de.optibooth.ui.SettingsSwitchRow
import de.optibooth.ui.SettingsSubLabel
import de.optibooth.ui.PreviewTile
import de.optibooth.ui.OptionSegments
import de.optibooth.ui.FramePreviewTile
import de.optibooth.ui.FRAME_TILE_MIN_WIDTH
import de.optibooth.ui.AdaptiveTileGrid
import de.optibooth.settings.CameraLook
import de.optibooth.settings.isComposite
import de.optibooth.render.CollageTemplates
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.annotation.StringRes
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    hasLiveView: Boolean,
    isMirrored: Boolean,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    isCompactWidth: Boolean,
    fxExpanded: Boolean,
    onToggleFxMenu: () -> Unit,
    onDismissFxMenu: () -> Unit,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    val randomLabel = stringResource(R.string.common_random)
    val summary = LookQuickControlState.pillSummary(settings, availableFrames, randomLabel, cameraLooks)

    var tab by rememberSaveable { mutableStateOf(LookPanelTab.LOOK) }
    // Next to the centered shutter only wide windows have room for a panel.
    val asSheet = isCompactWidth || LocalConfiguration.current.screenWidthDp < PANEL_MIN_WINDOW_WIDTH_DP
    val panel: @Composable () -> Unit = {
        LookAndFxPanelContent(
            tab = tab,
            onSelectTab = { tab = it },
            settings = settings,
            availableFrames = availableFrames,
            cameraLooks = cameraLooks,
            canReset = summary.hasActiveCustomisation,
            sideways = asSheet,
            livePreview = if (hasLiveView) { look -> LiveViewBackground(liveViewBitmapFlow, isMirrored, look) } else null,
            onLoadFramePreview = onLoadFramePreview,
            onUpdateSettings = onUpdateSettings
        )
    }

    if (asSheet && fxExpanded && canShow) {
        val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(
            onDismissRequest = onDismissFxMenu,
            sheetState = sheetState,
            containerColor = SurfaceCard,
            contentColor = Color.White,
            // The live view above the sheet shows the choice.
            scrimColor = Color.Transparent
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .reportsTouches()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp)
            ) { panel() }
        }
    }

    val startPadding = if (isCompactWidth) 12.dp else 24.dp
    AnimatedVisibility(
        visible = canShow,
        enter = fadeIn(BoothMotion.standard()) + scaleIn(initialScale = 0.85f),
        exit = fadeOut(BoothMotion.quick()) + scaleOut(targetScale = 0.85f),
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
                visible = !asSheet && fxExpanded,
                modifier = Modifier.weight(1f, fill = false),
                enter = fadeIn(BoothMotion.quick()) + scaleIn(initialScale = 0.92f),
                exit = fadeOut(BoothMotion.quick()) + scaleOut(targetScale = 0.92f)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xEB14161D),
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 10.dp)
                        .width(PANEL_WIDTH)
                        .heightIn(max = 560.dp)
                        .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) { panel() }
                }
            }

            val pillDescription = stringResource(R.string.cd_look_quick_control)
            val panelTitle = stringResource(R.string.look_panel_title)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GlassBg,
                modifier = Modifier
                    .leftOfShutter(startPadding)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp) // icon only: a circle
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
                    horizontalArrangement = Arrangement.Center,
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

private val PANEL_WIDTH = 440.dp
private const val PANEL_MIN_WINDOW_WIDTH_DP = 960

private enum class LookPanelTab(@param:StringRes val label: Int, val icon: ImageVector) {
    LOOK(R.string.look_tab, Icons.Rounded.Palette),
    FRAME(R.string.common_frame, Icons.Rounded.FilterFrames)
}

@Composable
private fun LookAndFxPanelContent(
    tab: LookPanelTab,
    onSelectTab: (LookPanelTab) -> Unit,
    settings: OptiboothSettings,
    availableFrames: List<FrameOption>,
    cameraLooks: CameraLooks,
    canReset: Boolean,
    /** One row to swipe through instead of a grid: leaves the live view visible. */
    sideways: Boolean,
    /** The live view with a look of the app; null without one. */
    livePreview: (@Composable (PhotoLook) -> Unit)?,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OptionSegments(
            options = LookPanelTab.entries,
            selected = tab,
            optionLabel = { stringResource(it.label) },
            onSelect = onSelectTab,
            optionIcon = { it.icon },
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(4.dp))
        IconButton(
            onClick = { onUpdateSettings(LookQuickControlState::resetSettings) },
            enabled = canReset,
            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.3f))
        ) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = stringResource(R.string.common_reset))
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    when (tab) {
        LookPanelTab.LOOK -> LookChoices(settings, cameraLooks, sideways, livePreview, onUpdateSettings)
        LookPanelTab.FRAME -> FrameChoices(settings, availableFrames, sideways, livePreview, onLoadFramePreview, onUpdateSettings)
    }
}

@Composable
private fun LookChoices(
    settings: OptiboothSettings,
    cameraLooks: CameraLooks,
    sideways: Boolean,
    livePreview: (@Composable (PhotoLook) -> Unit)?,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    // Looks of the app first, then those the camera develops itself.
    val choices: List<Any> = PhotoLook.entries + LookQuickControlState.cameraLookChoices(cameraLooks)
    val cameraLook = LookQuickControlState.activeCameraLook(settings, cameraLooks)
    val selected: Any = cameraLook ?: settings.photoLook
    PreviewTiles(choices, selected, sideways) { look, modifier ->
        when (look) {
            is PhotoLook -> PreviewTile(
                label = stringResource(look.labelRes),
                selected = look == selected,
                onClick = { onUpdateSettings { s -> LookQuickControlState.withPhotoLook(s, look) } },
                modifier = modifier
            ) {
                // A look of the camera is already in its live view and would tint the others.
                if (livePreview != null && cameraLook == null) livePreview(look) else LookSample(look)
            }
            is CameraLook -> {
                val fromCamera = stringResource(R.string.cd_look_from_camera)
                PreviewTile(
                    label = stringResource(look.labelRes),
                    selected = look == selected,
                    onClick = { onUpdateSettings { s -> LookQuickControlState.withCameraLook(s, look) } },
                    modifier = modifier.semantics { stateDescription = fromCamera }
                ) {
                    // The camera develops one look at a time: only the chosen one can be shown.
                    if (livePreview != null && look == selected) livePreview(PhotoLook.NONE)
                    else Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(26.dp))
                }
            }
        }
    }
    if (cameraLooks.skin.isNotEmpty()) {
        Spacer(modifier = Modifier.height(14.dp))
        SettingsSubLabel(stringResource(R.string.look_skin))
        OptionSegments(
            options = cameraLooks.skin,
            selected = settings.skinSmoothing ?: SkinSmoothing.OFF,
            optionLabel = { stringResource(it.labelRes) },
            onSelect = { onUpdateSettings { s -> s.copy(skinSmoothing = it) } }
        )
    }
}

@Composable
private fun FrameChoices(
    settings: OptiboothSettings,
    availableFrames: List<FrameOption>,
    sideways: Boolean,
    livePreview: (@Composable (PhotoLook) -> Unit)?,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onUpdateSettings: (SettingsTransform) -> Unit
) {
    val frames = LookQuickControlState.quickControlFrames(
        availableFrames,
        settings,
        noneLabel = stringResource(R.string.common_none),
        randomLabel = stringResource(R.string.common_random)
    )
    val shown = FrameChoice.shown(settings)
    val possible = FrameChoice.isPossible(settings.captureMode)
    // Motifs have no place for a frame: say so where it is picked.
    if (!possible) {
        Text(stringResource(R.string.look_frame_not_on_motif), color = TextSecondary, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(10.dp))
    }
    FrameColorChoice(shown, availableFrames, settings.frameColor, { c -> onUpdateSettings { s -> s.copy(frameColor = c) } }, Modifier.horizontalScroll(rememberScrollState()))
    Spacer(modifier = Modifier.height(10.dp))
    PreviewTiles(frames, frames.firstOrNull { it.id == shown }, sideways) { frame, modifier ->
        FramePreviewTile(
            frame = frame,
            selected = shown == frame.id,
            color = settings.frameColor,
            frameText = settings.frameText,
            onLoadPreview = onLoadFramePreview,
            onClick = { onUpdateSettings { s -> FrameChoice.select(s, frame.id) } },
            modifier = modifier,
            backdrop = livePreview?.let { live -> { live(settings.photoLook) } }
        )
    }
}

/** [sideways]: one row that opens at the selected tile, else a grid. */
@Composable
private fun <T> PreviewTiles(items: List<T>, selected: T?, sideways: Boolean, tile: @Composable (item: T, modifier: Modifier) -> Unit) {
    if (sideways) {
        LazyRow(
            state = rememberLazyListState(initialFirstVisibleItemIndex = (items.indexOf(selected) - 1).coerceAtLeast(0)),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().selectableGroup()
        ) {
            items(items) { tile(it, Modifier.width(FRAME_TILE_MIN_WIDTH)) }
        }
    } else {
        AdaptiveTileGrid(items = items, minTileWidth = FRAME_TILE_MIN_WIDTH, modifier = Modifier.selectableGroup(), tile = tile)
    }
}

/** What a look does to colors, for places without a live view. */
@Composable
internal fun LookSample(look: PhotoLook) {
    var layerSize by remember { mutableStateOf(IntSize.Zero) }
    val effect = remember(look, layerSize) {
        if (layerSize == IntSize.Zero) null else liveViewLookEffect(look, layerSize.width.toFloat(), layerSize.height.toFloat())
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { layerSize = it }
            .graphicsLayer { renderEffect = effect }
            .background(Brush.linearGradient(LOOK_SAMPLE_COLORS))
    )
}

/** Evening sky to skin to candle light: the colors of a party photo. */
private val LOOK_SAMPLE_COLORS = listOf(Color(0xFF2E4A7D), Color(0xFF8A5A78), Color(0xFFD99A7C), Color(0xFFFFE3B0))
