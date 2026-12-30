package de.optibooth.ui.setup

import de.optibooth.ui.components.LiveFrames
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.settings.BuiltInProfiles
import de.optibooth.ui.components.TemplateLoader
import de.optibooth.settings.EventProfile
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.OptiboothUiState
import de.optibooth.ui.QrShareCard
import de.optibooth.ui.SetupStep
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.components.EventTitle
import de.optibooth.ui.components.FramedLiveView
import de.optibooth.ui.components.modalSurface
import de.optibooth.ui.components.rememberFrameOnShow
import de.optibooth.ui.components.textOnFrame
import de.optibooth.ui.glassBorderBrush
import de.optibooth.ui.launch.opensLikeALens
import de.optibooth.ui.settings.EventTextField
import de.optibooth.ui.settings.HotspotStatus
import de.optibooth.ui.settings.ManualWifiFields
import de.optibooth.ui.text
import kotlinx.coroutines.flow.StateFlow

/**
 * First steps of the operator, over the picture of the running booth: the camera opens, the event
 * dresses the picture, the first photo is taken and a phone fetches it. Every choice is an ordinary
 * setting and applies at once, so skipping loses nothing. Shown once after the installation; the
 * settings open it again. The photo itself is taken on the booth screen, see [OptiboothUiState.isSetupInFront].
 */
@Composable
internal fun SetupOverlay(
    state: OptiboothUiState,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    onAction: (OptiboothAction) -> Unit,
    liveFrames: LiveFrames = LiveFrames.None,
    onLoadTemplatePrint: TemplateLoader = { _, _, _ -> null }
) {
    val step = state.setup.step
    fun go(to: SetupStep) = onAction(OptiboothAction.GoToSetupStep(to))
    BackHandler {
        when {
            step.ordinal > 0 -> go(SetupStep.entries[step.ordinal - 1])
            !state.settings.setupPending -> onAction(OptiboothAction.FinishSetup(completed = false))
        }
    }
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .modalSurface(stringResource(R.string.setup_title))
    ) {
        val isWide = maxWidth > maxHeight && maxWidth >= WIDE_MIN
        val panelWidth = min(PANEL_WIDTH, maxWidth * 0.46f)
        var panelHeight by remember { mutableIntStateOf(0) }
        // The code needs room to be scanned: above a tall panel it would shrink to a stamp.
        val codeInPanel = !isWide && panelHeight > 0 && maxHeight - TOP_BAR - with(density) { panelHeight.toDp() } < CODE_MIN_HEIGHT
        val clear = if (isWide) {
            PaddingValues(start = 24.dp, top = 52.dp, bottom = 24.dp, end = panelWidth + 48.dp)
        } else {
            PaddingValues(start = 16.dp, end = 16.dp, top = TOP_BAR, bottom = with(density) { panelHeight.toDp() } + 24.dp)
        }
        Stage(state, liveViewBitmapFlow, clear, liveFrames, onLoadTemplatePrint)

        AnimatedVisibility(
            visible = step == SetupStep.GUESTS && state.setup.photo != null && !codeInPanel,
            enter = fadeIn(BoothMotion.standard()),
            exit = fadeOut(BoothMotion.quick())
        ) {
            Box(Modifier.fillMaxSize().background(SurfaceDark.copy(alpha = 0.72f)).safeDrawingPadding().padding(clear), contentAlignment = Alignment.Center) {
                FirstPhoto(state, onAction)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().safeDrawingPadding().padding(start = 20.dp, end = if (isWide) panelWidth + 32.dp else 20.dp, top = 8.dp).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepDots(step.ordinal)
            SkipButton(onAction)
        }

        Box(
            modifier = Modifier
                .align(if (isWide) Alignment.CenterEnd else Alignment.BottomCenter)
                .safeDrawingPadding()
                .imePadding()
                .padding(if (isWide) 24.dp else 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .then(if (isWide) Modifier.width(panelWidth) else Modifier.widthIn(max = 640.dp).fillMaxWidth())
                    .onSizeChanged { panelHeight = it.height }
                    .clip(PanelShape)
                    .background(PanelColor)
                    .border(1.dp, glassBorderBrush(), PanelShape)
            ) {
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val towards = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(BoothMotion.scene()) { it / 4 * towards } + fadeIn(BoothMotion.standard())) togetherWith
                            (slideOutHorizontally(BoothMotion.scene()) { -it / 4 * towards } + fadeOut(BoothMotion.quick())) using
                            SizeTransform(clip = false) { _, _ -> BoothMotion.scene() }
                    },
                    label = "setupStep",
                    modifier = Modifier.weight(1f, fill = false)
                ) { shown ->
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = PANEL_PADDING, end = PANEL_PADDING, top = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (shown) {
                            SetupStep.CAMERA -> CameraStep(state)
                            SetupStep.EVENT -> EventStep(state, onAction)
                            SetupStep.PHOTO -> StepTexts(R.string.setup_photo_title, R.string.setup_photo_text)
                            SetupStep.GUESTS -> {
                                if (codeInPanel && state.setup.photo != null) FirstPhotoCode(state, 180.dp, onAction)
                                GuestsStep(state, onAction)
                            }
                        }
                    }
                }
                StepButtons(state, ::go, onAction)
            }
        }
    }
}

