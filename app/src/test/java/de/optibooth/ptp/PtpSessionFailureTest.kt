package de.optibooth.ptp

import de.optibooth.camera.driver.sony.SonyPtp
import de.optibooth.ptp.FakePtpCamera.Companion.container
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Transport failure paths: every one must surface as [PtpTransportException] (→ session reset). */
class PtpSessionFailureTest {

    /** Scripted bulk-IN results: a chunk, or an Int (0 = ZLP, < 0 = error). */
    private class ScriptedTransport(script: List<Any>) : PtpTransport {
        val pending = ArrayDeque(script)
        override fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int =
            when (val next = pending.removeFirstOrNull() ?: -1) {
                is Int -> next
                is ByteArray -> next.copyInto(buffer).let { next.size }
                else -> error("bad script")
            }

        override fun bulkOut(buffer: ByteArray, length: Int, timeoutMs: Int): Int = length
        override fun interruptIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int = -1
        override val interruptPacketSize: Int = 0
        override fun deviceReset(): Int = 0
        override fun clearHalt(): Boolean = true
        override fun deviceStatus(): Int = PtpSession.RC_OK
    }

    private fun ok(txId: Int) = container(PtpSession.TYPE_RESPONSE, PtpSession.RC_OK, txId)

    private fun transportError(block: () -> Unit): PtpTransportException {
        val err = runCatching(block).exceptionOrNull()
        assertTrue("expected PtpTransportException, got $err", err is PtpTransportException)
        return err as PtpTransportException
    }

    @Test
    fun bulkInErrorMidContainerIsATransportError() {
        val data = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, ByteArray(100))
        val ptp = PtpSession(ScriptedTransport(listOf(data.copyOfRange(0, 40), -1)), readBufferSize = 64)

        transportError { ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(1)) }
    }

    @Test
    fun bulkInErrorMidStreamedContainerIsATransportError() {
        val data = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, ByteArray(100))
        val ptp = PtpSession(ScriptedTransport(listOf(data.copyOfRange(0, 40), -7)), readBufferSize = 64)

        transportError { ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { _, _, _ -> }) }
    }

    @Test
    fun zeroLengthPacketsBeforeAHeaderAreRetried() {
        val ptp = PtpSession(ScriptedTransport(listOf(0, 0, 0, 0, ok(1))), readBufferSize = 64)

        assertTrue(ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(1)).isOk)
    }

    @Test
    fun endlessZeroLengthPacketsAreATransportError() {
        val ptp = PtpSession(ScriptedTransport(List(5) { 0 } + listOf(ok(1))), readBufferSize = 64)

        transportError { ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(1)) }
    }

    @Test
    fun zeroLengthPacketMidContainerIsATransportError() {
        // A ZLP ends the USB transfer: the container is truncated, reading on would mix in the response.
        val data = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, ByteArray(100))
        val ptp = PtpSession(ScriptedTransport(listOf(data.copyOfRange(0, 40), 0, ok(1))), readBufferSize = 64)

        transportError { ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(1)) }
    }

    @Test
    fun staleDataOfAnAbortedDownloadNeverReachesTheSink() {
        val stalePayload = ByteArray(90) { 0x55 }
        val payload = ByteArray(50) { it.toByte() }
        val script = listOf(
            container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 99, stalePayload), // previous transaction
            ok(99),
            container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, payload),
            ok(1)
        )
        val ptp = PtpSession(ScriptedTransport(script), readBufferSize = 256)
        val sink = ByteArrayOutputStream()

        assertTrue(ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { b, o, l -> sink.write(b, o, l) }))

        assertArrayEquals(payload, sink.toByteArray())
    }

    @Test
    fun staleDataIsDrainedEvenIfItsHeaderClaimsMoreThanTheBufferedCap() {
        // Buffered (sink-less) reads cap containers at MAX_CONTAINER_BYTES; a stale one is drained instead.
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(PtpSession.MAX_CONTAINER_BYTES + 13).putShort(PtpSession.TYPE_DATA.toShort())
            .putShort(PtpSession.OP_GET_OBJECT.toShort()).putInt(42).array()
        val ptp = PtpSession(ScriptedTransport(listOf(header, -1)), readBufferSize = 64)

        // drained until the stream stalls: a transport error, not a 64 MB allocation
        transportError { ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(1)) }
    }

    @Test
    fun onlyStaleContainersIsATransportError() {
        val script = List(PtpSession.MAX_CONTAINERS_PER_TRANSACTION) { ok(500 + it) }
        val ptp = PtpSession(ScriptedTransport(script), readBufferSize = 64)

        transportError { ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(1)) }
    }
}
