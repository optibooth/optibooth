package de.optibooth.share

import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Capability tokens for the share server.
 *
 * - Photo tokens are HMAC-SHA256(secret, "photo:" + fileName): a guest who scanned the QR of one
 *   photo can open exactly that photo and nothing else.
 * - Photo-set tokens do the same for the photos of one [PhotoSets] entry.
 * - The guest-gallery token unlocks the read-only guest gallery (`/gallery`); it is only embedded
 *   in share pages while the operator allows guests to browse all photos, and rotates when the
 *   gallery is switched off, so old links stay dead after re-enabling.
 * - Remote-shutter tokens unlock `/remote`: the operator token (QR in the settings) can be
 *   rotated on its own via [rotateRemoteToken]; the guest token is only embedded in share pages
 *   while the remote is open to everyone and rotates when that ends.
 * - The photo-wall token unlocks the read-only slideshow (`/wall`), handed out only as operator QR;
 *   rotatable like the remote token.
 * - The frames token unlocks frame management only (operator QR, rotatable): its link gets passed
 *   on to other devices and must not open any photos.
 * - The admin token (operator gallery) is derived under a different
 *   domain label so it can never collide with a photo, guest-gallery or remote token.
 *
 * The keys come from [store] and survive an app restart, so guests can still open their photo
 * afterwards. [revokeAll] replaces the secret and ends every link at once. Rotations and
 * [revokeAll] write a file: not on the main thread.
 */
internal class ShareTokens(private val store: ShareKeyStore? = null, initial: ShareKeys? = null) {

    constructor(secret: ByteArray) : this(initial = ShareKeys.of(secret))

    /** Immutable snapshot: a request never sees tokens of two generations mixed. */
    private class State(val keys: ShareKeys) {
        private val key = SecretKeySpec(keys.secretBytes(), HMAC_ALGO)

        val admin = mac("admin:", 32)
        val frames = mac("frames:${keys.framesGeneration}")
        val guestGallery = mac("guest-gallery:${keys.guestGalleryGeneration}")
        val guestRemote = mac("guest-remote:${keys.guestRemoteGeneration}")
        val remote = mac("remote:${keys.remoteGeneration}")
        val wall = mac("wall:${keys.wallGeneration}")

        fun mac(input: String, outBytes: Int = SHORT_TOKEN_BYTES): String {
            val m = Mac.getInstance(HMAC_ALGO)
            m.init(key)
            return B64.encodeToString(m.doFinal(input.toByteArray(Charsets.UTF_8)).copyOf(outBytes))
        }
    }

    @Volatile
    private var state = State(initial ?: store?.load() ?: ShareKeys.random().also { store?.save(it) })

    @Synchronized
    private fun update(change: (ShareKeys) -> ShareKeys) {
        val next = change(state.keys)
        state = State(next)
        store?.save(next)
    }

    val adminToken: String get() = state.admin
    /** Frame management (operator QR). */
    val framesToken: String get() = state.frames
    /** Guest gallery (share pages, while the operator allows it). */
    val guestGalleryToken: String get() = state.guestGallery
    /** Guest remote (share pages, only with "everyone"). */
    val guestRemoteToken: String get() = state.guestRemote
    /** Operator remote shutter. */
    val remoteToken: String get() = state.remote
    /** Photo wall (operator QR). */
    val wallToken: String get() = state.wall

    // Each rotation kills only the links of its own kind.
    fun rotateFramesToken() = update { it.copy(framesGeneration = it.framesGeneration + 1) }
    fun rotateGuestGalleryToken() = update { it.copy(guestGalleryGeneration = it.guestGalleryGeneration + 1) }
    fun rotateGuestRemoteToken() = update { it.copy(guestRemoteGeneration = it.guestRemoteGeneration + 1) }
    fun rotateRemoteToken() = update { it.copy(remoteGeneration = it.remoteGeneration + 1) }
    fun rotateWallToken() = update { it.copy(wallGeneration = it.wallGeneration + 1) }

    /** Ends every link ever handed out, including those to single photos. */
    fun revokeAll() = update { ShareKeys.random() }

