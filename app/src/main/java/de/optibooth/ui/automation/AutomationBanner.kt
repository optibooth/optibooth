package de.optibooth.ui.automation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.ui.GlassBg

private val AutomationAmber = Color(0xFFFFB300)

/**
 * "Being driven by automation" indicator: amber screen edge (like a browser under WebDriver)
 * plus a top-center pill. Draw-only: no touch handling and no semantics, so it can't intercept
 * the taps or the node lookups of the automation it announces.
 */
@Composable
fun AutomationBanner(label: String?, modifier: Modifier = Modifier) {
    // Keep the last label during the fade-out instead of snapping to empty text.
    val lastLabel = remember { LabelHolder() }
    if (label != null) lastLabel.value = label
    AnimatedVisibility(
        visible = label != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize().clearAndSetSemantics {}
    ) {
        Box(Modifier.fillMaxSize().border(4.dp, AutomationAmber.copy(alpha = 0.85f))) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GlassBg,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    // Same band as the top status row (12 dp inset, 48 dp = 20 dp icon + 2 × 14 dp):
                    // its center is free on tablets; live-view hints below stay uncovered.
                    .padding(top = 12.dp)
                    .border(1.dp, AutomationAmber, RoundedCornerShape(24.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SmartToy,
                        contentDescription = null,
                        tint = AutomationAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.automation_banner, lastLabel.value),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Plain (non-snapshot) holder: written during composition without triggering recomposition. */
private class LabelHolder(var value: String = "")
