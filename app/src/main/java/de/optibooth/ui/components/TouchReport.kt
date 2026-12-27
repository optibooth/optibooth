package de.optibooth.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/** Tells the idle timers that somebody is there. */
val LocalTouchReport = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * For the content of sheets: they are windows of their own, whose touches never reach the activity. Without
 * this the booth counts as abandoned while a guest is still choosing.
 */
fun Modifier.reportsTouches(): Modifier = composed {
    val report = LocalTouchReport.current
    pointerInput(report) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) report()
            }
        }
    }
}