    fun photoToken(fileName: String): String = state.mac("photo:$fileName")

    fun photoSetToken(id: String): String = state.mac("photo-set:$id")

    /** Tells booths in one network apart; gives no access. */
    val boothId: String get() = state.mac("booth-id")

    fun isValidPhotoToken(fileName: String, presented: String?): Boolean = matches(photoToken(fileName), presented)
    fun isValidPhotoSetToken(id: String, presented: String?): Boolean = matches(photoSetToken(id), presented)
    fun isValidFramesToken(presented: String?): Boolean = matches(framesToken, presented)
    fun isValidWallToken(presented: String?): Boolean = matches(wallToken, presented)
    fun isValidGuestGalleryToken(presented: String?): Boolean = matches(guestGalleryToken, presented)
    fun isValidRemoteToken(presented: String?): Boolean = matches(remoteToken, presented)
    fun isValidGuestRemoteToken(presented: String?): Boolean = matches(guestRemoteToken, presented)
    fun isValidAdminToken(presented: String?): Boolean = matches(adminToken, presented)

    private fun matches(expected: String, presented: String?): Boolean =
        presented != null && constantTimeEquals(expected, presented)

    companion object {
        private const val HMAC_ALGO = "HmacSHA256"
        /** 16 bytes → 22 base64url chars, 128 bit. */
        private const val SHORT_TOKEN_BYTES = 16
        private val B64: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

        fun constantTimeEquals(expected: String, presented: String): Boolean =
            MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8),
                presented.toByteArray(Charsets.UTF_8)
            )
    }
}

/** One local network interface as the LAN policy sees it: name + its addresses with prefix lengths. */
internal data class LanInterface(val name: String, val subnets: List<LanSubnet>)

internal data class LanSubnet(val address: InetAddress, val prefixLength: Int)

/** Resolves the interface that owns a local address (injectable: tests fake hotspot / cellular setups). */
internal fun interface InterfaceLookup {
    fun interfaceOf(localAddress: InetAddress): LanInterface?
}

internal object SystemInterfaceLookup : InterfaceLookup {
    override fun interfaceOf(localAddress: InetAddress): LanInterface? = runCatching {
        val nif = NetworkInterface.getByInetAddress(localAddress) ?: return null
        LanInterface(
            name = nif.name,
            subnets = nif.interfaceAddresses.mapNotNull { ia ->
                ia.address?.let { LanSubnet(it, ia.networkPrefixLength.toInt()) }
            }
        )
    }.getOrNull()
}

/**
 * Interface enumeration is a netlink round trip; a gallery fires dozens of thumbnail requests at once.
 * Results are reused for [ttlMs] (hotspot/Wi-Fi changes are picked up after that).
 */
internal class CachingInterfaceLookup(
    private val delegate: InterfaceLookup,
    private val ttlMs: Long = 5_000,
    private val clock: () -> Long = System::currentTimeMillis
) : InterfaceLookup {
    private class Entry(val value: LanInterface?, val at: Long)
    private val cache = ConcurrentHashMap<InetAddress, Entry>()

    override fun interfaceOf(localAddress: InetAddress): LanInterface? {
        val now = clock()
        cache[localAddress]?.let { if (now - it.at < ttlMs) return it.value }
        val value = delegate.interfaceOf(localAddress)
        if (cache.size > 64) cache.clear()
        cache[localAddress] = Entry(value, now)
        return value
    }
}

/**
 * Only peers in the subnet of the interface a request arrived on may talk to the server
 * (hotspot / Wi-Fi / USB tethering), plus loopback-to-loopback for local tests.
 *
 * - The arriving interface comes from the socket's local address, never from headers
 *   (`X-Forwarded-For` & co. are ignored).
 * - Cellular / VPN / tunnel interfaces ([LanInterfaces.EXCLUDED_PREFIXES]) are never served, even
 *   when the carrier hands out private 10.x addresses.
 * - IPv4-mapped IPv6 addresses (`::ffff:a.b.c.d`) are compared as IPv4.
 */
