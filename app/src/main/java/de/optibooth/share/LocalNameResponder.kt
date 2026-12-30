package de.optibooth.share

import de.optibooth.core.Log
import de.optibooth.core.LogTags
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Gives the booth a name in its own network (`optibooth.local`, multicast DNS, RFC 6762) without any
 * server or internet. iPhones find such names, Android only in newer versions: links and QR codes
 * therefore keep the IP address, and pages change to the name after the phone has found it.
 *
 * [multicastLock]: Wi-Fi chips drop multicast packets unless an app asks for them.
 */
class LocalNameResponder(private val multicastLock: () -> AutoCloseable? = { null }) {

    /** Name without port while it can be found; null while off, unavailable or still checked for conflicts. */
    @Volatile
    var name: String? = null
        private set

    private var worker: Worker? = null

    @Synchronized
    fun start() {
        if (worker != null) return
        worker = Worker().also { it.start() }
    }

    @Synchronized
    fun stop() {
        worker?.close()
        worker = null
        name = null
    }

    private class Lan(val nif: NetworkInterface, val address: Inet4Address, val prefix: Int)

    private inner class Worker : Thread("booth-name") {
        @Volatile private var open = true
        private val closed = CountDownLatch(1)
        @Volatile private var socket: MulticastSocket? = null
        private var lans: List<Lan> = emptyList()
        private val joined = HashSet<String>()
        private var refreshedAt = 0L

        init { isDaemon = true }

        fun close() {
            open = false
            closed.countDown()
            runCatching { socket?.close() }
        }

        /** No Wi-Fi yet, port taken, all names in use: that may be over a little later. */
        override fun run() {
            while (open) {
                answerQuestions()
                closed.await(RETRY_SEC, TimeUnit.SECONDS)
            }
        }

        private fun answerQuestions() {
            joined.clear()
            val lock = runCatching { multicastLock() }.getOrNull()
            try {
                MulticastSocket(null).use { s ->
                    socket = s
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(MDNS_PORT))
                    s.timeToLive = 255
                    refresh(s)
                    val free = (1..MAX_BOOTHS).map { if (it == 1) "optibooth.local" else "optibooth-$it.local" }.firstOrNull { isFree(s, it) }
                    if (free == null || !open) return
                    publish(free)
                    Log.i(LogTags.APP, "BOOTH_NAME $free")
                    lans.forEach { send(s, Mdns.answer(free, it.address, Mdns.TYPE_A), it) }
                    serve(s, free)
                }
            } catch (e: Exception) {
                if (open) Log.w(LogTags.APP, "BOOTH_NAME_FAILED", e)
            } finally {
                if (open) publish(null)
                runCatching { lock?.close() }
            }
        }

        private fun publish(value: String?) = synchronized(this@LocalNameResponder) { if (worker === this) this@LocalNameResponder.name = value }

