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
 * 2. a camera on the cable, unless that is the last one anyway: nobody plugs one in to use the tablet's own;
 * 3. the camera that was last connected (Ready), if plugged in;
 * 4. the first plugged-in camera by priority;
 * 5. nothing plugged in: the explicit choice, else the last connected, else the top-priority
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
    val onCable = ordered.filter { it.requiresUsb && it.id in connectedIds }.map { it.id }
    return explicit?.takeIf { it in connectedIds }
        ?: last?.takeIf { it in onCable }
        ?: onCable.firstOrNull()
        ?: last?.takeIf { it in connectedIds }
        ?: ordered.firstOrNull { it.id in connectedIds }?.id
        ?: explicit
        ?: last
        ?: ordered.firstOrNull()?.id
}

/**
 * A camera was just plugged in ([added]): the one to change to, or null to stay. An explicit choice of
 * another camera stands, and so does a camera on the cable that is already in use.
 */
fun cameraToPickUp(explicitId: String, activeId: String?, available: List<CameraProviderInfo>, added: Set<String>): String? {
    if (available.firstOrNull { it.id == activeId }?.requiresUsb == true) return null
    val new = available.filter { it.requiresUsb && it.id in added }.minByOrNull { it.priority } ?: return null
    return new.id.takeIf { explicitId.isBlank() || explicitId == it }
}