internal class LanAccessPolicy(
    private val lookup: InterfaceLookup = CachingInterfaceLookup(SystemInterfaceLookup)
) {

    fun isAllowed(remoteAddress: String?, localAddress: String?): Boolean {
        val remote = parseIpLiteral(remoteAddress) ?: return false
        val local = parseIpLiteral(localAddress) ?: return false
        if (remote.isLoopbackAddress || local.isLoopbackAddress) {
            return remote.isLoopbackAddress && local.isLoopbackAddress
        }
        if (local.isAnyLocalAddress || local.isMulticastAddress) return false
        val nif = lookup.interfaceOf(local) ?: return false
        if (LanInterfaces.isExcluded(nif.name)) return false
        val subnet = nif.subnets.firstOrNull { normalize(it.address).address.contentEquals(local.address) } ?: return false
        return sameSubnet(remote, normalize(subnet.address), subnet.prefixLength)
    }

    companion object {
        /**
         * Parses an IP literal as reported by the socket (`/1.2.3.4`, `[::1]`, `fe80::1%wlan0`).
         * Never resolves host names (no DNS); scope ids are dropped.
         */
        fun parseIpLiteral(raw: String?): InetAddress? {
            val trimmed = raw?.trim()?.removePrefix("/")?.removeSurrounding("[", "]") ?: return null
            val host = trimmed.substringBefore('%')
            if (host.isEmpty() || !isIpLiteral(host)) return null
            return runCatching { normalize(InetAddress.getByName(host)) }.getOrNull()
        }

        /** IPv4-mapped IPv6 (`::ffff:a.b.c.d`) → plain IPv4, everything else unchanged. */
        fun normalize(addr: InetAddress): InetAddress {
            if (addr !is Inet6Address) return addr
            val b = addr.address
            val mapped = (0 until 10).all { b[it].toInt() == 0 } && b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
            return if (mapped) InetAddress.getByAddress(b.copyOfRange(12, 16)) else addr
        }

        fun sameSubnet(peer: InetAddress, own: InetAddress, prefixLength: Int): Boolean {
            val a = peer.address
            val b = own.address
            if (a.size != b.size || prefixLength < 0 || prefixLength > a.size * 8) return false
            var bits = prefixLength
            var i = 0
            while (bits > 0) {
                val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
                if ((a[i].toInt() and mask) != (b[i].toInt() and mask)) return false
                bits -= 8
                i++
            }
            return true
        }

        private fun isIpLiteral(host: String): Boolean {
            return if (host.contains(':')) {
                host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
            } else {
                val parts = host.split('.')
                parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }
            }
        }
    }
}

/**
 * True for requests a browser makes on our own pages or a person types in; false for requests that
 * another website triggers in a guest's browser. Needed wherever no token protects a route:
 * - `Host` must be an IP literal, so a foreign domain that resolves to the tablet (DNS rebinding)
 *   does not count as our origin.
 * - `Origin` (sent with every cross-site POST) must be absent or match that host.
 */
internal fun isDirectLanRequest(host: String?, origin: String?, ownName: String? = null): Boolean {
    if (host == null) return false
    val name = if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')
    // `.local` never comes from a DNS server, so no foreign domain can pass as the booth's own name.
    if (LanAccessPolicy.parseIpLiteral(name) == null && !name.equals(ownName, ignoreCase = true)) return false
    return origin == null || origin.equals("http://$host", ignoreCase = true)
}

/** Interface name rules shared by the LAN policy and the QR address picker. */
internal object LanInterfaces {
    /** Loopback, cellular (rmnet/ccmni/clat/v4-), VPN/tunnels and Wi-Fi Direct: never guest-facing. */
    val EXCLUDED_PREFIXES = listOf(
        "lo", "tun", "tap", "ppp", "rmnet", "ccmni", "v4-",
        "dummy", "sit", "ip6tnl", "gre", "p2p", "clat", "ifb", "ipsec"
    )

    fun isExcluded(name: String): Boolean {
        val n = name.lowercase()
        return EXCLUDED_PREFIXES.any { n.startsWith(it) }
    }
}
