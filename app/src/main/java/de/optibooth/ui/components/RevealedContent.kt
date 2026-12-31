package de.optibooth.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Height of the row above the content that was tapped to open it: it stays on screen too. */
private val OPENER_HEIGHT = 80.dp

/**
 * Content that a tap on the row above opens and closes. While it opens, the list around it scrolls
 * along: at the lower edge of the screen it would otherwise open out of sight. Content taller than
 * the screen stops with its opener at the top. Content that was open from the start scrolls nothing.
 *
 * Only for content opened by a tap; what appears by itself must not move the list.
 */
@Composable
internal fun RevealedContent(visible: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val opening = remember { MutableTransitionState(visible) }
    opening.targetState = visible
    val view = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val openerHeight = with(LocalDensity.current) { OPENER_HEIGHT.toPx() }

    LaunchedEffect(visible) {
        if (!visible || opening.isIdle) return@LaunchedEffect
        fun follow() = launch { view.bringIntoView(size.toSize().let { Rect(0f, -openerHeight, it.width, it.height) }) }
        // The list can only scroll as far as the content has grown, so every step of it counts.
        snapshotFlow { size to opening.isIdle }.takeWhile { (_, done) -> !done }.collect { follow() }
        withFrameNanos { }
        follow()
    }
    AnimatedVisibility(
        visibleState = opening,
        modifier = modifier.onSizeChanged { size = it }.bringIntoViewRequester(view),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Column(content = content)
    }
}