/** What lies behind the panel: prints until the camera delivers, then the live picture of the event. */
@Composable
private fun Stage(
    state: OptiboothUiState,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    clear: PaddingValues,
    liveFrames: LiveFrames,
    onLoadTemplatePrint: TemplateLoader
) {
    val step = state.setup.step
    val live = liveViewBitmapFlow.collectAsStateWithLifecycle()
    val hasPicture by remember { derivedStateOf { live.value != null } }
    val frame = rememberFrameOnShow(state.settings, state.availableFrames)
    val printsTitle = state.availableFrames.any { it.id == frame && it.isDesign }
    // The first step belongs to the camera image alone; the event dresses it.
    val dressed = step != SetupStep.CAMERA
    FramedLiveView(
        liveViewBitmapFlow = liveViewBitmapFlow,
        isMirrored = state.isMirrored,
        photoLook = if (dressed) state.settings.photoLook else PhotoLook.NONE,
        frameId = frame.takeIf { dressed },
        frameText = state.settings.textOnFrame(frame),
        frameRevision = state.frameRevision,
        frames = liveFrames,
        // The title stands above a picture whose frame does not print it, not on it.
        clear = if (step == SetupStep.EVENT && !printsTitle && state.settings.frameText.isNotBlank()) clear.below(TITLE_HEIGHT) else clear,
        standIn = !hasPicture
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.22f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))
        )
    )
    // The title is printed on collages and by the app's frames, and stands on the start screen.
    AnimatedVisibility(visible = step == SetupStep.EVENT && !printsTitle, enter = fadeIn(BoothMotion.scene()), exit = fadeOut(BoothMotion.quick())) {
        Box(Modifier.safeDrawingPadding().padding(clear).fillMaxWidth().height(TITLE_HEIGHT), contentAlignment = Alignment.Center) {
            EventTitle(state.settings.frameText, state.profiles.activeId, fontSize = 38.sp, maxLines = 1)
        }
    }

    // The lens opens onto the first camera image; a camera that is lost later does not close it again.
    val lens = remember { Animatable(if (hasPicture || dressed) 1f else 0f) }
    LaunchedEffect(hasPicture, dressed) {
        if (hasPicture || dressed) lens.animateTo(1f, BoothMotion.grand())
    }
    if (lens.value < 1f) {
        Box(Modifier.fillMaxSize().opensLikeALens { lens.value }.background(Brush.radialGradient(listOf(Color(0xFF2A2620), SurfaceDark)))) {
            PrintShowcase(state.settings.frameText, onLoadTemplatePrint, Modifier.safeDrawingPadding().padding(clear))
        }
    }
}

