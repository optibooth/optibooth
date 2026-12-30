package de.optibooth.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.R
import de.optibooth.render.CollageFont
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.render.area
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.isMosaic
import de.optibooth.settings.isSingleFrame
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.isAvailable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

/** Picture of a template in a look, with a title. */
typealias TemplateLoader = suspend (mode: CaptureMode, look: CollageLook, title: String) -> Bitmap?

/**
 * What the guests choose before a photo: the collage, large and with themselves in it, and its style.
 * Swiping or a thumbnail changes the template, a sample the style; both show at once.
 */
@Composable
internal fun CollagePicker(
    settings: OptiboothSettings,
    hasLiveView: Boolean,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    isMirrored: Boolean,
    /** Template with holes for the live image. */
    onLoadStage: suspend (mode: CaptureMode, look: CollageLook, title: String) -> CollagePreviewResult?,
    onLoadPrint: TemplateLoader,
    onLoadThumbnail: TemplateLoader,
    onSelectMode: (CaptureMode) -> Unit,
    onSelectStyle: (CollageStyle) -> Unit,
    onSelectColor: (CollageColor?) -> Unit,
    onSelectColumns: (Int) -> Unit,
    onShoot: () -> Unit,
    onDismiss: () -> Unit
) {
    val modes = remember(settings.occasion, hasLiveView) {
        CollageChoice.forGuests(settings.occasion, settings.captureMode).filter { it.isAvailable(hasLiveView) }
    }
    val pager = rememberPagerState(initialPage = modes.indexOf(settings.captureMode).coerceAtLeast(0)) { modes.size }
    val scope = rememberCoroutineScope()
    val latestMode by rememberUpdatedState(settings.captureMode)
    val latestSelect by rememberUpdatedState(onSelectMode)
    LaunchedEffect(modes) {
        snapshotFlow { pager.settledPage }.collect { page -> modes.getOrNull(page)?.let { if (it != latestMode) latestSelect(it) } }
    }
    // Chosen on a phone meanwhile.
    LaunchedEffect(settings.captureMode) {
        val page = modes.indexOf(settings.captureMode)
        if (page >= 0 && page != pager.targetPage && !pager.isScrollInProgress) pager.animateScrollToPage(page)
    }
    val title = settings.collageTitle
    val look = settings.collageLook
    val shown = modes.getOrElse(pager.targetPage) { settings.captureMode }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SurfaceDark.copy(alpha = 0.90f), SurfaceDark.copy(alpha = 0.97f))))
            // Nothing behind answers a tap that misses.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val low = maxHeight < 560.dp
            // The collage gets the full height, the choice stands next to it.
            val sideways = maxWidth > maxHeight
            val side = maxWidth * 0.46f
            val pages: @Composable (Modifier) -> Unit = { modifier ->
                TemplatePages(pager, modes, look, title, settings.photoLook, hasLiveView, liveViewBitmapFlow, isMirrored, onLoadStage, onLoadPrint, onSelectColumns, modifier) { page ->
                    scope.launch { pager.animateScrollToPage(page) }
                }
            }
            val choice: @Composable () -> Unit = {
                Thumbnails(modes, pager.targetPage, look, title, if (low) 58.dp else 88.dp, onLoadThumbnail) { page -> scope.launch { pager.animateScrollToPage(page) } }
                // A single photo has no paper: nothing to choose there, but nothing jumps either.
                val hasLook = !shown.isSingleFrame
                Column(
                    Modifier.fillMaxWidth().graphicsLayer { alpha = if (hasLook) 1f else 0.25f },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (low) 2.dp else 8.dp)
                ) {
                    CollageStyleChoice(look, { if (hasLook) onSelectStyle(it) }, Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), dotSize = if (low) 40.dp else 60.dp)
                    CollageColorChoice(look, { if (hasLook) onSelectColor(it) }, Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), dotSize = if (low) 22.dp else 28.dp)
                }
                ShootButton(shown, low) {
                    // A swipe that has not settled yet counts too.
                    if (shown != latestMode) onSelectMode(shown)
                    onShoot()
                }
            }
            if (sideways) {
                Row(Modifier.fillMaxSize().padding(if (low) 8.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    pages(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.width(side), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (low) 8.dp else 24.dp)
                    ) {
                        if (!low) Text(stringResource(R.string.picker_title), color = Color.White, fontFamily = displayFont(), fontSize = 36.sp)
                        choice()
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(bottom = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        stringResource(R.string.picker_title), color = Color.White, fontFamily = displayFont(), fontSize = 32.sp,
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 18.dp)
                    )
                    pages(Modifier.weight(1f).fillMaxWidth())
                    choice()
                }
            }
            IconButton(
                onClick = onDismiss,
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White),
                modifier = Modifier.align(Alignment.TopEnd).padding(if (low) 8.dp else 16.dp).size(48.dp)
            ) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close)) }
        }
    }
}

