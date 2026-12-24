package de.optibooth.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ShareAccessTest {

    private val secret = ByteArray(32) { it.toByte() }

    @Test
    fun photoTokensAreDeterministicPerSecretAndBoundToFileName() {
        val a = ShareTokens(secret)
        val b = ShareTokens(secret)
        val other = ShareTokens(ByteArray(32) { 1 })
        val t = a.photoToken("IMG_1.jpg")
        assertEquals(t, b.photoToken("IMG_1.jpg"))
        assertNotEquals(t, a.photoToken("IMG_2.jpg"))
        assertNotEquals(t, other.photoToken("IMG_1.jpg"))
        assertEquals(22, t.length)
        assertTrue(t.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun adminAndPhotoTokensAreSeparated() {
        val tokens = ShareTokens(secret)
        val photo = tokens.photoToken("IMG_1.jpg")
        assertFalse(tokens.isValidAdminToken(photo))
        assertFalse(tokens.isValidPhotoToken("IMG_1.jpg", tokens.adminToken))
        assertTrue(tokens.isValidAdminToken(tokens.adminToken))
        assertTrue(tokens.isValidPhotoToken("IMG_1.jpg", photo))
        assertFalse(tokens.isValidPhotoToken("IMG_1.jpg", null))
        assertFalse(tokens.isValidAdminToken(null))
        assertFalse(tokens.isValidAdminToken(""))
        assertFalse(tokens.isValidPhotoToken("IMG_1.jpg", photo.dropLast(1)))
    }

    @Test
    fun remoteTokensAreSeparatedAndOnlyTheOperatorOneRotates() {
        val tokens = ShareTokens(secret)
        val operator = tokens.remoteToken
        val guest = tokens.guestRemoteToken
        val admin = tokens.adminToken
        val photo = tokens.photoToken("IMG_1.jpg")
        assertNotEquals(operator, guest)
        assertFalse(tokens.isValidRemoteToken(guest))
        assertFalse(tokens.isValidGuestRemoteToken(operator))
        assertFalse(tokens.isValidRemoteToken(admin))
        assertFalse(tokens.isValidRemoteToken(tokens.guestGalleryToken))
        assertFalse(tokens.isValidRemoteToken(null))
        assertTrue(tokens.isValidRemoteToken(operator))
        assertTrue(tokens.isValidGuestRemoteToken(guest))

        tokens.rotateRemoteToken()
        assertFalse(tokens.isValidRemoteToken(operator))
        assertTrue(tokens.isValidRemoteToken(tokens.remoteToken))
        assertEquals(guest, tokens.guestRemoteToken)
        assertEquals(admin, tokens.adminToken)
        assertEquals(photo, tokens.photoToken("IMG_1.jpg"))
    }

    @Test
    fun guestTokensRotateIndependently() {
        val tokens = ShareTokens(secret)
        val gallery = tokens.guestGalleryToken
        val guestRemote = tokens.guestRemoteToken
        val remote = tokens.remoteToken
        tokens.rotateGuestGalleryToken()
        assertFalse(tokens.isValidGuestGalleryToken(gallery))
        assertTrue(tokens.isValidGuestGalleryToken(tokens.guestGalleryToken))
        assertEquals(guestRemote, tokens.guestRemoteToken)
        tokens.rotateGuestRemoteToken()
        assertFalse(tokens.isValidGuestRemoteToken(guestRemote))
        assertTrue(tokens.isValidGuestRemoteToken(tokens.guestRemoteToken))
        assertEquals(remote, tokens.remoteToken)
        assertNotEquals(tokens.guestGalleryToken, tokens.guestRemoteToken)
    }

    @Test
    fun randomSecretsDiffer() {
        assertNotEquals(ShareTokens().adminToken, ShareTokens().adminToken)
    }

    @Test
    fun constantTimeEquals() {
        assertTrue(ShareTokens.constantTimeEquals("abc", "abc"))
        assertFalse(ShareTokens.constantTimeEquals("abc", "abd"))
        assertFalse(ShareTokens.constantTimeEquals("abc", "abcd"))
    }

    private fun ip(s: String): InetAddress = InetAddress.getByName(s)

    /** Booth with hotspot (ap0), venue Wi-Fi (wlan0) and a cellular uplink with a carrier 10.x address. */
    private val lookup = InterfaceLookup { local ->
        val all = listOf(
            LanInterface("ap0", listOf(LanSubnet(ip("192.168.43.1"), 24), LanSubnet(ip("fe80::a1"), 64))),
            LanInterface("wlan0", listOf(LanSubnet(ip("10.20.30.40"), 22))),
            LanInterface("rmnet_data0", listOf(LanSubnet(ip("10.111.7.9"), 8))),
            LanInterface("tun0", listOf(LanSubnet(ip("172.16.0.2"), 12)))
        )
        all.firstOrNull { nif -> nif.subnets.any { it.address == local } }
    }
    private val policy = LanAccessPolicy(lookup)

    @Test
    fun lanPolicyAcceptsOnlyPeersInTheSubnetOfTheArrivingInterface() {
        val allowed = listOf(
            "192.168.43.77" to "192.168.43.1",
            "/192.168.43.200" to "/192.168.43.1",
            "::ffff:192.168.43.9" to "::ffff:192.168.43.1",
            "10.20.31.5" to "10.20.30.40",
            "fe80::1%ap0" to "fe80::a1%ap0",
            "127.0.0.1" to "127.0.0.1",
            "[::1]" to "::1"
        )
        val denied = listOf(
            // other subnet on the same interface / other LAN interface
            "192.168.44.5" to "192.168.43.1",
            "10.20.30.41" to "192.168.43.1",
            "10.20.40.1" to "10.20.30.40",
            // cellular: carrier-private 10.x peers inside the rmnet prefix are still rejected
            "10.1.2.3" to "10.111.7.9",
            "10.111.7.10" to "10.111.7.9",
            // VPN
            "172.16.0.9" to "172.16.0.2",
            // public peers, unknown local address, loopback mixed with LAN
            "8.8.8.8" to "192.168.43.1",
            "192.168.43.77" to "192.168.99.1",
            "127.0.0.1" to "192.168.43.1",
            "192.168.43.77" to "127.0.0.1",
            "192.168.43.77" to "0.0.0.0",
            // garbage
            null to "192.168.43.1", "" to "192.168.43.1", "unknown" to "192.168.43.1",
            "localhost" to "localhost", "192.168.43.77" to "localhost", "192.168.43.77" to null,
            "999.1.1.1" to "192.168.43.1", "1.2.3" to "192.168.43.1"
        )
        allowed.forEach { (r, l) -> assertTrue("should allow $r via $l", policy.isAllowed(r, l)) }
        denied.forEach { (r, l) -> assertFalse("should deny $r via $l", policy.isAllowed(r, l)) }
    }

    @Test
    fun lanPolicyParsesLiteralsWithoutDnsAndUnmapsIpv4() {
        assertEquals(ip("192.168.1.2"), LanAccessPolicy.parseIpLiteral("::ffff:192.168.1.2"))
        assertEquals(ip("fe80::1"), LanAccessPolicy.parseIpLiteral("fe80::1%wlan0"))
        assertEquals(ip("::1"), LanAccessPolicy.parseIpLiteral("[::1]"))
        assertNull(LanAccessPolicy.parseIpLiteral("example.com"))
        assertNull(LanAccessPolicy.parseIpLiteral("localhost"))
        assertTrue(LanAccessPolicy.sameSubnet(ip("10.0.0.255"), ip("10.0.0.1"), 24))
        assertFalse(LanAccessPolicy.sameSubnet(ip("10.0.1.0"), ip("10.0.0.1"), 24))
        assertTrue(LanAccessPolicy.sameSubnet(ip("10.0.0.7"), ip("10.0.0.1"), 29))
        assertFalse(LanAccessPolicy.sameSubnet(ip("10.0.0.9"), ip("10.0.0.1"), 29))
        assertFalse("family mismatch", LanAccessPolicy.sameSubnet(ip("fe80::1"), ip("10.0.0.1"), 0))
    }

    @Test
    fun interfaceLookupIsCachedForTheTtl() {
        var calls = 0
        var now = 0L
        val cached = CachingInterfaceLookup({ calls++; null }, ttlMs = 1000, clock = { now })
        cached.interfaceOf(ip("192.168.43.1"))
        cached.interfaceOf(ip("192.168.43.1"))
        assertEquals(1, calls)
        now = 1500
        cached.interfaceOf(ip("192.168.43.1"))
        assertEquals(2, calls)
    }

    @Test
    fun directLanRequestsNeedAnIpHostAndNoForeignOrigin() {
        assertTrue(isDirectLanRequest("192.168.1.5:8080", null))
        assertTrue(isDirectLanRequest("192.168.1.5:8080", "http://192.168.1.5:8080"))
        assertTrue(isDirectLanRequest("[fe80::1]:8080", "http://[fe80::1]:8080"))
        assertTrue("the booth's own name", isDirectLanRequest("optibooth.local:8080", "http://optibooth.local:8080", ownName = "optibooth.local"))
        assertFalse("name of another booth", isDirectLanRequest("optibooth-2.local:8080", null, ownName = "optibooth.local"))
        assertFalse("no Host", isDirectLanRequest(null, null))
        assertFalse("foreign domain resolving to the tablet", isDirectLanRequest("evil.example:8080", "http://evil.example:8080"))
        assertFalse("other website", isDirectLanRequest("192.168.1.5:8080", "https://evil.example"))
        assertFalse("sandboxed page", isDirectLanRequest("192.168.1.5:8080", "null"))
        assertFalse("other port", isDirectLanRequest("192.168.1.5:8080", "http://192.168.1.5:9090"))
    }

    @Test
    fun keyStoreFailsClosed() {
        val dir = java.nio.file.Files.createTempDirectory("optibooth_keys").toFile()
        try {
            val file = java.io.File(dir, "keys.json")
            val first = ShareTokens(ShareKeyStore(file)).adminToken
            assertEquals("saved on first use", first, ShareTokens(ShareKeyStore(file)).adminToken)
            for (broken in listOf("", "{", """{"secret":"AAAA"}""", """{"secret":"***"}""")) {
                file.writeText(broken)
                assertNotEquals("unreadable keys must be replaced, not reused: $broken", first, ShareTokens(ShareKeyStore(file)).adminToken)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
