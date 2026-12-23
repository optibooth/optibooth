package de.optibooth.ui

import androidx.compose.runtime.Immutable
import de.optibooth.camera.CameraProviderInfo

/** One camera row in a picker. */
@Immutable
data class CameraOption(
    val info: CameraProviderInfo,
    /** Hardware detectable right now (USB enumerated, lens present). */
    val connected: Boolean,
    /** The camera the booth currently drives. */
    val active: Boolean
)

/**
 * What every camera picker shows (quick menu, settings tab, "camera unavailable" overlay). Single
 * source of truth so the surfaces never disagree about which camera is active or offered.
 */
@Immutable
data class CameraPickerState(
    val active: CameraProviderInfo?,
    /** Connected cameras plus the active one (even while unplugged), by priority. */
    val selectable: List<CameraOption>
) {
    /** Connected cameras the booth could switch to right now. */
    val alternatives: List<CameraOption> get() = selectable.filter { it.connected && !it.active }

    /** A choice exists: more than one camera to pick from. */
    val hasChoice: Boolean get() = selectable.size > 1
}

fun cameraPicker(
    available: List<CameraProviderInfo>,
    connectedIds: Set<String>,
    activeId: String?
): CameraPickerState {
    val ordered = available.sortedWith(compareBy({ it.priority }, { it.id }))
    return CameraPickerState(
        active = ordered.firstOrNull { it.id == activeId },
        selectable = ordered
            .filter { it.id in connectedIds || it.id == activeId }
            .map { CameraOption(it, connected = it.id in connectedIds, active = it.id == activeId) }
    )
}

/**
 * Camera to open on app start:
 * 1. the operator's explicit choice, if plugged in;
 * 2. the camera that was last connected (Ready), if plugged in;
 * 3. the first plugged-in camera by priority;
 * 4. nothing plugged in: the explicit choice, else the last connected, else the top-priority
 *    camera, so the booth waits for the camera it is meant to use and offers the picker.
 */
fun startupCamera(
    explicitId: String,
    lastConnectedId: String?,
    available: List<CameraProviderInfo>,
    connectedIds: Set<String>
): String? {
    val ordered = available.sortedWith(compareBy({ it.priority }, { it.id }))
    val known = ordered.mapTo(HashSet()) { it.id }
    val explicit = explicitId.takeIf { it.isNotBlank() && it in known }
    val last = lastConnectedId?.takeIf { it.isNotBlank() && it in known }
    return explicit?.takeIf { it in connectedIds }
        ?: last?.takeIf { it in connectedIds }
        ?: ordered.firstOrNull { it.id in connectedIds }?.id
        ?: explicit
        ?: last
        ?: ordered.firstOrNull()?.id
}
