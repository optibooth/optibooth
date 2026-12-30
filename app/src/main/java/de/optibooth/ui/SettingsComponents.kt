package de.optibooth.ui

import androidx.compose.runtime.compositionLocalOf
import de.optibooth.settings.needsLiveView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.BoxScope
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.isMosaic
import de.optibooth.settings.isSingleFrame
import de.optibooth.ui.components.CollageColorChoice
import de.optibooth.ui.components.MosaicTilesChoice
import de.optibooth.ui.components.CollageStyleChoice
import de.optibooth.ui.components.TemplateLoader
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.CaptureMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal val TEMPLATE_TILE_MIN_WIDTH = 148.dp
/** Three templates side by side on a phone. */
internal val TEMPLATE_TILE_MIN_WIDTH_COMPACT = 96.dp
internal val FRAME_TILE_MIN_WIDTH = 104.dp

/**
 * Responsive tile grid: as many columns of at least [minTileWidth] as fit, tiles stretched to
 * share the full width equally (no ragged right edge). The last row keeps the column width.
 * [tile] must apply the passed modifier (it carries the column width).
 */
@Composable
internal fun <T> AdaptiveTileGrid(
    items: List<T>,
    minTileWidth: Dp,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    tile: @Composable (item: T, tileModifier: Modifier) -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val columns = if (constraints.hasBoundedWidth) {
            ((maxWidth + spacing) / (minTileWidth + spacing)).toInt().coerceAtLeast(1)
        } else {
            items.size.coerceAtLeast(1)
        }
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            items.chunked(columns).forEach { rowItems ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowItems.forEach { item -> tile(item, Modifier.weight(1f)) }
                    repeat(columns - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSubLabel(text: String) {
    Text(
        text = text,
        color = TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

/**
 * Settings card. With a [summary] (the current value in a few words) it starts collapsed: rarely
 * changed settings stay one line, but still say how they are set.
 */
@Composable
internal fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    summary: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val collapsible = summary != null
    var expanded by rememberSaveable(title) { mutableStateOf(!collapsible) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceDark,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, glassBorderBrush(), RoundedCornerShape(16.dp))
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (collapsible) {
                            Modifier
                                .heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { expanded = !expanded }
                                // TalkBack reads "expanded"/"collapsed" from these actions.
                                .semantics {
                                    if (expanded) collapse { expanded = false; true } else expand { expanded = true; true }
                                }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 14.dp)
                    .padding(top = if (collapsible) 10.dp else 14.dp, bottom = 10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    color = AccentChampagne,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = if (summary != null) Modifier.weight(1f) else Modifier
                )
                if (summary != null) {
                    Text(
                        text = summary,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = AccentChampagne,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), content = content)
            }
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    /** Switching this on weakens protection: red instead of the accent color. */
    danger: Boolean = false,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (danger) StatusRed else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = if (danger && checked) StatusRed else TextSecondary, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = if (danger) StatusRed else AccentChampagne)
        )
    }
}

@Composable
internal fun TimeStepperSlider(
    label: String,
    value: Int,
    range: IntRange,
    unit: String = "s",
    /** Shown instead of 0, if 0 switches something off. */
    zeroLabel: String? = null,
    onValueChange: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsSubLabel(label)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = AccentChampagne.copy(alpha = 0.16f),
                modifier = Modifier.border(1.dp, AccentChampagne.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            ) {
                Text(
                    text = if (value == 0 && zeroLabel != null) zeroLabel else "$value$unit",
                    color = AccentChampagne,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (value > range.first) onValueChange(value - 1) },
                enabled = value > range.first
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.cd_settings_decrease, label),
                    tint = if (value > range.first) Color.White else Color.White.copy(alpha = 0.3f)
                )
            }
            val sliderState = remember(range) {
                SliderState(value.toFloat(), (range.last - range.first - 1).coerceAtLeast(0), range.first.toFloat()..range.last.toFloat())
            }
            SideEffect { sliderState.value = value.toFloat() }
            Slider(
                state = sliderState,
                onValueChange = { onValueChange(it.roundToInt().coerceIn(range.first, range.last)) },
                colors = SliderDefaults.colors(
                    thumbColor = AccentChampagne,
                    activeTrackColor = AccentChampagne,
                    inactiveTrackColor = SurfaceElevated
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { if (value < range.last) onValueChange(value + 1) },
                enabled = value < range.last
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.cd_settings_increase, label),
                    tint = if (value < range.last) Color.White else Color.White.copy(alpha = 0.3f)
                )
            }
        }
    }
}

/** Counts the changes of frames made in the frame editor: their tiles have to be drawn again. */
internal val LocalFrameRevision = compositionLocalOf { 0 }

