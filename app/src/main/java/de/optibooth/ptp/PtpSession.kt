package de.optibooth.ptp

import de.optibooth.core.LogTags
import de.optibooth.core.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** USB/stream-level failure: the PTP transaction state is unknown and the session must be reset. */
class PtpTransportException(message: String) : IllegalStateException(message)

/** The body answered, but refused the operation with [code]; the session stays usable. */
class PtpResponseException(operation: String, val code: Int) :
    IllegalStateException("$operation failed: rc=0x${code.toString(16)}")

/** Standard PTP over any USB still-image camera. Vendor extensions live in `camera/driver/<vendor>`. */
class PtpSession(
    private val transport: PtpTransport,
    readBufferSize: Int = READ_BUFFER_BYTES
) {
    companion object {
        const val TAG = LogTags.APP

        const val TYPE_COMMAND = 1
        const val TYPE_DATA = 2
        const val TYPE_RESPONSE = 3
        const val TYPE_EVENT = 4

        // Standard PTP Opcodes
        const val OP_GET_DEVICE_INFO = 0x1001
        const val OP_OPEN_SESSION = 0x1002
        const val OP_CLOSE_SESSION = 0x1003
        const val OP_GET_OBJECT_HANDLES = 0x1007
        const val OP_GET_OBJECT_INFO = 0x1008
        const val OP_GET_OBJECT = 0x1009
        const val OP_INITIATE_CAPTURE = 0x100E

        const val EVENT_OBJECT_ADDED = 0x4002

        // Standard PTP Response Codes
        const val RC_OK = 0x2001
        const val RC_OPERATION_NOT_SUPPORTED = 0x2005
        const val RC_SESSION_ALREADY_OPEN = 0x201E

        // Cap for containers buffered in memory (JPEG ≈ 10–25 MB on 33 MP). Bounded so a faulty
        // bulkIn stream cannot force a huge allocation. Larger objects (RAW) must be streamed.
        const val MAX_CONTAINER_BYTES = 64 * 1024 * 1024

        // Streamed data never lands in one array; the cap only guards against corrupt headers.
        const val MAX_STREAMED_CONTAINER_BYTES = Int.MAX_VALUE

        const val FORMAT_EXIF_JPEG = 0x3801

        /** Upper bound of containers read for one transaction (stale ones included). */
        const val MAX_CONTAINERS_PER_TRANSACTION = 64

        private const val MAX_STATUS_POLLS = 10
        private const val STATUS_POLL_MS = 100L
        private const val CLOSE_TIMEOUT_MS = 500

        private val DISCARD = DataSink { _, _, _ -> }

        /**
         * The kernel copies each bulk read through one physically contiguous buffer of this size.
         * 256 KB reads failed at random on a tablet with weeks of uptime; 16 KB always fits.
         */
        const val READ_BUFFER_BYTES = 16 * 1024

        private const val ALL_STORAGES = -1 // 0xFFFFFFFF

        internal fun parseEvent(data: ByteArray): Event? {
            if (data.size < 12) return null
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            buf.int // length
            if (buf.short.toInt() != TYPE_EVENT) return null
            val code = buf.short.toInt() and 0xFFFF
            buf.int // transaction
            return Event(code, if (buf.remaining() >= 4) buf.int else null)
        }

        internal fun readPtpString(buf: ByteBuffer): String {
            if (buf.remaining() < 1) return ""
            val len = buf.get().toInt() and 0xFF
            if (len == 0) return ""
            val readable = minOf(len, buf.remaining() / 2)
            val chars = CharArray(readable)
            for (i in 0 until readable) {
                chars[i] = (buf.short.toInt() and 0xFFFF).toChar()
            }
            val strLen = if (readable > 0 && chars[readable - 1] == '\u0000') readable - 1 else readable
            return String(chars, 0, strLen)
        }

        internal fun readUInt16Array(buf: ByteBuffer): List<Int> {
            if (buf.remaining() < 4) return emptyList()
            val count = buf.int
            if (count <= 0) return emptyList()
            val readable = minOf(count, buf.remaining() / 2)
            return List(readable) { buf.short.toInt() and 0xFFFF }
        }
    }

    data class PtpResponse(
        val code: Int,
        val transactionId: Int,
        val params: IntArray,
        val data: ByteArray?
    ) {
        val isOk: Boolean get() = code == RC_OK
    }

    data class DeviceInfo(
        val standardVersion: Int,
        val vendorExtensionId: Int,
        val vendorExtensionVersion: Int,
        val vendorExtensionDesc: String,
        val operationsSupported: List<Int>,
        val eventsSupported: List<Int>,
        val propertiesSupported: List<Int>,
        val manufacturer: String,
        val model: String,
        val deviceVersion: String,
        val serialNumber: String
    )

    private val txCounter = AtomicInteger(0)
    private val transportLock = Any()
    private val readBuffer = ByteArray(readBufferSize)
    private var pendingBuffer = ByteArray(0)

    fun drainAndResetIfNeeded() = synchronized(transportLock) {
        pendingBuffer = ByteArray(0)
        var totalDrained = 0
        while (true) {
            val n = transport.bulkIn(readBuffer, readBuffer.size, 80)
            if (n <= 0) break
            totalDrained += n
        }
        if (totalDrained > 0) {
            Log.w(TAG, "PTP_DRAINED_STALE_IN=$totalDrained bytes")
        }
    }

    /**
     * Brings a body that no longer answers back to a clean PTP state without replugging: reset,
     * lift the endpoint halts and wait until it reports OK (it is busy right after the reset).
     */
    fun recoverTransport() = synchronized(transportLock) {
        val before = transport.deviceStatus()
        val reset = transport.deviceReset()
        val cleared = transport.clearHalt()
        var status = transport.deviceStatus()
        var polls = 0
        while (status >= 0 && status != RC_OK && polls++ < MAX_STATUS_POLLS) {
            Thread.sleep(STATUS_POLL_MS)
            status = transport.deviceStatus()
        }
        Log.w(
            TAG,
            "PTP_RECOVER statusBefore=0x${before.toString(16)} reset=$reset haltCleared=$cleared " +
                "status=0x${status.toString(16)} polls=$polls"
        )
        drainAndResetIfNeeded()
    }

    /** Receives a slice of a streamed data phase; the array is reused after the call returns. */
    fun interface DataSink {
        fun write(buffer: ByteArray, offset: Int, length: Int)
    }

    /**
     * @param dataSink when set, the data phase is streamed into it instead of being buffered;
     *   [PtpResponse.data] is then null.
     */
    fun transceive(
        opcode: Int,
        params: IntArray = intArrayOf(),
        dataOut: ByteArray? = null,
        timeoutMs: Int = 5000,
        dataSink: DataSink? = null
    ): PtpResponse = synchronized(transportLock) {
        val txId = if (opcode == OP_OPEN_SESSION) 0 else txCounter.incrementAndGet()

        // 1. Send Command Container
        val cmdLen = 12 + params.size * 4
        val cmdBuf = ByteBuffer.allocate(cmdLen).order(ByteOrder.LITTLE_ENDIAN)
        cmdBuf.putInt(cmdLen)
        cmdBuf.putShort(TYPE_COMMAND.toShort())
        cmdBuf.putShort(opcode.toShort())
        cmdBuf.putInt(txId)
        for (p in params) cmdBuf.putInt(p)

        bulkWrite(cmdBuf.array(), timeoutMs)

        // 2. Send Data Container if present
        if (dataOut != null) {
            val dataLen = 12 + dataOut.size
            val dataBuf = ByteBuffer.allocate(dataLen).order(ByteOrder.LITTLE_ENDIAN)
            dataBuf.putInt(dataLen)
            dataBuf.putShort(TYPE_DATA.toShort())
            dataBuf.putShort(opcode.toShort())
            dataBuf.putInt(txId)
            dataBuf.put(dataOut)
            bulkWrite(dataBuf.array(), timeoutMs)
        }

        // 3. Read Data (optional) + Response Container
        var payload: ByteArray? = null
        var iterations = 0
        val expectedTxId = if (opcode == OP_OPEN_SESSION) null else txId
        while (iterations++ < MAX_CONTAINERS_PER_TRANSACTION) {
            val container = readContainer(timeoutMs, dataSink, expectedTxId)
            if (container.txId != txId && opcode != OP_OPEN_SESSION) {
                Log.w(TAG, "Ignoring stale PTP container txId=${container.txId} expected=$txId type=${container.type}")
                continue
            }
            val type = container.type
            if (type == TYPE_DATA) {
                payload = if (container.streamed) null else container.payload
            } else if (type == TYPE_RESPONSE) {
                val pBuf = ByteBuffer.wrap(container.payload).order(ByteOrder.LITTLE_ENDIAN)
                val respParams = IntArray(container.payload.size / 4) { pBuf.int }
                return@synchronized PtpResponse(container.code, container.txId, respParams, payload)
            } else {
                Log.w(TAG, "Unexpected container type=$type code=0x${container.code.toString(16)}")
            }
        }
        // Only stale/unexpected containers arrived: the stream is out of sync → session reset.
        throw PtpTransportException("PTP transceive exceeded max container iterations for opcode=0x${opcode.toString(16)}")
    }

    private class RawContainer(
        val type: Int,
        val code: Int,
        val txId: Int,
        val payload: ByteArray,
        val streamed: Boolean = false
    )

    private fun bulkWrite(bytes: ByteArray, timeoutMs: Int) {
        var offset = 0
        while (offset < bytes.size) {
            val chunk = minOf(bytes.size - offset, 16384)
            val slice = if (offset == 0 && chunk == bytes.size) bytes else bytes.copyOfRange(offset, offset + chunk)
            val sent = transport.bulkOut(slice, chunk, timeoutMs)
            if (sent < 0) {
                throw PtpTransportException("bulkTransfer OUT failed: sent=$sent offset=$offset/${bytes.size}")
            }
            offset += sent
        }
    }

    /**
     * @param expectedTxId transaction the caller waits for (null = accept any, OpenSession). A
     *   DATA container of another transaction (left over from an aborted download) is drained
     *   without buffering and never reaches [dataSink].
     */
    private fun readContainer(timeoutMs: Int, dataSink: DataSink?, expectedTxId: Int?): RawContainer {
        val firstChunk: ByteArray
        val firstLen: Int
        if (pendingBuffer.size >= 12) {
            firstChunk = pendingBuffer
            firstLen = pendingBuffer.size
            pendingBuffer = ByteArray(0)
        } else {
            val baos = ByteArrayOutputStream(maxOf(pendingBuffer.size, 64))
            if (pendingBuffer.isNotEmpty()) {
                baos.write(pendingBuffer)
                pendingBuffer = ByteArray(0)
            }
            var zlpRetries = 0
            while (baos.size() < 12 && zlpRetries < 5) {
                val startedAt = System.nanoTime()
                val n = transport.bulkIn(readBuffer, readBuffer.size, timeoutMs)
                if (n < 0) {
                    val ms = (System.nanoTime() - startedAt) / 1_000_000
                    throw PtpTransportException("bulkTransfer IN failed: read=$n after ${ms} ms")
                } else if (n == 0) {
                    zlpRetries++
                } else {
                    baos.write(readBuffer, 0, n)
                }
            }
            if (baos.size() < 12) {
                throw PtpTransportException("bulkTransfer IN short header: read=${baos.size()}")
            }
            firstChunk = baos.toByteArray()
            firstLen = firstChunk.size
        }

        val hdr = ByteBuffer.wrap(firstChunk, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
        val totalLen = hdr.int
        val type = hdr.short.toInt() and 0xFFFF
        val code = hdr.short.toInt() and 0xFFFF
        val txId = hdr.int

        val staleData = type == TYPE_DATA && expectedTxId != null && txId != expectedTxId
        val stream = type == TYPE_DATA && (dataSink != null || staleData)
        val maxLen = if (stream) MAX_STREAMED_CONTAINER_BYTES else MAX_CONTAINER_BYTES
        if (totalLen < 12 || totalLen > maxLen) {
            throw PtpTransportException("Invalid PTP container totalLen=$totalLen")
        }

        if (stream) {
            val sink = if (staleData) {
                Log.w(TAG, "PTP_STALE_DATA_DRAIN txId=$txId expected=$expectedTxId len=$totalLen")
                DISCARD
            } else {
                dataSink!!
            }
            streamContainerPayload(firstChunk, firstLen, totalLen, timeoutMs, sink)
            return RawContainer(type, code, txId, ByteArray(0), streamed = true)
        }

        val payloadLen = totalLen - 12
        val payload = ByteArray(payloadLen)
        val initialPayloadBytes = minOf(firstLen - 12, payloadLen)
        var payloadOffset = 0
        if (initialPayloadBytes > 0) {
            System.arraycopy(firstChunk, 12, payload, 0, initialPayloadBytes)
            payloadOffset = initialPayloadBytes
        }

        if (firstLen > totalLen) {
            pendingBuffer = firstChunk.copyOfRange(totalLen, firstLen)
        }

        var received = minOf(firstLen, totalLen)
        while (received < totalLen) {
            val n = transport.bulkIn(readBuffer, readBuffer.size, timeoutMs)
            if (n <= 0) {
                throw PtpTransportException("bulkTransfer IN stalled during container read: $received/$totalLen, n=$n")
            }
            val toWrite = minOf(n, totalLen - received)
            System.arraycopy(readBuffer, 0, payload, payloadOffset, toWrite)
            payloadOffset += toWrite
            if (n > toWrite) {
                pendingBuffer = readBuffer.copyOfRange(toWrite, n)
            }
            received += toWrite
        }

        return RawContainer(type, code, txId, payload)
    }

    private fun streamContainerPayload(
        firstChunk: ByteArray,
        firstLen: Int,
        totalLen: Int,
        timeoutMs: Int,
        sink: DataSink
    ) {
        val initial = minOf(firstLen, totalLen) - 12
        if (initial > 0) sink.write(firstChunk, 12, initial)
        if (firstLen > totalLen) {
            pendingBuffer = firstChunk.copyOfRange(totalLen, firstLen)
        }
        var received = minOf(firstLen, totalLen)
        while (received < totalLen) {
            val n = transport.bulkIn(readBuffer, readBuffer.size, timeoutMs)
            if (n <= 0) {
                throw PtpTransportException("bulkTransfer IN stalled during streamed read: $received/$totalLen, n=$n")
            }
            val toWrite = minOf(n, totalLen - received)
            sink.write(readBuffer, 0, toWrite)
            if (n > toWrite) {
                pendingBuffer = readBuffer.copyOfRange(toWrite, n)
            }
            received += toWrite
        }
    }

    fun getDeviceInfo(): DeviceInfo {
        val resp = transceive(OP_GET_DEVICE_INFO)
        check(resp.isOk && resp.data != null) {
            "GetDeviceInfo failed: rc=0x${resp.code.toString(16)}"
        }
        val buf = ByteBuffer.wrap(resp.data).order(ByteOrder.LITTLE_ENDIAN)
        val stdVer = buf.short.toInt() and 0xFFFF
        val vendorExtId = buf.int
        val vendorExtVer = buf.short.toInt() and 0xFFFF
        val vendorExtDesc = readPtpString(buf)
        val functionalMode = buf.short.toInt() and 0xFFFF
        val ops = readUInt16Array(buf)
        val events = readUInt16Array(buf)
        val props = readUInt16Array(buf)
        val captureFormats = readUInt16Array(buf)
        val imageFormats = readUInt16Array(buf)
        val manufacturer = readPtpString(buf)
        val model = readPtpString(buf)
        val deviceVersion = readPtpString(buf)
        val serialNumber = readPtpString(buf)

        return DeviceInfo(
            standardVersion = stdVer,
            vendorExtensionId = vendorExtId,
            vendorExtensionVersion = vendorExtVer,
            vendorExtensionDesc = vendorExtDesc,
            operationsSupported = ops,
            eventsSupported = events,
            propertiesSupported = props,
            manufacturer = manufacturer,
            model = model,
            deviceVersion = deviceVersion,
            serialNumber = serialNumber
        )
    }

    fun openSession(sessionId: Int = 1) {
        val resp = transceive(OP_OPEN_SESSION, intArrayOf(sessionId))
        if (resp.code == RC_SESSION_ALREADY_OPEN) {
            Log.w(TAG, "PTP_SESSION_ALREADY_OPEN -> closing and reopening")
            transceive(OP_CLOSE_SESSION)
            val retry = transceive(OP_OPEN_SESSION, intArrayOf(sessionId))
            check(retry.isOk) { "OpenSession retry failed: rc=0x${retry.code.toString(16)}" }
        } else {
            check(resp.isOk) { "OpenSession failed: rc=0x${resp.code.toString(16)}" }
        }
        txCounter.set(0)
    }

    /** Orderly end, so the next connection starts clean. Short timeout: the body may be gone. */
    fun closeSession() {
        transceive(OP_CLOSE_SESSION, timeoutMs = CLOSE_TIMEOUT_MS)
    }

    fun readInterruptEvent(timeoutMs: Int = 50): ByteArray? {
        if (transport.interruptPacketSize <= 0) return null
        val buf = ByteArray(transport.interruptPacketSize.coerceAtLeast(32))
        val n = transport.interruptIn(buf, buf.size, timeoutMs)
        return if (n > 0) buf.copyOf(n) else null
    }

    data class Event(val code: Int, val param: Int?)

    /** Next event of the interrupt pipe, or null if there is none within [timeoutMs]. */
    fun readEvent(timeoutMs: Int = 50): Event? = readInterruptEvent(timeoutMs)?.let(::parseEvent)

    /** Handles of everything on the body's storages (photos, clips, folders). */
    fun getObjectHandles(): Set<Int> {
        // Bodies with a full card take their time before the first byte.
        val resp = transceive(OP_GET_OBJECT_HANDLES, intArrayOf(ALL_STORAGES, 0, 0), timeoutMs = 20_000)
        if (!resp.isOk) throw PtpResponseException("GetObjectHandles", resp.code)
        val buf = ByteBuffer.wrap(resp.data ?: return emptySet()).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.remaining() < 4) return emptySet()
        val count = minOf(buf.int.coerceAtLeast(0), buf.remaining() / 4)
        return HashSet<Int>(count * 2).apply { repeat(count) { add(buf.int) } }
    }

    data class ObjectInfo(
        val storageId: Int,
        val objectFormat: Int,
        val compressedSize: Int,
        val width: Int,
        val height: Int,
        val filename: String
    )

    fun getObjectInfo(handle: Int): ObjectInfo? {
        val resp = transceive(OP_GET_OBJECT_INFO, intArrayOf(handle))
        if (!resp.isOk || resp.data == null || resp.data.size < 52) return null
        val buf = ByteBuffer.wrap(resp.data).order(ByteOrder.LITTLE_ENDIAN)
        val storageId = buf.int
        val format = buf.short.toInt() and 0xFFFF
        val protection = buf.short.toInt() and 0xFFFF
        val compressedSize = buf.int
        val thumbFormat = buf.short.toInt() and 0xFFFF
        val thumbSize = buf.int
        val thumbW = buf.int
        val thumbH = buf.int
        val pixW = buf.int
        val pixH = buf.int
        val bitDepth = buf.int
        val parentObj = buf.int
        val assocType = buf.short.toInt() and 0xFFFF
        val assocDesc = buf.int
        val seqNum = buf.int
        val filename = if (buf.hasRemaining()) readPtpString(buf) else ""
        return ObjectInfo(storageId, format, compressedSize, pixW, pixH, filename)
    }

    fun getObject(handle: Int, timeoutMs: Int = 15000): ByteArray? {
        val resp = transceive(OP_GET_OBJECT, intArrayOf(handle), timeoutMs = timeoutMs)
        return if (resp.isOk) resp.data else null
    }

    /** Streams an object into [sink] without buffering it (e.g. to discard a RAW file). */
    fun getObjectStreamed(handle: Int, sink: DataSink, timeoutMs: Int = 30000): Boolean {
        val resp = transceive(OP_GET_OBJECT, intArrayOf(handle), timeoutMs = timeoutMs, dataSink = sink)
        return resp.isOk
    }
}