/** The photo just taken and its QR code, side by side like on a table. */
@Composable
private fun FirstPhoto(state: OptiboothUiState, onAction: (OptiboothAction) -> Unit) {
    val setup = state.setup
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val qrSize = min(maxWidth * 0.36f, maxHeight * 0.5f).coerceIn(112.dp, 220.dp)
        val side = min(maxWidth - qrSize - 56.dp, maxHeight * 0.9f).coerceAtLeast(96.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            setup.preview?.let { Print(it, angle = -4f, maxSide = side, modifier = Modifier.weight(1f, fill = false)) }
            FirstPhotoCode(state, qrSize, onAction)
        }
    }
}

@Composable
private fun FirstPhotoCode(state: OptiboothUiState, qrSize: Dp, onAction: (OptiboothAction) -> Unit) {
    val setup = state.setup
    Box(contentAlignment = Alignment.TopEnd, modifier = Modifier.widthIn(max = 260.dp)) {
        AnimatedVisibility(visible = setup.qr != null || setup.isOffline, enter = fadeIn(BoothMotion.standard()) + scaleIn(BoothMotion.drop(), initialScale = 0.7f)) {
            QrShareCard(
                qrBitmap = setup.qr,
                qrSizeDp = qrSize.value.toInt(),
                isOffline = setup.isOffline,
                onAllowNetwork = if (state.isNetworkAllowed) null else { { onAction(OptiboothAction.AllowNetwork) } },
                wifiQr = state.guestWifi.qr,
                wifiSsid = state.guestWifi.credentials?.ssid,
                photoKey = setup.photo?.name.orEmpty()
            )
        }
        AnimatedVisibility(visible = setup.hasArrived, enter = fadeIn(BoothMotion.quick()) + scaleIn(BoothMotion.drop(), initialScale = 0.2f)) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = StatusGreen,
                modifier = Modifier.size(56.dp).background(Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun StepTexts(@StringRes title: Int, @StringRes text: Int?) {
    Text(
        stringResource(title),
        color = Color.White,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() }
    )
    if (text != null) Text(stringResource(text), color = TextSecondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
}

@Composable
private fun ColumnScope.CameraStep(state: OptiboothUiState) {
    val camera = state.cameraState
    val works = camera is CameraState.Ready || camera is CameraState.Capturing
    StepTexts(R.string.setup_camera_title, if (works) R.string.setup_camera_text_ready else R.string.setup_camera_text)
    when {
        works -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.setup_camera_ready, (camera as? CameraState.Ready)?.model.orEmpty()), color = Color.White, fontSize = 15.sp)
        }
        state.needsCameraPermission -> Unit // the button below starts it
        camera is CameraState.Error -> Text(camera.text(), color = TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
        else -> CircularProgressIndicator(color = AccentChampagne, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.CenterHorizontally).size(28.dp))
    }
    Text(stringResource(R.string.setup_camera_usb), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
}

@Composable
private fun EventStep(state: OptiboothUiState, onAction: (OptiboothAction) -> Unit) {
    StepTexts(R.string.setup_event_title, null)
    val haptics = LocalHapticFeedback.current
    Row(
        // Runs to the edges of the panel, so that a cut tile tells there is more.
        modifier = Modifier.bleed(PANEL_PADDING).horizontalScroll(rememberScrollState()).padding(horizontal = PANEL_PADDING).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        state.profiles.all.forEach { profile ->
            EventTile(profile, selected = profile.id == state.profiles.activeId) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onAction(OptiboothAction.ApplyProfile(profile.id))
            }
        }
    }
    EventTextField(state.settings, setupFieldColors()) { onAction(OptiboothAction.UpdateSettings(it)) }
}

