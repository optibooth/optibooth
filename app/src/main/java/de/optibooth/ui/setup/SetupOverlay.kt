package de.optibooth.ui.setup

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.settings.BuiltInProfiles
import de.optibooth.settings.EventProfile
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.AdaptiveTileGrid
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.OptiboothUiState
import de.optibooth.ui.StatusGreen
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceDark
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.components.LiveViewBackground
import de.optibooth.ui.components.modalSurface
import de.optibooth.ui.settings.EventTextField
import de.optibooth.ui.settings.GuestWifiSection
import de.optibooth.ui.text
import kotlinx.coroutines.flow.StateFlow

private enum class SetupStep(@param:StringRes val title: Int, @param:StringRes val text: Int, val icon: ImageVector) {
    CAMERA(R.string.setup_camera_title, R.string.setup_camera_text, Icons.Rounded.CameraAlt),
    EVENT(R.string.setup_event_title, R.string.setup_event_text, Icons.Rounded.Celebration),
    GUESTS(R.string.setup_guests_title, R.string.setup_guests_text, Icons.Rounded.QrCode2)
}

/**
 * First steps of the operator: camera, event, how guests get their photos. Every choice is an
 * ordinary setting and applies at once, so skipping loses nothing. Shown once after the
 * installation; the settings open it again.
 */
@Composable
internal fun SetupOverlay(
    state: OptiboothUiState,
    liveViewBitmapFlow: StateFlow<Bitmap?>,
    onAction: (OptiboothAction) -> Unit,
    initialStep: Int = 0
) {
    var index by rememberSaveable { mutableIntStateOf(initialStep) }
    val step = SetupStep.entries[index]
    val isLast = index == SetupStep.entries.lastIndex
    BackHandler { if (index > 0) index-- else if (!state.settings.setupPending) onAction(OptiboothAction.FinishSetup(completed = false)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .modalSurface(stringResource(R.string.setup_title))
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepDots(index)
            TextButton(onClick = { onAction(OptiboothAction.FinishSetup(completed = false)) }) {
                Text(stringResource(R.string.setup_skip), color = TextSecondary)
            }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val towards = if (targetState > initialState) 1 else -1
                (slideInHorizontally { it / 6 * towards } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 * towards } + fadeOut())
            },
            label = "setupStep",
            modifier = Modifier.weight(1f).widthIn(max = 640.dp)
        ) { shown ->
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Icon(shown.icon, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(44.dp))
                Text(
                    stringResource(shown.title),
                    color = Color.White,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    stringResource(shown.text),
                    color = TextSecondary,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                when (shown) {
                    SetupStep.CAMERA -> CameraStep(state, liveViewBitmapFlow, onAction)
                    SetupStep.EVENT -> EventStep(state, onAction)
                    SetupStep.GUESTS -> {
                        GuestWifiSection(
                            settings = state.settings,
                            guestWifi = state.guestWifi,
                            textFieldColors = setupFieldColors(),
                            onUpdate = { onAction(OptiboothAction.UpdateSettings(it)) },
                            onRetryHotspot = { onAction(OptiboothAction.RetryGuestHotspot) }
                        )
                        // Android 17 is the first to ask before phones may reach the booth.
                        if (state.settings.setupPending && Build.VERSION.SDK_INT >= 37) {
                            Text(stringResource(R.string.setup_guests_permission), color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp).padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (index > 0) {
                TextButton(onClick = { index-- }) { Text(stringResource(R.string.common_back), color = Color.White) }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }
            Button(
                onClick = { if (isLast) onAction(OptiboothAction.FinishSetup(completed = true)) else index++ },
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(if (isLast) R.string.setup_start else R.string.common_next), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StepDots(current: Int) {
    val description = stringResource(R.string.cd_setup_progress, current + 1, SetupStep.entries.size)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description }
    ) {
        SetupStep.entries.indices.forEach { i ->
            Box(
                Modifier
                    .size(width = if (i == current) 24.dp else 8.dp, height = 8.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) AccentChampagne else GlassBorder)
            )
        }
    }
}

@Composable
private fun CameraStep(state: OptiboothUiState, liveViewBitmapFlow: StateFlow<Bitmap?>, onAction: (OptiboothAction) -> Unit) {
    val camera = state.cameraState
    when {
        camera is CameraState.Ready || camera is CameraState.Capturing -> {
            if (state.cameraTraits.hasLiveView) {
                Box(
                    Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                ) { LiveViewBackground(liveViewBitmapFlow, state.isMirrored, PhotoLook.NONE) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(R.string.setup_camera_ready, (camera as? CameraState.Ready)?.model.orEmpty()),
                    color = Color.White,
                    fontSize = 15.sp
                )
            }
        }
        camera is CameraState.Error && camera.reason == CameraErrorReason.CAMERA_PERMISSION -> Button(
            onClick = { onAction(OptiboothAction.RequestCameraPermission) },
            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.heightIn(min = 52.dp)
        ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.booth_grant_camera_permission), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        camera is CameraState.Error -> Text(camera.text(), color = TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
        else -> CircularProgressIndicator(color = AccentChampagne, strokeWidth = 3.dp)
    }
    Text(
        stringResource(R.string.setup_camera_usb),
        color = TextSecondary,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun EventStep(state: OptiboothUiState, onAction: (OptiboothAction) -> Unit) {
    AdaptiveTileGrid(items = state.profiles.all, minTileWidth = 120.dp, modifier = Modifier.selectableGroup()) { profile, tileModifier ->
        val selected = profile.id == state.profiles.activeId
        val shape = RoundedCornerShape(16.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = tileModifier
                .clip(shape)
                .background(SurfaceCard)
                .border(if (selected) 2.dp else 1.dp, if (selected) AccentChampagne else GlassBorder, shape)
                .selectable(selected = selected, role = Role.RadioButton) { onAction(OptiboothAction.ApplyProfile(profile.id)) }
                .padding(horizontal = 8.dp, vertical = 16.dp)
        ) {
            Icon(profile.icon, contentDescription = null, tint = if (selected) AccentChampagne else Color.White, modifier = Modifier.size(28.dp))
            Text(
                profile.name,
                color = if (selected) AccentChampagne else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    EventTextField(state.settings, setupFieldColors()) { onAction(OptiboothAction.UpdateSettings(it)) }
}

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
