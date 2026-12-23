package de.optibooth.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics

/*
 * In-window modals (settings, preset sheet, device list) stay inside the activity window on
 * purpose: a platform Dialog window would drop the kiosk's immersive/system-bar state and its
 * own back dispatching. These modifiers give such overlays dialog semantics instead.
 */

/**
 * The visible surface of an in-window modal: announced as a pane with [title], traversed as
 * one group, and a pointer hit target, so touches on its empty areas never reach the scrim or
 * the content below (Compose dispatches to the topmost hit sibling only). Unlike `clickable {}`
 * it does not turn the surface into a button for accessibility services.
 *
 * MUST NOT consume: a parent consuming in the Main pass cancels the children's tap and scroll
 * detectors on the first move event (real fingers always jitter; `adb input tap` does not).
 */
fun Modifier.modalSurface(title: String): Modifier = this
    .semantics {
        paneTitle = title
        isTraversalGroup = true
    }
    .pointerInput(Unit) {}

/**
 * The scrim behind an in-window modal: tap-to-dismiss for touch users, invisible to
 * accessibility services (they dismiss via back, the surface carries the pane semantics).
 * Apply it to a full-size sibling *behind* the surface, never to the surface's parent: it
 * clears the semantics of everything inside the node it is applied to.
 */
fun Modifier.modalScrim(onDismiss: () -> Unit): Modifier = this
    .clearAndSetSemantics {}
    .clickable(interactionSource = null, indication = null, onClick = onDismiss)

/**
 * Content that lies underneath an open in-window modal: removed from the accessibility tree
 * while [inert], so screen readers can't move focus behind the modal.
 */
fun Modifier.inertUnderModal(inert: Boolean): Modifier =
    if (inert) this.clearAndSetSemantics {} else this
