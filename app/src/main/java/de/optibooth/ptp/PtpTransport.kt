package de.optibooth.ptp

/** Raw USB pipes used by [PtpSession]; abstracted so the container logic is unit-testable. */
interface PtpTransport {
    /** @return bytes read, 0 on zero-length packet, negative on error/timeout. */
    fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int

    /** @return bytes written, negative on error. */
    fun bulkOut(buffer: ByteArray, length: Int, timeoutMs: Int): Int

    /** @return bytes read from the interrupt pipe, or <= 0 if none / unsupported. */
    fun interruptIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int

    val interruptPacketSize: Int

    /** Class request "PTP Device Reset" (0x66). Does not lift an endpoint halt, see [clearHalt]. */
    fun deviceReset(): Int

    /**
     * Lifts the halt of a stalled bulk/interrupt pipe on both ends and restarts the data toggles.
     * Until then every bulk transfer fails at once, across reconnects, while control requests work.
     */
    fun clearHalt(): Boolean

    /** Class request "Get Device Status" (0x67): PTP response code, or negative if unanswered. */
    fun deviceStatus(): Int

    /**
     * Pipe state for the log after a failed transfer. Android hides the errno; a halted pipe means
     * the body refused the transfer, an intact one points to the host or the cable/hub.
     */
    fun describePipes(): String = ""
}
