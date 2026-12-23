package de.optibooth.usb

/** Which of the plugged-in USB devices is the camera (pure, JVM-tested). */
class UsbCameraSelection(private val knownVendorIds: Set<Int>) {

    /**
     * Hubs, displays and webcams have no PTP interface and are ignored. A device of a known camera
     * vendor counts even without one: it is in the wrong USB mode and the operator gets a hint.
     */
    fun isCamera(device: Candidate): Boolean = device.usable || device.vendorId in knownVendorIds

    /** @param rejected opened before and found not controllable (phone, camera in MTP mode). */
    data class Candidate(val vendorId: Int, val hasPtp: Boolean, val rejected: Boolean = false) {
        val usable: Boolean get() = hasPtp && !rejected
    }

    /** Known vendor with PTP, then any PTP device, then a known vendor in the wrong USB mode. */
    fun <T> pick(devices: Collection<T>, candidate: (T) -> Candidate): T? = devices
        .map { it to candidate(it) }
        .filter { (_, c) -> isCamera(c) }
        .minByOrNull { (_, c) -> if (!c.usable) 2 else if (c.vendorId in knownVendorIds) 0 else 1 }
        ?.first
}
