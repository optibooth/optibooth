package de.optibooth.ui.components

import kotlin.math.abs

/**
 * Where a tap on the live view means "focus here": on the picture, away from the controls. Someone who
 * just misses a button must not move the focus. All values in dp, measured inside the system bars.
 */
internal object FocusTapArea {
    /** Status pill and buttons at the top, with a finger's width below them. */
    const val TOP = 92f
    /** Look pill and photo preview at the bottom corners. */
    const val BOTTOM = 96f
    /** Template pill and shutter in the middle. */
    const val CONTROLS_HEIGHT = 212f
    const val CONTROLS_HALF_WIDTH = 150f

    fun contains(x: Float, y: Float, width: Float, height: Float): Boolean {
        val fromBottom = height - y
        return x in 0f..width && y >= TOP && fromBottom >= BOTTOM &&
            (fromBottom >= CONTROLS_HEIGHT || abs(x - width / 2) >= CONTROLS_HALF_WIDTH)
    }
}