@Composable
internal fun FramePreviewTile(
    frame: FrameOption,
    selected: Boolean,
    frameText: String,
    onLoadPreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onClick: () -> Unit,
    /** Worn by the frames that can. */
    color: CollageColor? = null,
    /** [Role.Checkbox] where several can be chosen. */
    role: Role = Role.RadioButton,
    /** Width of the tile; grids pass their computed column width (see [AdaptiveTileGrid]). */
    modifier: Modifier = Modifier.width(FRAME_TILE_MIN_WIDTH),
    /** What the frame goes around, e.g. the live view. */
    backdrop: (@Composable () -> Unit)? = null
) {
    var debouncedText by remember { mutableStateOf(frameText) }
    LaunchedEffect(frameText) {
        if (debouncedText != frameText) {
            delay(300)
            debouncedText = frameText
        }
    }
    var previewBmp by remember(frame.id) { mutableStateOf<Bitmap?>(null) }
    val textKey = if (frame.isDesign || frame.id.endsWith(".svg", ignoreCase = true)) debouncedText else ""
    val worn = if (frame.paper != null) FrameDesigns.wear(frame.id, color) else frame.id
    LaunchedEffect(worn, textKey, LocalFrameRevision.current) {
        previewBmp = if (frame.id == "none" || frame.id == "random") null else onLoadPreview(worn, debouncedText)
    }
    PreviewTile(label = frame.label, selected = selected, onClick = onClick, modifier = modifier, role = role) {
        val bmp = previewBmp
        backdrop?.invoke()
        if (frame.id == "none") {
            if (backdrop == null) Icon(Icons.Rounded.HideImage, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(24.dp))
        } else if (frame.id == "random") {
            if (backdrop != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            Icon(
                Icons.Rounded.Shuffle,
                contentDescription = null,
                tint = if (selected) AccentChampagne else Color.White.copy(alpha = 0.78f),
                modifier = Modifier.size(28.dp)
            )
        } else if (bmp != null) {
            val imgBmp = remember(bmp) { bmp.asImageBitmap() }
            Image(bitmap = imgBmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Radio option with a 3:2 picture of what it does (frames, looks). [content] is decoration: the label speaks. */
@Composable
internal fun PreviewTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    content: @Composable BoxScope.() -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) AccentChampagne.copy(alpha = 0.14f) else SurfaceElevated)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AccentChampagne else GlassBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .selectable(selected = selected, role = role, onClick = onClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 2f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF282D38)),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.matchParentSize().clearAndSetSemantics {}, contentAlignment = Alignment.Center, content = content)
            if (selected) SelectedBadge(Modifier.align(Alignment.TopEnd))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (selected) AccentChampagne else Color.White,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SelectedBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(4.dp)
            .size(20.dp)
            .clip(CircleShape)
            .background(AccentChampagne),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
    }
}

/** Collage template card: picture from the real renderer, name and photo count. Acts as a radio option. */
@Composable
internal fun TemplatePreviewTile(
    mode: CaptureMode,
    look: CollageLook,
    selected: Boolean,
    frameText: String,
    onLoadPreview: TemplateLoader,
    onClick: () -> Unit,
    /** Width of the tile; grids pass their computed column width (see [AdaptiveTileGrid]). */
    modifier: Modifier = Modifier.width(TEMPLATE_TILE_MIN_WIDTH)
) {
    var debouncedText by remember { mutableStateOf(frameText) }
    LaunchedEffect(frameText) {
        if (debouncedText != frameText) {
            delay(350)
            debouncedText = frameText
        }
    }
    var previewBmp by remember(mode) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(mode, look, debouncedText) {
        onLoadPreview(mode, look, debouncedText)?.let { previewBmp = it }
    }
    val shape = RoundedCornerShape(14.dp)
    val photos = mode.photoCount
    val isClip = mode == CaptureMode.BOOMERANG
    val photosLabel = when {
        isClip -> stringResource(R.string.template_clip_label)
        else -> pluralStringResource(R.plurals.settings_photo_count, photos, photos)
    }
    val tileDescription = stringResource(R.string.cd_settings_template, stringResource(mode.labelRes), photosLabel)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(shape)
            .background(if (selected) AccentChampagne.copy(alpha = 0.14f) else SurfaceElevated)
            .border(width = if (selected) 2.dp else 1.dp, color = if (selected) AccentChampagne else GlassBorder, shape = shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = tileDescription }
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF14171D)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBmp
            Crossfade(targetState = bmp, animationSpec = BoothMotion.standard(), label = "templateThumb") { b ->
                if (b != null) {
                    val img = remember(b) { b.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(3.dp)
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(captureModeIcon(mode), contentDescription = null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(26.dp))
                    }
                }
            }
            if (isClip) {
                // Same still layout as a single photo; the loop badge marks it as a moving clip.
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(captureModeIcon(mode), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            if (selected) SelectedBadge(Modifier.align(Alignment.TopEnd))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(mode.labelRes),
            color = if (selected) AccentChampagne else Color.White,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            textAlign = TextAlign.Center,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
            val photosIcon = when {
                isClip -> Icons.Rounded.Videocam
                else -> Icons.Rounded.PhotoCamera
            }
            Icon(photosIcon, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(11.dp))
            Spacer(modifier = Modifier.width(3.dp))
            Text(photosLabel, color = TextSecondary, fontSize = 10.sp)
        }
    }
}

/** Template and style chooser (collage editor). */
@Composable
internal fun TemplatePicker(
    selected: CaptureMode,
    look: CollageLook,
    frameText: String,
    onLoadPreview: TemplateLoader,
    onSelect: (CaptureMode) -> Unit,
    onSelectLook: (CollageLook) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!selected.isSingleFrame) {
        CollageStyleChoice(look, { onSelectLook(look.copy(style = it)) }, Modifier.horizontalScroll(rememberScrollState()), dotSize = 48.dp)
        CollageColorChoice(look, { onSelectLook(look.copy(color = it)) }, Modifier.horizontalScroll(rememberScrollState()))
        if (selected.isMosaic) MosaicTilesChoice(look.mosaicColumns, { onSelectLook(look.copy(mosaicColumns = it)) }, Modifier.padding(top = 6.dp))
        Spacer(modifier = Modifier.height(10.dp))
    }
    AdaptiveTileGrid(
        items = CollageChoice.forEditor(look.occasion, selected),
        minTileWidth = TEMPLATE_TILE_MIN_WIDTH,
        modifier = modifier.selectableGroup()
    ) { mode, tileModifier ->
        TemplatePreviewTile(mode, look, mode == selected, frameText, onLoadPreview, { onSelect(mode) }, modifier = tileModifier)
    }
}

/** Current values of a collapsed card: "JPEG · Unlimited"; inactive parts are null. */
internal fun joinSummary(vararg parts: String?): String = parts.filterNotNull().joinToString(" · ")