@Composable
internal fun displayFont(): FontFamily {
    val assets = LocalContext.current.assets
    return remember { FontFamily(Font(CollageFont.DISPLAY.asset, assets)) }
}

@Composable
private fun TemplatePages(
    pager: PagerState,
    modes: List<CaptureMode>,
    look: CollageLook,
    title: String,
    photoLook: PhotoLook,
    hasLiveView: Boolean,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    isMirrored: Boolean,
    onLoadStage: suspend (mode: CaptureMode, look: CollageLook, title: String) -> CollagePreviewResult?,
    onLoadPrint: TemplateLoader,
    onSelectColumns: (Int) -> Unit,
    modifier: Modifier,
    onTapPage: (Int) -> Unit
) {
    BoxWithConstraints(modifier) {
        val pageWidth = maxWidth * 0.80f
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = (maxWidth - pageWidth) / 2),
            pageSpacing = 4.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val mode = modes[page]
            val shownLook = look.on(mode)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // The neighbours step back.
                        val distance = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        val s = 1f - 0.16f * distance
                        scaleX = s
                        scaleY = s
                        alpha = 1f - 0.55f * distance
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = page != pager.currentPage
                    ) { onTapPage(page) },
                contentAlignment = Alignment.Center
            ) {
                val tiles: @Composable (Modifier) -> Unit = { MosaicTilesChoice(look.mosaicColumns, onSelectColumns, it, TILES_BAR) }
                val belowPicture = tiles.takeIf { mode.isMosaic && page == pager.currentPage }
                if (hasLiveView) {
                    if (mode.isSingleFrame) LiveSingle(mode, liveViewBitmapFlow, isMirrored, photoLook)
                    else LiveCollage(mode, shownLook, title, liveViewBitmapFlow, isMirrored, photoLook, onLoadStage, belowPicture)
                } else {
                    PrintedTemplate(mode, shownLook, title, onLoadPrint, belowPicture)
                }
            }
        }
    }
}

/** Largest box of [aspect] in the space there is. */
@Composable
private fun PictureBox(aspect: Float, hasBar: Boolean = false, bar: (@Composable (Modifier) -> Unit)? = null, content: @Composable () -> Unit) {
    // The bar sits half on the lower edge of the picture.
    BoxWithConstraints(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(vertical = if (hasBar) TILES_BAR / 2 + 2.dp else 6.dp)) {
        val w = min(maxWidth, maxHeight * aspect)
        Box(Modifier.size(w, w / aspect).shadow(18.dp, RoundedCornerShape(PICTURE_CORNER)).clip(RoundedCornerShape(PICTURE_CORNER))) { content() }
        bar?.invoke(Modifier.offset(y = w / aspect / 2))
    }
}

@Composable
private fun LiveCollage(
    mode: CaptureMode,
    look: CollageLook,
    title: String,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    isMirrored: Boolean,
    photoLook: PhotoLook,
    onLoadStage: suspend (mode: CaptureMode, look: CollageLook, title: String) -> CollagePreviewResult?,
    bar: (@Composable (Modifier) -> Unit)?
) {
    // The old style stays until the new one is there.
    var stage by remember(mode) { mutableStateOf<CollagePreviewResult?>(null) }
    LaunchedEffect(mode, look, title) { onLoadStage(mode, look, title)?.let { stage = it } }
    val first = stage ?: return
    PictureBox(first.canvasWidth / first.canvasHeight.toFloat(), mode.isMosaic, bar) {
        Crossfade(first, animationSpec = BoothMotion.standard(), label = "collageStyle") { shown ->
            LiveUnder(shown, liveViewBitmapFlow, isMirrored, photoLook)
        }
    }
}

