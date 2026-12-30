package de.optibooth.ui

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import de.optibooth.ui.components.reportsTouches
import androidx.compose.ui.unit.Dp
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import de.optibooth.settings.CollageChoice
import de.optibooth.settings.Occasion
import de.optibooth.settings.isSingleFrame

/** Diameter of the centered shutter button; neighbours keep clear of it. */
internal val SHUTTER_SIZE = 96.dp

@Composable
internal fun AnimatedShutterControl(currentMode: CaptureMode, onOpenPicker: () -> Unit, onClick: () -> Unit) {
    // State objects (not delegated values): read inside graphicsLayer only, so the endless pulse
    // invalidates the draw layer instead of recomposing the whole control 60× per second.
    val infiniteTransition = rememberInfiniteTransition(label = "shutterPulse")
    val pulseScale = infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = BoothMotion.breath(),
        label = "pulse"
    )
    var pressed by remember { mutableStateOf(false) }
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "press"
    )

    val modeDescription = stringResource(R.string.cd_shutter_template, stringResource(currentMode.labelRes))
    val shutterDescription = stringResource(R.string.cd_shutter_capture, stringResource(currentMode.labelRes))
    val shutterActionLabel = stringResource(R.string.shutter_action_capture)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GlassBg,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .clickable { onOpenPicker() }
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
                    imageVector = Icons.Rounded.KeyboardArrowUp,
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
            val haptics = LocalHapticFeedback.current
            val latestOnClick by rememberUpdatedState {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClick()
            }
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

/** Templates by group title for the web remote: what fits the event first. */
internal fun captureModeGroups(occasion: Occasion, current: CaptureMode): List<Pair<Int, List<CaptureMode>>> {
    val offered = CollageChoice.forGuests(occasion, current)
    val single = offered.filter { it.isSingleFrame }
    return listOf(
        R.string.shutter_group_single to single,
        R.string.shutter_group_motifs to occasion.motifs,
        R.string.shutter_group_collages to offered - (single + occasion.motifs).toSet()
    )
}