        /** Wi-Fi changes and the hotspot coming up: join on new interfaces, answer with current addresses. */
        private fun refresh(s: MulticastSocket) {
            refreshedAt = System.nanoTime()
            lans = runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !LanInterfaces.isExcluded(it.name.orEmpty()) }
                    .flatMap { nif ->
                        nif.interfaceAddresses.mapNotNull { ia -> (ia.address as? Inet4Address)?.let { Lan(nif, it, ia.networkPrefixLength.toInt()) } }
                    }
            }.getOrDefault(emptyList())
            val present = lans.mapTo(HashSet()) { "${it.nif.name}/${it.address.hostAddress}" }
            joined.retainAll(present)
            for (lan in lans) {
                val key = "${lan.nif.name}/${lan.address.hostAddress}"
                if (key in joined) continue
                // Fails for an interface that is still joined after its address changed: that is fine.
                runCatching { s.joinGroup(GROUP, lan.nif) }
                joined += key
            }
        }

        private fun receive(s: MulticastSocket, timeoutMs: Int): DatagramPacket? {
            s.soTimeout = timeoutMs
            val packet = DatagramPacket(ByteArray(MAX_PACKET), MAX_PACKET)
            return try {
                s.receive(packet)
                packet
            } catch (_: SocketTimeoutException) {
                null
            }
        }

        private fun lanOf(peer: InetAddress): Lan? = lans.firstOrNull { LanAccessPolicy.sameSubnet(peer, it.address, it.prefix) }

        /** Another booth in the same network may already have the name. */
        private fun isFree(s: MulticastSocket, candidate: String): Boolean {
            repeat(3) {
                lans.forEach { send(s, Mdns.query(candidate), it) }
                val end = System.nanoTime() + 250_000_000
                while (open) {
                    val left = ((end - System.nanoTime()) / 1_000_000).toInt()
                    if (left <= 0) break
                    val packet = receive(s, left) ?: break
                    val owner = Mdns.addressIn(packet.data, packet.length, candidate) ?: continue
                    if (lans.none { it.address == owner }) return false
                }
            }
            return true
        }

        private fun serve(s: MulticastSocket, own: String) {
            while (open) {
                if (System.nanoTime() - refreshedAt > REFRESH_NS) refresh(s)
                val packet = receive(s, RECEIVE_TIMEOUT_MS) ?: continue
                val question = Mdns.questionFor(packet.data, packet.length, own) ?: continue
                val lan = lanOf(packet.address) ?: continue
                if (packet.port != MDNS_PORT) {
                    // A simple resolver (Android) asks from its own port and expects a normal DNS answer there.
                    val reply = Mdns.legacyAnswer(own, lan.address, question)
                    runCatching { s.send(DatagramPacket(reply, reply.size, packet.socketAddress)) }
                    continue
                }
                val reply = Mdns.answer(own, lan.address, question.type)
                if (question.wantsUnicast) runCatching { s.send(DatagramPacket(reply, reply.size, packet.socketAddress)) }
                send(s, reply, lan)
            }
        }

        private fun send(s: MulticastSocket, data: ByteArray, lan: Lan) {
            runCatching {
                s.networkInterface = lan.nif
                s.send(DatagramPacket(data, data.size, GROUP))
            }
        }
    }

    private companion object {
        const val MDNS_PORT = 5353
        const val MAX_BOOTHS = 9
        const val MAX_PACKET = 9000
        const val RETRY_SEC = 30L
        const val RECEIVE_TIMEOUT_MS = 2_000
        const val REFRESH_NS = 5_000_000_000L
        val GROUP = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 251.toByte())), MDNS_PORT)
    }
}

/** The few DNS messages needed for one host name with one IPv4 address. */
internal object Mdns {
    const val TYPE_A = 1
    private const val TYPE_AAAA = 28
    private const val TYPE_NSEC = 47
    private const val TYPE_ANY = 255
    private const val CLASS_IN = 1
    private const val FLAG_TOP = 0x8000
    private const val ANSWER_FLAGS = 0x8400
    private const val TTL_SEC = 120
    private const val LEGACY_TTL_SEC = 10

    class Question(val id: Int, val type: Int, val wantsUnicast: Boolean)

    fun query(name: String): ByteArray = message(0, 0, questions = 1) {
        name(name)
        writeShort(TYPE_ANY)
        writeShort(CLASS_IN or FLAG_TOP)
    }

    /**
     * There is no IPv6 address; the NSEC record says so. Without it Apple devices wait seconds for one.
     */
    fun answer(name: String, address: Inet4Address, type: Int): ByteArray {
        val hasA = type != TYPE_AAAA
        return message(0, ANSWER_FLAGS, answers = 1, additional = if (hasA) 1 else 0) {
            if (hasA) a(name, address, CLASS_IN or FLAG_TOP, TTL_SEC)
            name(name)
            writeShort(TYPE_NSEC)
            writeShort(CLASS_IN or FLAG_TOP)
            writeInt(TTL_SEC)
            val next = encode(name)
            writeShort(next.size + 3)
            write(next)
            write(byteArrayOf(0, 1, 0x40)) // bitmap: type A only
        }
    }

