package de.optibooth.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.CameraState

@Composable
internal fun GlassIconPill(
    icon: ImageVector,
    label: String?,
    contentDescription: String,
    tint: Color,
    highlighted: Boolean,
    /** On/off state of a switch; null: a plain button. */
    checked: Boolean? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = GlassBg,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp) // icon only: a circle
            .border(
                1.dp,
                glassBorderBrush(highlighted = highlighted, accent = tint),
                RoundedCornerShape(24.dp)
            )
            .clip(RoundedCornerShape(24.dp))
            .then(
                if (checked != null) Modifier.toggleable(checked, role = Role.Switch) { onClick() }
                else Modifier.clickable(role = Role.Button, onClick = onClick)
            )
            .semantics { this.contentDescription = if (label == null) contentDescription else "$contentDescription, $label" }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = if (label != null) 14.dp else 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            if (label != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    color = tint,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
internal fun StatusPill(
    cameraState: CameraState,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    /** The menu behind the pill holds something the operator has to act on. */
    warning: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val (dotColor, label) = when (cameraState) {
        is CameraState.Ready -> StatusGreen to cameraState.model
        is CameraState.Capturing -> AccentChampagne to stringResource(R.string.capture_in_progress)
        is CameraState.Connecting -> Color(0xFF60A5FA) to stringResource(R.string.camera_status_connecting)
        is CameraState.Disconnected -> StatusRed to stringResource(R.string.camera_status_disconnected)
        is CameraState.Error -> StatusRed to cameraState.text()
    }
    val arrowRotation by animateFloatAsState(
        targetValue = if (highlighted) 180f else 0f,
        animationSpec = tween(180),
        label = "statusPillArrow"
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = GlassBg,
        modifier = modifier
            .heightIn(min = 48.dp)
            .border(1.dp, glassBorderBrush(highlighted = highlighted), RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f, fill = false)
            )
            if (warning) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(Icons.Rounded.WarningAmber, stringResource(R.string.cd_camera_warning), tint = StatusRed, modifier = Modifier.size(18.dp))
            }
            if (onClick != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_camera_menu),
                    tint = if (highlighted) AccentChampagne else Color.White.copy(alpha = 0.7f),
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = arrowRotation }
                )
            }
        }
    }
}
