package de.optibooth.ptp

import de.optibooth.camera.driver.sony.SonyPtp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PtpSessionTransportTest {

    /** Scripted bulk-IN chunks; records bulk-OUT writes. */
    private class FakeTransport(chunks: List<ByteArray>) : PtpTransport {
        val pendingIn = ArrayDeque(chunks)
        val written = mutableListOf<ByteArray>()

        override fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
            val next = pendingIn.removeFirstOrNull() ?: return -1
            check(next.size <= length) { "chunk larger than read buffer" }
            System.arraycopy(next, 0, buffer, 0, next.size)
            return next.size
        }

        override fun bulkOut(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
            written += buffer.copyOf(length)
            return length
        }

        override fun interruptIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int = -1
        override val interruptPacketSize: Int = 0
        override fun deviceReset(): Int = 0
        override fun clearHalt(): Boolean = true
        override fun deviceStatus(): Int = PtpSession.RC_OK
    }

    private fun container(type: Int, code: Int, txId: Int, payload: ByteArray = byteArrayOf()): ByteArray =
        ByteBuffer.allocate(12 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(12 + payload.size).putShort(type.toShort()).putShort(code.toShort()).putInt(txId)
            .put(payload).array()

    private fun okResponse(txId: Int) = container(PtpSession.TYPE_RESPONSE, PtpSession.RC_OK, txId)

    @Test
    fun dataPhaseSplitAcrossReadsIsReassembled() {
        val payload = ByteArray(40) { it.toByte() }
        val data = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, payload)
        val transport = FakeTransport(
            listOf(data.copyOfRange(0, 16), data.copyOfRange(16, 30), data.copyOfRange(30, data.size), okResponse(1))
        )
        val ptp = PtpSession(transport, readBufferSize = 32)

        val resp = ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(1))

        assertTrue(resp.isOk)
        assertArrayEquals(payload, resp.data)
    }

    @Test
    fun dataAndResponseInOneReadAreSplitViaPendingBuffer() {
        val payload = byteArrayOf(1, 2, 3, 4)
        val combined = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, payload) + okResponse(1)
        val ptp = PtpSession(FakeTransport(listOf(combined)), readBufferSize = 256)

        val resp = ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(1))

        assertTrue(resp.isOk)
        assertArrayEquals(payload, resp.data)
    }

    @Test
    fun staleContainersFromAbortedTransactionAreSkipped() {
        val stale = okResponse(99)
        val ptp = PtpSession(FakeTransport(listOf(stale, okResponse(1))), readBufferSize = 64)

        val resp = ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(1))

        assertEquals(1, resp.transactionId)
        assertTrue(resp.isOk)
    }

    @Test
    fun streamedDataPhaseNeverBuffersPayload() {
        val payload = ByteArray(100) { (it * 3).toByte() }
        val data = container(PtpSession.TYPE_DATA, PtpSession.OP_GET_OBJECT, 1, payload)
        val transport = FakeTransport(data.toList().chunked(32).map { it.toByteArray() } + listOf(okResponse(1)))
        val ptp = PtpSession(transport, readBufferSize = 32)
        val sink = ByteArrayOutputStream()

        val ok = ptp.getObjectStreamed(SonyPtp.HANDLE_PHOTO_IN_RAM, { b, o, l -> sink.write(b, o, l) })

        assertTrue(ok)
        assertArrayEquals(payload, sink.toByteArray())
    }

    @Test
    fun oversizedBufferedContainerIsRejectedAsTransportError() {
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(PtpSession.MAX_CONTAINER_BYTES + 1).putShort(PtpSession.TYPE_DATA.toShort())
            .putShort(PtpSession.OP_GET_OBJECT.toShort()).putInt(1).array()
        val ptp = PtpSession(FakeTransport(listOf(header)), readBufferSize = 64)

        val err = runCatching { ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(1)) }.exceptionOrNull()

        assertTrue(err is PtpTransportException)
    }

    @Test
    fun commandContainerIsLittleEndianWithParams() {
        val transport = FakeTransport(listOf(okResponse(1)))
        val ptp = PtpSession(transport, readBufferSize = 64)

        ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(0x11223344))

        val cmd = ByteBuffer.wrap(transport.written.first()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16, cmd.int)
        assertEquals(PtpSession.TYPE_COMMAND, cmd.short.toInt())
        assertEquals(PtpSession.OP_GET_OBJECT_INFO, cmd.short.toInt() and 0xFFFF)
        assertEquals(1, cmd.int)
        assertEquals(0x11223344, cmd.int)
        assertNull(ptp.readInterruptEvent())
    }

    @Test
    fun bulkReadsStaySmallEnoughForTheKernel() {
        val camera = FakePtpCamera()
        val requested = mutableListOf<Int>()
        val transport = object : PtpTransport by camera {
            override fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
                requested += length
                return camera.bulkIn(buffer, length, timeoutMs)
            }
        }

        PtpSession(transport).openSession()

        assertTrue(
            "Keep bulk reads at 16 KB or less: larger ones need contiguous kernel memory and fail at random (was $requested)",
            requested.isNotEmpty() && requested.all { it <= 16 * 1024 }
        )
    }
}
