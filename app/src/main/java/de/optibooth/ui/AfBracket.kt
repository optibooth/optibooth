package de.optibooth.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R

@Composable
internal fun AfBracket(status: AfStatus) {
    val ringColor by animateColorAsState(
        targetValue = when (status) {
            AfStatus.IDLE -> Color.White.copy(alpha = 0.42f)
            AfStatus.FOCUSING -> AccentChampagne
            AfStatus.SUCCESS -> StatusGreen
            AfStatus.FAILED -> StatusRed
            AfStatus.FIXED_FOCUS -> AccentChampagne
        },
        animationSpec = BoothMotion.quick(),
        label = "afColor"
    )
    val afPulseTransition = rememberInfiniteTransition(label = "afPulse")
    val focusPulse = afPulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(BoothMotion.SCENE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "afPulseScale"
    )
    val isFocusing = status == AfStatus.FOCUSING
    val bracketScale = animateFloatAsState(
        targetValue = when (status) {
            AfStatus.SUCCESS -> 0.94f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "afScale"
    )

    Box(
        modifier = Modifier
            .size(116.dp)
            .graphicsLayer {
                val s = bracketScale.value * (if (isFocusing) focusPulse.value else 1f)
                scaleX = s
                scaleY = s
            }
            .border(
                width = if (status == AfStatus.IDLE) 1.5.dp else 2.5.dp,
                color = ringColor,
                shape = RoundedCornerShape(20.dp)
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        if (status != AfStatus.IDLE) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.76f),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = when (status) {
                        AfStatus.FOCUSING -> stringResource(R.string.af_focusing)
                        AfStatus.SUCCESS -> stringResource(R.string.af_success)
                        AfStatus.FAILED -> stringResource(R.string.af_failed)
                        AfStatus.FIXED_FOCUS -> stringResource(R.string.af_fixed_focus)
                        AfStatus.IDLE -> ""
                    },
                    color = ringColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}