@Composable
private fun EventTile(profile: EventProfile, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val fill by animateColorAsState(if (selected) AccentChampagne else SurfaceCard, BoothMotion.standard(), label = "eventFill")
    val ink by animateColorAsState(if (selected) Color.Black else Color.White, BoothMotion.standard(), label = "eventInk")
    val lift by animateFloatAsState(if (selected) 1f else 0f, BoothMotion.drop(), label = "eventLift")
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) view.bringIntoView() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .bringIntoViewRequester(view)
            .width(116.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, GlassBorder, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp)
    ) {
        Icon(
            profile.icon,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(28.dp).graphicsLayer {
                scaleX = 1f + lift * 0.18f
                scaleY = 1f + lift * 0.18f
                rotationZ = lift * -8f
            }
        )
        Text(profile.name, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private class WifiChoice(val mode: GuestWifiMode, val icon: ImageVector, @param:StringRes val title: Int)

@Composable
private fun GuestsStep(state: OptiboothUiState, onAction: (OptiboothAction) -> Unit) {
    val setup = state.setup
    if (setup.hasArrived) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            StepTexts(R.string.setup_arrived_title, R.string.setup_arrived_text)
        }
        return
    }
    if (setup.photo != null) StepTexts(R.string.setup_try_title, R.string.setup_try_text) else StepTexts(R.string.setup_guests_title, R.string.setup_guests_text)
    val settings = state.settings
    val choices = listOfNotNull(
        WifiChoice(GuestWifiMode.OFF, Icons.Rounded.Wifi, R.string.setup_wifi_same),
        WifiChoice(GuestWifiMode.MANUAL, Icons.Rounded.Router, R.string.setup_wifi_other),
        WifiChoice(GuestWifiMode.APP_HOTSPOT, Icons.Rounded.WifiTethering, R.string.setup_wifi_none).takeIf { state.guestWifi.canOpenHotspot }
    )
    val haptics = LocalHapticFeedback.current
    Text(stringResource(R.string.setup_wifi_question), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { choice ->
            val selected = settings.guestWifiMode == choice.mode
            val shape = RoundedCornerShape(16.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(SurfaceCard)
                    .border(if (selected) 2.dp else 1.dp, if (selected) AccentChampagne else GlassBorder, shape)
                    .selectable(selected = selected, role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onAction(OptiboothAction.UpdateSettings { it.copy(guestWifiMode = choice.mode) })
                    }
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                Icon(choice.icon, contentDescription = null, tint = if (selected) AccentChampagne else Color.White, modifier = Modifier.size(24.dp))
                Text(stringResource(choice.title), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
            }
        }
    }
    AnimatedVisibility(
        visible = settings.guestWifiMode == GuestWifiMode.MANUAL,
        enter = fadeIn(BoothMotion.standard()) + expandVertically(BoothMotion.standard()),
        exit = fadeOut(BoothMotion.quick()) + shrinkVertically(BoothMotion.standard())
    ) { ManualWifiFields(settings, setupFieldColors()) { onAction(OptiboothAction.UpdateSettings(it)) } }
    AnimatedVisibility(visible = state.guestWifi.canOpenHotspot && settings.guestWifiMode == GuestWifiMode.APP_HOTSPOT) {
        HotspotStatus(state.guestWifi.hotspot, onRetry = { onAction(OptiboothAction.RetryGuestHotspot) })
    }
    // Without a photo there is no QR code that could ask; Android 17 is the first to want an answer.
    if (setup.photo == null && settings.setupPending && !state.isNetworkAllowed && Build.VERSION.SDK_INT >= 37) {
        Text(stringResource(R.string.setup_guests_permission), color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** One thing to do per step; everything else is quieter. */
@Composable
private fun StepButtons(state: OptiboothUiState, go: (SetupStep) -> Unit, onAction: (OptiboothAction) -> Unit) {
    val step = state.setup.step
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (step) {
            SetupStep.CAMERA -> Spacer(Modifier.width(1.dp))
            SetupStep.GUESTS -> if (state.setup.photo != null) {
                TextButton(onClick = { go(SetupStep.PHOTO) }) {
                    Icon(Icons.Rounded.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.setup_photo_again), color = Color.White)
                }
            } else {
                BackButton { go(SetupStep.PHOTO) }
            }
            else -> BackButton { go(SetupStep.entries[step.ordinal - 1]) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            when (step) {
                SetupStep.CAMERA -> if (state.needsCameraPermission) {
                    PrimaryButton(R.string.setup_camera_start, Icons.Rounded.CameraAlt) { onAction(OptiboothAction.RequestCameraPermission) }
                } else {
                    PrimaryButton(R.string.common_next) { go(SetupStep.EVENT) }
                }
                SetupStep.EVENT -> PrimaryButton(R.string.common_next) { go(SetupStep.PHOTO) }
                SetupStep.PHOTO -> {
                    TextButton(onClick = { go(SetupStep.GUESTS) }) { Text(stringResource(R.string.setup_photo_later), color = TextSecondary) }
                    PrimaryButton(R.string.setup_photo_take, Icons.Rounded.CameraAlt, enabled = state.cameraState is CameraState.Ready) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onAction(OptiboothAction.TakeSetupPhoto)
                    }
                }
                SetupStep.GUESTS -> PrimaryButton(R.string.setup_start) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onAction(OptiboothAction.FinishSetup(completed = true))
                }
            }
        }
    }
}

@Composable
private fun PrimaryButton(@StringRes label: Int, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.heightIn(min = 52.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) = TextButton(onClick = onClick) { Text(stringResource(R.string.common_back), color = Color.White) }

@Composable
private fun SkipButton(onAction: (OptiboothAction) -> Unit) = TextButton(onClick = { onAction(OptiboothAction.FinishSetup(completed = false)) }) {
    Text(stringResource(R.string.setup_skip), color = Color.White.copy(alpha = 0.85f))
}

@Composable
private fun StepDots(current: Int) {
    val description = stringResource(R.string.cd_setup_progress, current + 1, SetupStep.entries.size)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description }
    ) {
        SetupStep.entries.indices.forEach { i ->
            val width by animateDpAsState(if (i == current) 24.dp else 8.dp, BoothMotion.drop(), label = "stepDot")
            Box(
                Modifier
                    .size(width = width, height = 8.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) AccentChampagne else Color.White.copy(alpha = 0.35f))
            )
        }
    }
}