    /** Normal DNS answer: same id, the question repeated, no cache flag. */
    fun legacyAnswer(name: String, address: Inet4Address, question: Question): ByteArray {
        val hasA = question.type != TYPE_AAAA
        return message(question.id, ANSWER_FLAGS, questions = 1, answers = if (hasA) 1 else 0) {
            name(name)
            writeShort(question.type)
            writeShort(CLASS_IN)
            if (hasA) a(name, address, CLASS_IN, LEGACY_TTL_SEC)
        }
    }

    /** The question for the address of [name] in a query; null if there is none (or the packet is broken). */
    fun questionFor(data: ByteArray, length: Int, name: String): Question? = runCatching {
        val r = Reader(data, length)
        val id = r.u16()
        if (r.u16() and FLAG_TOP != 0) return null
        val questions = r.u16()
        r.pos = 12
        repeat(questions) {
            val asked = r.name()
            val type = r.u16()
            val cls = r.u16()
            if (asked.equals(name, ignoreCase = true) && type in setOf(TYPE_A, TYPE_AAAA, TYPE_ANY)) {
                return Question(id, type, cls and FLAG_TOP != 0)
            }
        }
        null
    }.getOrNull()

    /** The IPv4 address another device announces for [name] in an answer. */
    fun addressIn(data: ByteArray, length: Int, name: String): InetAddress? = runCatching {
        val r = Reader(data, length)
        r.u16()
        if (r.u16() and FLAG_TOP == 0) return null
        val questions = r.u16()
        val records = r.u16() + r.u16() + r.u16()
        repeat(questions) { r.name(); r.pos += 4 }
        repeat(records) {
            val owner = r.name()
            val type = r.u16()
            r.pos += 6
            val size = r.u16()
            if (type == TYPE_A && size == 4 && owner.equals(name, ignoreCase = true)) {
                return InetAddress.getByAddress(data.copyOfRange(r.pos, r.pos + 4))
            }
            r.pos += size
        }
        null
    }.getOrNull()

    private fun message(id: Int, flags: Int, questions: Int = 0, answers: Int = 0, additional: Int = 0, body: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream(128)
        DataOutputStream(bytes).apply {
            for (field in intArrayOf(id, flags, questions, answers, 0, additional)) writeShort(field)
            body()
        }
        return bytes.toByteArray()
    }

    private fun DataOutputStream.name(name: String) = write(encode(name))

    private fun DataOutputStream.a(name: String, address: Inet4Address, cls: Int, ttl: Int) {
        name(name)
        writeShort(TYPE_A)
        writeShort(cls)
        writeInt(ttl)
        writeShort(4)
        write(address.address)
    }

    private fun encode(name: String): ByteArray =
        name.split('.').fold(ByteArray(0)) { out, label -> out + label.length.toByte() + label.toByteArray(Charsets.US_ASCII) } + 0

    private class Reader(private val data: ByteArray, private val length: Int) {
        var pos = 0

        private fun u8(at: Int): Int {
            require(at in 0 until length)
            return data[at].toInt() and 0xFF
        }

        fun u16(): Int = ((u8(pos) shl 8) or u8(pos + 1)).also { pos += 2 }

        /** Follows compression pointers, but never in circles. */
        fun name(): String {
            val labels = ArrayList<String>()
            var at = pos
            var jumped = false
            var jumps = 0
            while (true) {
                val size = u8(at)
                when {
                    size == 0 -> {
                        if (!jumped) pos = at + 1
                        return labels.joinToString(".")
                    }
                    size and 0xC0 == 0xC0 -> {
                        require(++jumps < 20)
                        val target = ((size and 0x3F) shl 8) or u8(at + 1)
                        if (!jumped) pos = at + 2
                        jumped = true
                        at = target
                    }
                    else -> {
                        require(at + size < length)
                        labels += String(data, at + 1, size, Charsets.UTF_8)
                        at += size + 1
                    }
                }
            }
        }
    }
}
