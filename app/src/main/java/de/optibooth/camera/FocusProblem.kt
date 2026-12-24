package de.optibooth.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Setting on the camera that keeps it from focusing on faces and that the app could not correct. */
enum class FocusProblem {
    /** Switched to manual, possibly on purpose: never changed by the app. */
    MANUAL_FOCUS,
    NOT_CONTINUOUS,
    FOCUS_AREA,
    FACE_RECOGNITION,

    /** A point touched on the camera itself, which it does not let go. */
    FOCUS_POINT
}

/** Problems of a camera that does not tell. */
internal val NO_FOCUS_PROBLEMS: StateFlow<Set<FocusProblem>> = MutableStateFlow(emptySet())
