package de.optibooth.ui

import de.optibooth.ui.components.reportsTouches
import androidx.compose.ui.unit.Dp
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.EventDate
import de.optibooth.settings.isMosaic
import java.time.LocalDate

/** Diameter of the centered shutter button; neighbours keep clear of it. */
internal val SHUTTER_SIZE = 96.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimatedShutterControl(
    currentMode: CaptureMode,
    hasLiveView: Boolean,
    modeExpanded: Boolean,
    /** The templates open as a sheet over the whole window instead of a menu above the shutter. */
    asSheet: Boolean,
    onToggleModeMenu: () -> Unit,
    onDismissModeMenu: () -> Unit,
    onSelectMode: (CaptureMode) -> Unit,
    frameText: String,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?,
    mosaicGrid: Int,
    onMosaicGridChange: (Int) -> Unit,
    onClick: () -> Unit
) {
    // State objects (not delegated values): read inside graphicsLayer only, so the endless pulse
    // invalidates the draw layer instead of recomposing the whole control 60× per second.
    val infiniteTransition = rememberInfiniteTransition(label = "shutterPulse")
    val pulseScale = infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    var pressed by remember { mutableStateOf(false) }
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "press"
    )

    if (asSheet && modeExpanded) {
        val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(
            onDismissRequest = onDismissModeMenu,
            sheetState = sheetState,
            containerColor = SurfaceCard,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .reportsTouches()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = stringResource(R.string.shutter_pick_template),
                    color = AccentChampagne,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(12.dp))
                CaptureModePickerGroups(
                    minTileWidth = TEMPLATE_TILE_MIN_WIDTH_COMPACT,
                    currentMode = currentMode,
                    hasLiveView = hasLiveView,
                    frameText = frameText,
                    onLoadTemplatePreview = onLoadTemplatePreview,
                    onSelectMode = onSelectMode,
                    mosaicGrid = mosaicGrid,
                    onMosaicGridChange = onMosaicGridChange
                )
            }
        }
    }

    val modeDescription = stringResource(R.string.cd_shutter_template, stringResource(currentMode.labelRes))
    val shutterDescription = stringResource(R.string.cd_shutter_capture, stringResource(currentMode.labelRes))
    val shutterActionLabel = stringResource(R.string.shutter_action_capture)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedVisibility(
            visible = !asSheet && modeExpanded,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.92f),
            // short windows: the picker shrinks, the shutter below it stays
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xEB14161D),
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 10.dp)
                    .widthIn(max = 680.dp) // four columns: the size of most groups
                    .heightIn(max = 640.dp)
                    .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
            ) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                    CaptureModePickerGroups(
                        minTileWidth = TEMPLATE_TILE_MIN_WIDTH,
                        currentMode = currentMode,
                        hasLiveView = hasLiveView,
                        frameText = frameText,
                        onLoadTemplatePreview = onLoadTemplatePreview,
                        onSelectMode = onSelectMode,
                        mosaicGrid = mosaicGrid,
                        onMosaicGridChange = onMosaicGridChange
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GlassBg,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .clickable { onToggleModeMenu() }
                .semantics {
                    role = Role.Button
                    contentDescription = modeDescription
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = captureModeIcon(currentMode),
                    contentDescription = null,
                    tint = AccentChampagne,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(currentMode.labelRes),
                    color = Color.White.copy(alpha = 0.95f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.3.sp
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (modeExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = AccentChampagne,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .size(SHUTTER_SIZE)
                .graphicsLayer {
                    scaleX = pressScale.value
                    scaleY = pressScale.value
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(SHUTTER_SIZE)
                    .graphicsLayer {
                        scaleX = pulseScale.value
                        scaleY = pulseScale.value
                    }
                    .border(2.dp, AccentChampagne.copy(alpha = 0.45f), CircleShape)
            )
            val latestOnClick by rememberUpdatedState(onClick)
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(GlassBg)
                    .border(3.dp, AccentChampagne, CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = shutterDescription
                        // TalkBack / switch access activate via this action; the pointer
                        // detector below only handles touch.
                        onClick(label = shutterActionLabel) {
                            latestOnClick()
                            true
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                pressed = true
                                tryAwaitRelease()
                                pressed = false
                            },
                            onTap = { latestOnClick() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Color.White, Color(0xFFE9E2D4))
                            )
                        )
                )
            }
        }
    }
}

/** Templates by group title, in picker order (booth screen and web remote). Out of season, Christmas comes last. */
internal fun captureModeGroups(today: LocalDate = EventDate.today()): List<Pair<Int, List<CaptureMode>>> {
    val featured = listOf(CaptureMode.FILMSTRIP_3, CaptureMode.GRID_4_GOLD, CaptureMode.HERO_POLAROIDS_4, CaptureMode.POLAROID_FAN_3)
    val mosaics = CaptureMode.entries.filter { it.isMosaic }
    val recap = listOf(CaptureMode.RECAP_HERO_4, CaptureMode.RECAP_YEAR_6, CaptureMode.RECAP_GRID_9)
    val single = listOf(CaptureMode.SINGLE, CaptureMode.BOOMERANG)
    val christmas = R.string.shutter_group_christmas to featured
    val inSeason = today.monthValue >= 11 || today.monthValue == 1 && today.dayOfMonth <= 6
    return listOfNotNull(
        R.string.shutter_group_single to single,
        christmas.takeIf { inSeason },
        R.string.shutter_group_mosaics to mosaics,
        R.string.shutter_group_collages to CaptureMode.entries - (featured + mosaics + recap + single).toSet(),
        R.string.shutter_group_recap to recap,
        christmas.takeUnless { inSeason }
    )
}

@Composable
private fun CaptureModePickerGroups(
    minTileWidth: Dp,
    currentMode: CaptureMode,
    hasLiveView: Boolean,
    frameText: String,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?,
    onSelectMode: (CaptureMode) -> Unit,
    mosaicGrid: Int,
    onMosaicGridChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        remember { captureModeGroups() }.forEach { (groupTitleRes, modes) ->
            Text(text = stringResource(groupTitleRes), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            AdaptiveTileGrid(items = modes, minTileWidth = minTileWidth, modifier = Modifier.selectableGroup()) { mode, tileModifier ->
                TemplatePreviewTile(
                    mode = mode,
                    selected = currentMode == mode,
                    frameText = frameText,
                    onLoadPreview = onLoadTemplatePreview,
                    onClick = { onSelectMode(mode) },
                    mosaicGrid = mosaicGrid,
                    enabled = mode.isAvailable(hasLiveView),
                    modifier = tileModifier
                )
            }
            if (currentMode.isMosaic && currentMode in modes) {
                MosaicGridSelector(count = mosaicGrid, onChange = onMosaicGridChange)
            }
        }
    }
}