/** The live image in every photo of [stage], under the paper. */
@Composable
private fun LiveUnder(stage: CollagePreviewResult, liveViewBitmapFlow: StateFlow<Bitmap?>, isMirrored: Boolean, photoLook: PhotoLook) {
    val live = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val areas = remember(stage) { stage.slotRects.map { it to it.area().asComposePath() } }
    val paper = remember(stage) { stage.bitmap?.asImageBitmap() }
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val effect = remember(photoLook, maxWidth, maxHeight) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) with(density) {
                    GpuEffectsRenderer.createLiveViewEffect(photoLook, maxWidth.toPx(), maxHeight.toPx(), vignette = false)?.asComposeRenderEffect()
                } else null
            }
            Canvas(Modifier.fillMaxSize().graphicsLayer { renderEffect = effect }) {
                drawRect(EMPTY)
                val picture = live.value?.takeIf { !it.isRecycled } ?: return@Canvas
                val s = size.width / stage.canvasWidth
                scale(s, s, pivot = Offset.Zero) { for ((slot, area) in areas) drawCover(picture, slot, area, isMirrored) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (paper != null) drawImage(paper, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
        }
    }
}

@Composable
private fun LiveSingle(mode: CaptureMode, liveViewBitmapFlow: StateFlow<Bitmap?>, isMirrored: Boolean, photoLook: PhotoLook) {
    val live = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val aspect by remember { derivedStateOf { live.value?.let { it.width / it.height.coerceAtLeast(1).toFloat() } ?: 1.5f } }
    PictureBox(aspect) {
        Box(Modifier.fillMaxSize().background(EMPTY), contentAlignment = Alignment.Center) {
            LiveViewBackground(liveViewBitmapFlow, isMirrored, photoLook)
            if (mode == CaptureMode.BOOMERANG) LoopBadge(64.dp)
        }
    }
}

@Composable
private fun PrintedTemplate(mode: CaptureMode, look: CollageLook, title: String, onLoadPrint: TemplateLoader, bar: (@Composable (Modifier) -> Unit)?) {
    var picture by remember(mode) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(mode, look, title) { onLoadPrint(mode, look, title)?.let { picture = it } }
    val shown = picture ?: return
    PictureBox(shown.width / shown.height.toFloat(), mode.isMosaic, bar) {
        Crossfade(shown, animationSpec = BoothMotion.standard(), label = "collagePrint") {
            Image(remember(it) { it.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun LoopBadge(size: Dp) {
    Box(Modifier.size(size).background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.AllInclusive, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

@Composable
private fun Thumbnails(
    modes: List<CaptureMode>,
    selected: Int,
    look: CollageLook,
    title: String,
    height: Dp,
    onLoadThumbnail: TemplateLoader,
    onSelect: (Int) -> Unit
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
    LaunchedEffect(selected) { list.animateScrollToItem((selected - 1).coerceAtLeast(0)) }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup()
    ) {
        itemsIndexed(modes, key = { _, mode -> mode }) { i, mode ->
            val isSelected = i == selected
            var picture by remember { mutableStateOf<Bitmap?>(null) }
            val shownLook = look.on(mode)
            LaunchedEffect(shownLook, title) { onLoadThumbnail(mode, shownLook, title)?.let { picture = it } }
            val photos = pluralStringResource(R.plurals.settings_photo_count, mode.photoCount, mode.photoCount)
            val description = stringResource(R.string.cd_settings_template, stringResource(mode.labelRes), photos)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(i) }
                    .semantics { contentDescription = description }
            ) {
                Box(
                    Modifier
                        .border(2.5.dp, if (isSelected) AccentChampagne else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(6.dp)
                        .height(height)
                        .widthIn(min = height * 0.34f, max = height * 1.4f)
                        .clip(RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val shown = picture
                    if (shown == null) Box(Modifier.size(height).background(SurfaceElevated))
                    else Image(remember(shown) { shown.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.FillHeight, modifier = Modifier.height(height))
                    if (mode == CaptureMode.BOOMERANG) LoopBadge(height * 0.4f)
                }
                Text(
                    stringResource(mode.labelRes), color = if (isSelected) AccentChampagne else Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ShootButton(mode: CaptureMode, low: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
        contentPadding = PaddingValues(horizontal = 32.dp),
        modifier = Modifier.heightIn(min = if (low) 52.dp else 68.dp)
    ) {
        Icon(if (mode == CaptureMode.BOOMERANG) Icons.Rounded.Videocam else Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            when (mode) {
                CaptureMode.SINGLE -> stringResource(R.string.picker_shoot_one)
                CaptureMode.BOOMERANG -> stringResource(R.string.picker_shoot_clip)
                else -> pluralStringResource(R.plurals.picker_shoot, mode.photoCount, mode.photoCount)
            },
            fontSize = 21.sp, fontWeight = FontWeight.SemiBold
        )
    }
}

private val PICTURE_CORNER = 14.dp
internal val TILES_BAR = 44.dp
private val EMPTY = Color(0xFF14171D)