private val OptiboothUiState.needsCameraPermission: Boolean
    get() = (cameraState as? CameraState.Error)?.reason == CameraErrorReason.CAMERA_PERMISSION

private val EventProfile.icon: ImageVector
    get() = when (id) {
        BuiltInProfiles.PARTY_ID -> Icons.Rounded.Celebration
        BuiltInProfiles.CHRISTMAS_ID -> Icons.Rounded.Park
        BuiltInProfiles.NEW_YEAR_ID -> Icons.Rounded.AutoAwesome
        BuiltInProfiles.WEDDING_ID -> Icons.Rounded.Favorite
        BuiltInProfiles.BIRTHDAY_ID -> Icons.Rounded.Cake
        else -> Icons.Rounded.Bookmark
    }

@Composable
private fun setupFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = AccentChampagne,
    unfocusedBorderColor = GlassBorder,
    focusedLabelColor = AccentChampagne,
    unfocusedLabelColor = Color.White.copy(alpha = 0.6f)
)

@Composable
private fun PaddingValues.below(more: Dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(calculateStartPadding(direction), calculateTopPadding() + more, calculateEndPadding(direction), calculateBottomPadding())
}

/** As wide as its parent plus [by] on both sides. */
private fun Modifier.bleed(by: Dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

private val PanelShape = RoundedCornerShape(28.dp)
private val PanelColor = Color(0xF014161D)
private val PANEL_WIDTH = 400.dp
private val PANEL_PADDING = 24.dp
private val TOP_BAR = 72.dp
private val TITLE_HEIGHT = 64.dp
private val CODE_MIN_HEIGHT = 300.dp

/** From here on the panel stands beside the picture instead of below it. */
private val WIDE_MIN = 600.dp
