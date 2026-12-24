package de.optibooth.ptp

import de.optibooth.camera.driver.sony.SonyPtp
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * In-memory PTP responder for JVM tests: answers every command (after its optional data-out
 * phase) with [responseCodeFor] plus an optional data phase from [dataFor], and records the
 * traffic. Thread-safe, so a session loop may run on its own thread.
 */
class FakePtpCamera : PtpTransport {

    class Command(val opcode: Int, val txId: Int, val params: List<Int>) {
        @Volatile
        var dataOut: ByteArray? = null

        /** Value of an SDIO ControlDevice command (16-bit data phase). */
        val controlValue: Int?
            get() = dataOut?.takeIf { it.size >= 2 }?.let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).short.toInt() }

        override fun toString() = "0x${opcode.toString(16)}$params"
    }

    private val lock = Any()
    private val inQueue = ArrayDeque<ByteArray>()
    private var pending: Command? = null
    private val _commands = mutableListOf<Command>()

    val commands: List<Command> get() = synchronized(lock) { _commands.toList() }

    /** Fails the command container write (bulk OUT returns -1) when true. */
    @Volatile
    var failCommand: (Command) -> Boolean = { false }

    @Volatile
    var dataFor: (Command) -> ByteArray? = { null }

    @Volatile
    var responseCodeFor: (Command) -> Int = { PtpSession.RC_OK }

    /** Every transfer fails, like an unplugged cable. */
    @Volatile
    var broken = false

    /** Blocks bulk IN until cleared, like a transfer that hangs until its USB timeout. */
    @Volatile
    var stallIn = false

    /** Stalled endpoints: bulk transfers fail at once until [clearHalt], control requests still work. */
    @Volatile
    var halted = false

    @Volatile
    var resets = 0
        private set

    override fun bulkOut(buffer: ByteArray, length: Int, timeoutMs: Int): Int = synchronized(lock) {
        if (broken || halted) return -1
        val bb = ByteBuffer.wrap(buffer, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        val len = bb.int
        val type = bb.short.toInt()
        val code = bb.short.toInt() and 0xFFFF
        val tx = bb.int
        when (type) {
            PtpSession.TYPE_COMMAND -> {
                val cmd = Command(code, tx, List((len - 12) / 4) { bb.int })
                if (failCommand(cmd)) return -1
                _commands += cmd
                pending = cmd
            }
            PtpSession.TYPE_DATA -> pending?.dataOut = buffer.copyOfRange(12, length)
        }
        length
    }

    override fun bulkIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
        while (stallIn && !broken) Thread.sleep(5)
        synchronized(lock) {
            if (broken || halted) return -1
            if (inQueue.isEmpty()) {
                val cmd = pending ?: return -1 // nothing to say: USB timeout
                pending = null
                dataFor(cmd)?.let { inQueue += container(PtpSession.TYPE_DATA, cmd.opcode, cmd.txId, it) }
                inQueue += container(PtpSession.TYPE_RESPONSE, responseCodeFor(cmd), cmd.txId)
            }
            val next = inQueue.removeFirst()
            val n = minOf(next.size, length)
            System.arraycopy(next, 0, buffer, 0, n)
            if (n < next.size) inQueue.addFirst(next.copyOfRange(n, next.size))
            return n
        }
    }

    /** Events waiting on the interrupt pipe (code to parameter). */
    val events = java.util.concurrent.ConcurrentLinkedQueue<Pair<Int, Int>>()

    override fun interruptIn(buffer: ByteArray, length: Int, timeoutMs: Int): Int {
        val (code, param) = events.poll() ?: return -1
        val data = container(PtpSession.TYPE_EVENT, code, 0, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(param).array())
        System.arraycopy(data, 0, buffer, 0, data.size)
        return data.size
    }

    override val interruptPacketSize: Int = 32
    override fun deviceReset(): Int {
        resets++
        return 0
    }

    override fun clearHalt(): Boolean {
        halted = false
        return true
    }

    override fun deviceStatus(): Int = if (broken) -1 else PtpSession.RC_OK

    fun controlCommands(code: Int): List<Int?> =
        commands.filter { it.opcode == SonyPtp.OP_SDIO_CONTROL_DEVICE && it.params.firstOrNull() == code }.map { it.controlValue }

    companion object {
        fun container(type: Int, code: Int, txId: Int, payload: ByteArray = byteArrayOf()): ByteArray =
            ByteBuffer.allocate(12 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(12 + payload.size).putShort(type.toShort()).putShort(code.toShort()).putInt(txId)
                .put(payload).array()

        /** Answer to Sony's SDIOGetExtDeviceInfo: protocol [version] and the property [codes]. */
        fun sonyExtInfo(version: Int = 300, codes: List<Int> = emptyList()): ByteArray =
            ByteBuffer.allocate(6 + codes.size * 2).order(ByteOrder.LITTLE_ENDIAN).putShort(version.toShort()).putInt(codes.size)
                .apply { codes.forEach { putShort(it.toShort()) } }.array()

        /** Sony property set with only 0xD285: whether the body [holds] a touch focus that can be cancelled. */
        fun sonyTouchFocus(holds: Boolean): ByteArray = ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(1)
            .putShort(SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED.toShort()).putShort(2) // UINT8
            .put(0).put(1).put(0).put(if (holds) 1 else 0).put(0)
            .array()

        /**
         * Sony property set (protocol 300) of 16-bit choices: code to (current value, selectable values).
         * [locked]: only shown right now, as while the shutter button is half-pressed.
         */
        fun sonyChoices(choices: Map<Int, Pair<Int, List<Int>>>, locked: Boolean = false): ByteArray {
            val bb = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN).putLong(choices.size.toLong())
            for ((code, choice) in choices) {
                val (current, values) = choice
                bb.putShort(code.toShort()).putShort(4) // UINT16
                    .put(1).put(if (locked) 2 else 1).putShort(0).putShort(current.toShort()).put(2) // writable, enabled, default, current, list
                repeat(2) { bb.putShort(values.size.toShort()); values.forEach { bb.putShort(it.toShort()) } }
            }
            return bb.array().copyOf(bb.position())
        }

        /** Minimal GetDeviceInfo dataset with [model]. */
        fun deviceInfo(model: String, manufacturer: String = "Sony Corporation", operations: List<Int> = emptyList()): ByteArray {
            val bb = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
            bb.putShort(100).putInt(0x11).putShort(300)
            bb.put(0) // vendor extension desc
            bb.putShort(0) // functional mode
            bb.putInt(operations.size); operations.forEach { bb.putShort(it.toShort()) }
            repeat(4) { bb.putInt(0) } // events, props, capture formats, image formats
            fun str(v: String) {
                if (v.isEmpty()) { bb.put(0); return }
                bb.put((v.length + 1).toByte())
                v.forEach { bb.putShort(it.code.toShort()) }
                bb.putShort(0)
            }
            str(manufacturer); str(model); str("1.0"); str("123")
            return bb.array().copyOf(bb.position())
        }
    }
}
