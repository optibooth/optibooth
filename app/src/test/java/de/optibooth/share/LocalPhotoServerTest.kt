package de.optibooth.share

import de.optibooth.render.frame.FrameOption
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.settings.RemoteTriggerAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalPhotoServerTest {

    private class FakeOverlayStore(
        val extraFrames: MutableList<FrameOption> = mutableListOf()
    ) : FrameOverlayStore {
        val imports = AtomicInteger(0)
        override fun listFrames(): List<FrameOption> = listOf(FrameOption("none", "No frame", null)) + extraFrames
        override fun importCustomOverlayBytes(bytes: ByteArray, label: String?): FrameOption? {
            imports.incrementAndGet()
            return FrameOption("custom_test", label ?: "Test", null)
        }
        override fun deleteCustomOverlay(frameId: String) {}
    }

    private class Env(
        val server: LocalPhotoServer,
        val port: Int,
        val photosDir: File,
        val store: FakeOverlayStore
    ) {
        val admin: String get() = server.currentAdminToken()
        val frames: String get() = server.currentFramesToken()
        val guest: String get() = server.currentGuestGalleryToken()
        val remote: String get() = server.currentRemoteToken()
        val guestRemote: String get() = server.currentGuestRemoteToken()
        val wall: String get() = server.currentWallToken()
        fun t(name: String): String = server.photoTokenFor(name)
    }

    private val jpegStub = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

    private fun withServer(
        photoShare: Boolean = true,
        frameUpload: Boolean = false,
        galleryIndex: Boolean = false,
        guestGallery: Boolean = false,
        remote: RemoteTriggerAccess = RemoteTriggerAccess.OFF,
        photoWall: Boolean = false,
        openAccess: Boolean = false,
        files: List<String> = listOf(PHOTO_A),
        keyStore: ShareKeyStore? = null,
        singles: List<String>? = null,
        hiddenSingles: Set<String> = emptySet(),
        block: (Env) -> Unit
    ) {
        val tempDir = Files.createTempDirectory("optibooth_srv_test").toFile()
        val photosDir = File(tempDir, "photos").apply { mkdirs() }
        files.forEach { File(photosDir, it).writeBytes(jpegStub) }
        val store = FakeOverlayStore()
        val server = LocalPhotoServer(
            photosDir = { photosDir },
            overlayRenderer = store,
            port = 0,
            webAssets = WebAssets.fromDirectory(WEB_ASSETS_DIR),
            keyStore = keyStore,
            singlesDir = singles?.let { names ->
                val dir = File(tempDir, "sources").apply { mkdirs() }
                names.forEach { File(dir, it).writeBytes(jpegStub) };
                { dir }
            },
            isSingleListed = { it !in hiddenSingles }
        )
        runBlocking {
            server.configure(
                photoShare = photoShare,
                frameUpload = frameUpload,
                galleryIndex = galleryIndex,
                guestGallery = guestGallery,
                remoteTrigger = remote,
                photoWall = photoWall,
                open = openAccess
            )
        }
        try {
            block(Env(server, server.listeningPort(), photosDir, store))
        } finally {
            server.stop()
            tempDir.deleteRecursively()
        }
    }

    private fun open(
        port: Int,
        path: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null
    ): HttpURLConnection {
        val conn = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 5000
            instanceFollowRedirects = false
            requestMethod = method
        }
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
        }
        return conn
    }

    private fun HttpURLConnection.bodyText(): String =
        (if (responseCode < 400) inputStream else errorStream)?.bufferedReader()?.readText().orEmpty()

    /** `/static/…` URLs a page references (stylesheets + scripts). */
    private fun staticRefs(html: String): List<String> =
        Regex("(?:src|href)=\"(/static/[^\"]+)\"").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    /** Page HTML plus the text of every static asset it references (what the browser actually runs). */
    private fun withAssets(port: Int, html: String): String =
        html + staticRefs(html).joinToString("\n", prefix = "\n") { open(port, it).bodyText() }

    private fun HttpURLConnection.bodyBytes(): ByteArray =
        (if (responseCode < 400) inputStream else errorStream)?.readBytes() ?: ByteArray(0)

    // region auth model

    @Test
    fun unauthenticatedRequestsAreRejectedAcrossProtectedEndpoints() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            for (p in listOf("/", "/gallery", "/share/$PHOTO_A", "/photo/$PHOTO_A", "/thumb/$PHOTO_A", "/frames", "/frames/list")) {
                assertEquals("expected 401 for $p", 401, open(env.port, p).responseCode)
            }
            assertEquals(401, open(env.port, "/frames/select/none", method = "POST").responseCode)
        }
    }

    @Test
    fun photoTokenUnlocksOnlyItsOwnFile() {
        withServer(files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val tA = env.t(PHOTO_A)
            assertEquals(22, tA.length)
            for (prefix in listOf("/share/", "/photo/", "/thumb/")) {
                assertEquals("$prefix own file", 200, open(env.port, "$prefix$PHOTO_A?t=$tA").responseCode)
                assertEquals("$prefix other file", 401, open(env.port, "$prefix$PHOTO_B?t=$tA").responseCode)
            }
            // Old global query parameter and the admin token do not unlock photos.
            assertEquals(401, open(env.port, "/photo/$PHOTO_A?token=$tA").responseCode)
            assertEquals(401, open(env.port, "/photo/$PHOTO_A?t=${env.admin}").responseCode)
            // Near-miss token (same length, last char flipped) is rejected.
            val flipped = tA.dropLast(1) + (if (tA.last() == 'A') 'B' else 'A')
            assertEquals(401, open(env.port, "/photo/$PHOTO_A?t=$flipped").responseCode)
        }
    }

    @Test
    fun tellsWhenAPhoneOpensAPhotoButNotWhenItMayNot() {
        withServer(photoShare = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val opened = java.util.concurrent.LinkedBlockingQueue<String>()
            env.server.onPhotoOpened { opened += it }
            assertEquals(401, open(env.port, "/share/$PHOTO_A").responseCode)
            assertEquals(200, open(env.port, "/share/$PHOTO_B?t=${env.t(PHOTO_B)}").responseCode)
            assertEquals(PHOTO_B, opened.poll(5, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("only the page that was allowed", opened.isEmpty())
        }
    }

    @Test
    fun pagesFollowTheGuestsBrowserLanguage() {
        withServer(photoShare = true) { env ->
            fun page(lang: String?) = open(
                env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}", headers = lang?.let { mapOf("Accept-Language" to it) }.orEmpty()
            )
            val german = page("de-DE,de;q=0.9,en;q=0.8")
            assertEquals("Accept-Language", german.getHeaderField("Vary"))
            val html = german.bodyText()
            assertTrue(html.contains("<html lang=\"de\">"))
            assertTrue(html.contains("Foto speichern"))
            assertTrue("scripts get their texts too", html.contains("Download gestartet"))
            for (lang in listOf(null, "en-GB", "fr-FR", "fr;q=1, en;q=0.9, de;q=0.5")) {
                val other = page(lang).bodyText()
                assertTrue("$lang", other.contains("<html lang=\"en\">") && other.contains("Save photo"))
            }
        }
    }

    @Test
    fun guestTokenCannotReachFrameManagementOrGallery() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            val guest = env.t(PHOTO_A)
            for (p in listOf("/", "/frames", "/frames/list", "/frames/preview/none")) {
                assertEquals("query $p", 401, open(env.port, "$p?token=$guest").responseCode)
                assertEquals("header $p", 401, open(env.port, p, headers = mapOf("X-Frame-Token" to guest)).responseCode)
                assertEquals("t-param $p", 401, open(env.port, "$p?t=$guest").responseCode)
            }
            assertEquals(401, open(env.port, "/frames/select/none?token=$guest", method = "POST").responseCode)
            assertEquals(401, open(env.port, "/frames/delete/custom_x?token=$guest", method = "POST").responseCode)
            val upload = open(env.port, "/frames/upload?token=$guest", method = "POST", body = png(100, 100))
            assertEquals(401, upload.responseCode)
            assertEquals(0, env.store.imports.get())
        }
    }

    @Test
    fun operatorLinksWorkOnAnyNumberOfDevicesWithoutCookies() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            repeat(3) { device ->
                for (link in listOf("/frames?token=${env.frames}", "/?token=${env.admin}")) {
                    val page = open(env.port, link)
                    assertEquals(
                        "device ${device + 1}, $link: the QR link must open the page itself (no redirect that drops " +
                            "the token from the address bar)",
                        200, page.responseCode
                    )
                    assertNull("$link must not depend on a cookie", page.getHeaderField("Set-Cookie"))
                    assertEquals("no-store", page.getHeaderField("Cache-Control"))
                }
            }
            val html = open(env.port, "/frames?token=${env.frames}").bodyText()
            assertTrue("the page's own requests need the token", html.contains("data-q=\"?token=${env.frames}\""))
            assertEquals(200, open(env.port, "/frames/list?token=${env.frames}").responseCode)
            assertEquals(200, open(env.port, "/frames/list", headers = mapOf("X-Frame-Token" to env.frames)).responseCode)
            assertEquals(200, open(env.port, "/frames/select/none?token=${env.frames}", method = "POST").responseCode)
        }
    }

    @Test
    fun framesLinkOpensNoPhotosAndCanBeRenewed() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            val old = env.frames
            assertEquals(
                "the frames link gets passed on and must not open the gallery of all photos",
                401, open(env.port, "/?token=$old").responseCode
            )
            assertTrue(
                "the operator gallery links the frame page with the frames token",
                open(env.port, "/?token=${env.admin}").bodyText().contains("/frames?token=$old")
            )
            env.server.rotateFramesToken()
            assertEquals(401, open(env.port, "/frames?token=$old").responseCode)
            assertEquals(401, open(env.port, "/frames/list?token=$old").responseCode)
            assertEquals(200, open(env.port, "/frames?token=${env.frames}").responseCode)
            assertEquals("gallery link unaffected", 200, open(env.port, "/?token=${env.admin}").responseCode)
        }
    }

    @Test
    fun operatorPagesWithoutTokenExplainWhatToDo() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            for (path in listOf("/frames", "/frames?token=wrong", "/")) {
                val page = open(env.port, path)
                assertEquals(path, 401, page.responseCode)
                assertTrue("$path must be a page, not bare text", page.contentType.orEmpty().startsWith("text/html"))
                assertTrue("$path must say how to get access", page.bodyText().contains("scan the QR code", ignoreCase = true))
            }
        }
        withServer(frameUpload = false) { env ->
            val off = open(env.port, "/frames")
            assertEquals(403, off.responseCode)
            assertTrue(off.bodyText().contains("Frame page off"))
        }
    }

    @Test
    fun openAccessNeedsNoTokenOnAnyEnabledPage() {
        withServer(
            frameUpload = true, galleryIndex = true, guestGallery = true, photoWall = true,
            remote = RemoteTriggerAccess.QR_ONLY, openAccess = true
        ) { env ->
            val pages = listOf(
                "/", "/frames", "/frames/list", "/gallery", "/gallery/feed", "/wall", "/wall/feed", "/remote", "/remote/status",
                "/share/$PHOTO_A", "/photo/$PHOTO_A"
            )
            for (p in pages) assertEquals("open access: $p", 200, open(env.port, p).responseCode)
            assertEquals(200, open(env.port, "/frames/upload", method = "POST", body = png(100, 100)).responseCode)
            for (url in listOfNotNull(env.server.getFrameUploadUrl(), env.server.getGalleryUrl(), env.server.getRemoteTriggerUrl(), env.server.getWallUrl())) {
                assertFalse("operator links are short enough to type: $url", url.contains('?'))
            }
            env.server.getPhotoUrl(PHOTO_A)?.let { assertTrue("guest links outlive open access: $it", it.contains("?t=")) }

            runBlocking {
                env.server.configure(
                    photoShare = true, frameUpload = true, galleryIndex = true, guestGallery = true, photoWall = true,
                    remoteTrigger = RemoteTriggerAccess.QR_ONLY, open = false
                )
            }
            for (p in pages) assertEquals("protection back on: $p", 401, open(env.port, p).responseCode)
        }
    }

    @Test
    fun openAccessDoesNotSwitchFeaturesOn() {
        withServer(photoShare = true, openAccess = true) { env ->
            for (p in listOf("/frames", "/frames/list", "/gallery", "/wall", "/remote")) {
                assertEquals("switched off stays off: $p", 403, open(env.port, p).responseCode)
            }
            assertEquals("operator gallery off", 404, open(env.port, "/").responseCode)
        }
    }

    @Test
    fun openAccessRefusesRequestsFromForeignWebsites() {
        withServer(frameUpload = true, openAccess = true) { env ->
            // Raw socket: HttpURLConnection does not let us set Host/Origin.
            fun post(host: String, origin: String?): String = java.net.Socket("127.0.0.1", env.port).use { s ->
                s.soTimeout = 5000
                val originLine = origin?.let { "Origin: $it\r\n" }.orEmpty()
                s.getOutputStream().write(
                    "POST /frames/select/none HTTP/1.1\r\nHost: $host\r\n${originLine}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                )
                s.getInputStream().bufferedReader().readLine().split(' ')[1]
            }
            val own = "127.0.0.1:${env.port}"
            assertEquals("200", post(own, "http://$own"))
            assertEquals("cross-site POST", "401", post(own, "http://evil.example"))
            assertEquals("DNS rebinding", "401", post("evil.example:${env.port}", "http://evil.example:${env.port}"))
        }
    }

    @Test
    fun galleryIndexIsDisabledByDefaultAndAdminOnlyWhenEnabled() {
        withServer(galleryIndex = false) { env ->
            assertEquals(404, open(env.port, "/?token=${env.admin}").responseCode)
            assertFalse(env.server.galleryIndexEnabled)
            assertNull(env.server.getGalleryUrl())
        }
        withServer(galleryIndex = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val conn = open(env.port, "/?token=${env.admin}")
            assertEquals(200, conn.responseCode)
            val body = conn.bodyText()
            assertTrue(body.contains("/thumb/$PHOTO_A?t=${env.t(PHOTO_A)}"))
            assertTrue(body.contains("/share/$PHOTO_B?t=${env.t(PHOTO_B)}"))
            assertFalse("index must not leak the admin token", body.contains(env.admin))
            env.server.getGalleryUrl()?.let { assertTrue(it.contains("token=${env.admin}")) }
        }
    }

    @Test
    fun guestGalleryIsOffByDefaultAndNotLinkedFromSharePage() {
        withServer(galleryIndex = true) { env ->
            assertFalse(env.server.guestGalleryEnabled)
            val html = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            assertFalse(html.contains("galleryBtn"))
            assertFalse(html.contains("/gallery"))
            assertEquals(403, open(env.port, "/gallery?g=${env.guest}").responseCode)
            assertEquals(401, open(env.port, "/gallery?g=wrong").responseCode)
        }
    }

    @Test
    fun guestGalleryWhenEnabledIsLinkedFromSharePageAndListsAllPhotos() {
        withServer(guestGallery = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val share = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}")
            assertEquals(200, share.responseCode)
            val shareHtml = share.bodyText()
            assertTrue(shareHtml.contains("id=\"galleryBtn\""))
            assertTrue(shareHtml.contains("href=\"/gallery?g=${env.guest}#p-IMG_20261212_0001_jpg\""))
            assertFalse(shareHtml.contains(env.admin))

            assertEquals(401, open(env.port, "/gallery").responseCode)
            assertEquals(401, open(env.port, "/gallery?g=${env.t(PHOTO_A)}").responseCode)
            assertEquals("admin token is not a guest-gallery token", 401, open(env.port, "/gallery?g=${env.admin}").responseCode)

            val gallery = open(env.port, "/gallery?g=${env.guest}")
            assertEquals(200, gallery.responseCode)
            assertNull("guest gallery must not set cookies", gallery.getHeaderField("Set-Cookie"))
            val html = gallery.bodyText()
            for (name in listOf(PHOTO_A, PHOTO_B)) {
                assertTrue(html.contains("href='/share/$name?t=${env.t(name)}'"))
                assertTrue(html.contains("src='/thumb/$name?t=${env.t(name)}&amp;v="))
            }
            assertTrue(html.contains("id='p-IMG_20261212_0001_jpg'"))
            assertFalse("guest gallery must not leak the admin token", html.contains(env.admin))
            assertFalse("no operator links for guests", html.contains("/frames"))
        }
    }

    @Test
    fun guestGalleryLinksDieForGoodWhenTheGalleryIsSwitchedOff() {
        withServer(guestGallery = true) { env ->
            val token = env.guest
            // Pausing photo share only blocks; the gallery link survives it.
            runBlocking { env.server.configure(photoShare = false, frameUpload = true, guestGallery = true) }
            assertEquals(403, open(env.port, "/gallery?g=$token").responseCode)
            runBlocking { env.server.configure(photoShare = true, frameUpload = true, guestGallery = true) }
            assertEquals(200, open(env.port, "/gallery?g=$token").responseCode)
            // Switching the gallery off revokes the link; re-enabling issues a new one.
            runBlocking { env.server.configure(photoShare = true, frameUpload = true, guestGallery = false) }
            assertEquals(401, open(env.port, "/gallery?g=$token").responseCode)
            runBlocking { env.server.configure(photoShare = true, frameUpload = true, guestGallery = true) }
            assertNotEquals(token, env.guest)
            assertEquals(401, open(env.port, "/gallery?g=$token").responseCode)
            assertEquals(401, open(env.port, "/gallery/feed?g=$token").responseCode)
            assertEquals(200, open(env.port, "/gallery?g=${env.guest}").responseCode)
            assertTrue(open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText().contains("/gallery?g=${env.guest}"))
        }
    }

    @Test
    fun aPhotoSavedAgainGetsNewPictureLinksButKeepsItsPage() {
        withServer(guestGallery = true) { env ->
            fun feed() = open(env.port, "/gallery/feed?g=${env.guest}").bodyText()
            fun link(json: String, key: String) = Regex("\"$key\":\"([^\"]+)\"").find(json)!!.groupValues[1]
            val photo = File(env.photosDir, PHOTO_A).apply { setLastModified(1_700_000_000_000) }
            val before = feed()
            photo.setLastModified(1_700_000_060_000)
            val after = feed()
            for (key in listOf("thumb", "view", "full", "dl")) {
                assertNotEquals("phones keep '$key' for an hour, the old look with it", link(before, key), link(after, key))
                assertEquals(200, open(env.port, link(after, key)).responseCode)
            }
            assertEquals("the QR code stays valid", link(before, "share"), link(after, "share"))
        }
    }

    @Test
    fun theOperatorSeesHowManyPhotosThereAreInAll() {
        withServer(galleryIndex = true, files = List(301) { "IMG_20261212_%04d.jpg".format(it) }) { env ->
            val html = open(env.port, "/?token=${env.admin}").bodyText()
            assertTrue("the page lists only the newest ones", html.contains("class=\"count\">301</span>"))
        }
    }

    @Test
    fun guestGalleryFeedListsPerPhotoLinksAndSharesTheGalleryGate() {
        withServer(guestGallery = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val html = open(env.port, "/gallery?g=${env.guest}").bodyText()
            assertTrue("gallery page polls its own feed", html.contains("data-feed=\"/gallery/feed?g=${env.guest}\""))

            val feed = open(env.port, "/gallery/feed?g=${env.guest}")
            assertEquals(200, feed.responseCode)
            assertEquals("no-store", feed.getHeaderField("Cache-Control"))
            val json = feed.bodyText()
            for (name in listOf(PHOTO_A, PHOTO_B)) {
                val t = env.t(name)
                assertTrue(json, json.contains("\"share\":\"/share/$name?t=$t\""))
                assertTrue(json, json.contains("\"thumb\":\"/thumb/$name?t=$t&v="))
                assertTrue(json, Regex("\"dl\":\"/photo/$name\\?t=$t&v=\\d+&download=1\"").containsMatchIn(json))
            }
            assertTrue(json.contains("\"id\":\"p-IMG_20261212_0001_jpg\""))
            assertFalse(json.contains(env.admin))

            assertEquals(401, open(env.port, "/gallery/feed").responseCode)
            assertEquals(401, open(env.port, "/gallery/feed?g=${env.t(PHOTO_A)}").responseCode)
            runBlocking { env.server.configure(photoShare = false, frameUpload = true, guestGallery = true) }
            assertEquals(403, open(env.port, "/gallery/feed?g=${env.guest}").responseCode)
        }
    }

    @Test
    fun guestHtmlErrorsAreFriendlyPagesWithUnchangedStatus() {
        withServer(guestGallery = true) { env ->
            val expired = open(env.port, "/share/$PHOTO_A?t=wrong")
            assertEquals(401, expired.responseCode)
            assertTrue(expired.getHeaderField("Content-Type").orEmpty().startsWith("text/html"))
            assertNotNull(expired.getHeaderField("WWW-Authenticate"))
            assertTrue(expired.bodyText().contains("Link expired"))

            File(env.photosDir, PHOTO_A).delete()
            val gone = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}")
            assertEquals(404, gone.responseCode)
            assertTrue(gone.bodyText().contains("Photo not found"))

            // Image routes stay plain (they are loaded by <img>, never shown as a page).
            val photo = open(env.port, "/photo/$PHOTO_A?t=wrong")
            assertEquals(401, photo.responseCode)
            assertTrue(photo.getHeaderField("Content-Type").orEmpty().startsWith("text/plain"))
        }
    }

    @Test
    fun generatedUrlsCarryTheRightTokenKind() {
        withServer(frameUpload = true) { env ->
            // QR URLs need a non-loopback IPv4; sandboxed CI may lack one.
            env.server.getPhotoUrl(PHOTO_A)?.let { url ->
                assertTrue(url.contains("/share/$PHOTO_A?t=${env.t(PHOTO_A)}"))
                assertFalse(url.contains(env.admin))
            }
            env.server.getFrameUploadUrl()?.let { url ->
                assertTrue(url.contains("/frames?token=${env.frames}"))
            }
        }
    }

    @Test
    fun linksSurviveARestartUntilTheyAreRevoked() {
        val dir = Files.createTempDirectory("optibooth_keys").toFile()
        try {
            val file = File(dir, "share_keys.json")
            var photo = ""
            var revokedFrames = ""
            withServer(frameUpload = true, keyStore = ShareKeyStore(file)) { env ->
                revokedFrames = env.frames
                env.server.rotateFramesToken()
                photo = env.t(PHOTO_A)
                env.server.stop()
                env.server.stop() // idempotent
                runBlocking { env.server.configure(photoShare = true, frameUpload = true) }
                assertEquals(200, open(env.server.listeningPort(), "/photo/$PHOTO_A?t=$photo").responseCode)
            }
            withServer(frameUpload = true, keyStore = ShareKeyStore(file)) { env ->
                assertEquals("photo link after an app restart", 200, open(env.port, "/photo/$PHOTO_A?t=$photo").responseCode)
                assertEquals("a renewed link must stay dead after a restart", 401, open(env.port, "/frames?token=$revokedFrames").responseCode)
                env.server.revokeAllLinks()
                assertEquals(401, open(env.port, "/photo/$PHOTO_A?t=$photo").responseCode)
                assertEquals(200, open(env.port, "/photo/$PHOTO_A?t=${env.t(PHOTO_A)}").responseCode)
            }
            withServer(keyStore = ShareKeyStore(file)) { env ->
                assertEquals("revoked links stay dead after a restart", 401, open(env.port, "/photo/$PHOTO_A?t=$photo").responseCode)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun peersFromAnotherNetworkGetAReadablePage() {
        withServer { env ->
            env.server.isPeerAllowed = { _, _ -> false }
            val page = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}", headers = mapOf("Accept" to "text/html,*/*"))
            assertEquals(403, page.responseCode)
            val html = page.bodyText()
            assertTrue(html.contains("Wrong network"))
            assertTrue("other files are blocked for this peer, the page must not need any", staticRefs(html).isEmpty())
            val image = open(env.port, "/photo/$PHOTO_A?t=${env.t(PHOTO_A)}", headers = mapOf("Accept" to "image/*"))
            assertEquals(403, image.responseCode)
            assertEquals("Forbidden", image.bodyText())
        }
    }

    // endregion

    // region share page + photo routes

    @Test
    fun sharePageUsesPerPhotoLinksDownloadFirstAndNoWorkaroundProse() {
        withServer(frameUpload = true, galleryIndex = true) { env ->
            val t = env.t(PHOTO_A)
            val conn = open(env.port, "/share/$PHOTO_A?t=$t")
            assertEquals(200, conn.responseCode)
            assertNull("guest share page must not set cookies", conn.getHeaderField("Set-Cookie"))
            val html = conn.bodyText()
            assertTrue(html.contains("src=\"/view/$PHOTO_A?t=$t&amp;v="))
            assertTrue(Regex("href=\"/photo/$PHOTO_A\\?t=$t&amp;v=\\d+&amp;download=1\"").containsMatchIn(html))
            assertTrue(html.contains("id=\"downloadBtn\" class=\"btn btn-primary\""))
            assertTrue("share button hidden until capability-checked", html.contains("type=\"button\" hidden"))
            val full = withAssets(env.port, html)
            assertTrue(full.contains("window.isSecureContext"))
            assertTrue(full.contains("navigator.canShare"))
            assertFalse(full.contains("HTTPS"))
            assertFalse(full.contains("View all photos"))
            assertFalse(full.contains("/gallery"))
            assertFalse(full.contains("/remote"))
            assertFalse(html.contains("href=\"/\""))
            assertFalse(html.contains(env.admin))

            val inline = open(env.port, "/photo/$PHOTO_A?t=$t")
            assertEquals(200, inline.responseCode)
            assertTrue(inline.getHeaderField("Content-Disposition").orEmpty().startsWith("inline"))
            val dl = open(env.port, "/photo/$PHOTO_A?t=$t&download=1")
            assertEquals(200, dl.responseCode)
            assertTrue(dl.getHeaderField("Content-Disposition").orEmpty().startsWith("attachment"))
        }
    }

    @Test
    fun securityHeadersArePresentOnAllResponses() {
        withServer { env ->
            val t = env.t(PHOTO_A)
            val responses = listOf(
                open(env.port, "/share/$PHOTO_A?t=$t"),
                open(env.port, "/photo/$PHOTO_A?t=$t"),
                open(env.port, "/photo/$PHOTO_A"),
                open(env.port, "/does-not-exist")
            )
            for (c in responses) {
                c.responseCode
                assertEquals("no-referrer", c.getHeaderField("Referrer-Policy"))
                assertEquals("nosniff", c.getHeaderField("X-Content-Type-Options"))
                assertEquals("DENY", c.getHeaderField("X-Frame-Options"))
                val csp = c.getHeaderField("Content-Security-Policy").orEmpty()
                assertTrue(csp.contains("default-src 'self'"))
                assertTrue(csp.contains("img-src 'self' blob: data:"))
                val scriptSrc = csp.split(';').map { it.trim() }.single { it.startsWith("script-src") }
                assertEquals("scripts only from /static (no inline script)", "script-src 'self'", scriptSrc)
            }
            assertEquals("no-store", responses[0].getHeaderField("Cache-Control"))
        }
    }

    @Test
    fun photoRoutesBlockTraversalMalformedEncodingAndNonGet() {
        withServer { env ->
            File(env.photosDir.parentFile, "secret.jpg").writeBytes(byteArrayOf(1, 2, 3))
            val ts = env.t("secret.jpg")
            assertEquals(404, open(env.port, "/photo/../secret.jpg?t=$ts").responseCode)
            assertEquals(404, open(env.port, "/photo/..%2Fsecret.jpg?t=$ts").responseCode)
            assertEquals(404, open(env.port, "/share/../secret.jpg?t=$ts").responseCode)
            assertEquals(400, open(env.port, "/photo/%ZZ").responseCode)
            assertEquals(400, open(env.port, "/share/%ZZ").responseCode)
            assertEquals(405, open(env.port, "/photo/$PHOTO_A?t=${env.t(PHOTO_A)}", method = "POST").responseCode)
        }
    }

    @Test
    fun photoShareDisabledReturns403() {
        withServer(photoShare = false, frameUpload = true) { env ->
            assertEquals(403, open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").responseCode)
            assertNull(env.server.getPhotoUrl(PHOTO_A))
        }
    }

    // endregion

    // region thumbnails

    @Test
    fun thumbnailIsEncodedOnceAndServedFromDiskCache() {
        withServer { env ->
            val calls = AtomicInteger(0)
            val fakeThumb = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
            env.server.thumbEncoder = { calls.incrementAndGet(); fakeThumb }
            val url = "/thumb/$PHOTO_A?t=${env.t(PHOTO_A)}"

            val first = open(env.port, url)
            assertEquals(200, first.responseCode)
            assertArrayEquals(fakeThumb, first.bodyBytes())
            val second = open(env.port, url)
            assertEquals(200, second.responseCode)
            assertArrayEquals(fakeThumb, second.bodyBytes())
            assertEquals("second request must not decode again", 1, calls.get())

            val cacheFile = env.server.thumbCacheFileFor(File(env.photosDir, PHOTO_A))
            assertTrue(cacheFile.isFile)
            assertFalse("cache must live outside the photos dir", cacheFile.parentFile == env.photosDir)

            // A changed photo (new mtime/length) gets a fresh thumbnail; stale variant is pruned.
            File(env.photosDir, PHOTO_A).apply { writeBytes(jpegStub + jpegStub); setLastModified(lastModified() + 5_000) }
            assertEquals(200, open(env.port, url).responseCode)
            assertEquals(2, calls.get())
            assertFalse(cacheFile.exists())
        }
    }

    @Test
    fun thumbnailFallsBackToOriginalWhenEncodingFails() {
        withServer { env ->
            env.server.thumbEncoder = { null }
            val conn = open(env.port, "/thumb/$PHOTO_A?t=${env.t(PHOTO_A)}")
            assertEquals(200, conn.responseCode)
            assertArrayEquals(jpegStub, conn.bodyBytes())
        }
    }

    @Test
    fun thumbnailDecodesAreBoundedToTwoConcurrent() {
        val names = (1..8).map { "IMG_20261212_10%02d.jpg".format(it) }
        withServer(files = names) { env ->
            val inFlight = AtomicInteger(0)
            val maxInFlight = AtomicInteger(0)
            env.server.thumbEncoder = {
                val now = inFlight.incrementAndGet()
                maxInFlight.accumulateAndGet(now, ::maxOf)
                Thread.sleep(80)
                inFlight.decrementAndGet()
                jpegStub
            }
            val pool = Executors.newFixedThreadPool(names.size)
            val start = CountDownLatch(1)
            val codes = names.map { n ->
                pool.submit<Int> {
                    start.await()
                    open(env.port, "/thumb/$n?t=${env.t(n)}").responseCode
                }
            }
            start.countDown()
            val results = codes.map { it.get(10, TimeUnit.SECONDS) }
            pool.shutdownNow()
            assertTrue(results.all { it == 200 })
            assertTrue("max concurrent decodes was ${maxInFlight.get()}", maxInFlight.get() in 1..2)
        }
    }

    // endregion

    // region uploads

    @Test
    fun uploadRejectsDecompressionBombBeforeImport() {
        withServer(frameUpload = true) { env ->
            val bomb = open(env.port, "/frames/upload?token=${env.frames}", method = "POST", body = png(20_000, 20_000))
            assertEquals(413, bomb.responseCode)
            assertTrue(bomb.bodyText().contains("too_large"))

            val tooManyPixels = open(env.port, "/frames/upload?token=${env.frames}", method = "POST", body = png(8_000, 6_000))
            assertEquals(413, tooManyPixels.responseCode)

            val garbage = open(env.port, "/frames/upload?token=${env.frames}", method = "POST", body = ByteArray(64) { 7 })
            assertEquals(400, garbage.responseCode)
            assertEquals(0, env.store.imports.get())

            val ok = open(env.port, "/frames/upload?token=${env.frames}&activate=1", method = "POST", body = png(3000, 2000))
            assertEquals(200, ok.responseCode)
            assertTrue(ok.bodyText().contains("\"ok\":true"))
            assertEquals(1, env.store.imports.get())
        }
    }

    @Test
    fun svgFramePreviewIsSandboxedAndNeverCachedAsPage() {
        withServer(frameUpload = true) { env ->
            val svg = File(env.photosDir.parentFile, "custom_1.svg").apply {
                writeText("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"1\" height=\"1\"/></svg>")
            }
            env.store.extraFrames += FrameOption("custom_1.svg", "Vektor", svg)
            val conn = open(env.port, "/frames/preview/custom_1.svg", headers = mapOf("X-Frame-Token" to env.frames))
            assertEquals(200, conn.responseCode)
            assertTrue(conn.contentType.orEmpty().startsWith("image/svg+xml"))
            val csp = conn.getHeaderField("Content-Security-Policy").orEmpty()
            assertEquals(LocalPhotoServer.FRAME_PREVIEW_CSP, csp)
            assertTrue("opaque origin, no script", csp.startsWith("sandbox;") && csp.contains("default-src 'none'"))
            assertFalse(csp.contains("script-src"))
            assertEquals("nosniff", conn.getHeaderField("X-Content-Type-Options"))
            assertEquals(401, open(env.port, "/frames/preview/custom_1.svg").responseCode)
        }
    }

    // endregion

    // region remote shutter

    private class FakeShutter(var status: RemoteShutterStatus = RemoteShutterStatus(RemoteShutterState.READY)) : RemoteShutter {
        val triggers = AtomicInteger(0)
        @Volatile var pendingResult: ((File?) -> Unit)? = null
        override fun status(): RemoteShutterStatus = status
        override suspend fun trigger(onResult: (File?) -> Unit): Boolean {
            if (status.state != RemoteShutterState.READY) return false
            triggers.incrementAndGet()
            pendingResult = onResult
            status = RemoteShutterStatus(RemoteShutterState.COUNTDOWN, countdown = 3)
            return true
        }

        val wakes = AtomicInteger(0)
        @Volatile var frame: String? = null
        override suspend fun wake(): Boolean = true.also { wakes.incrementAndGet() }
        override fun style(): RemoteStyle? = frame?.let { chosen ->
            RemoteStyle(listOf(RemoteStyleSection(RemoteStyleKind.FRAME, listOf("none", "a b").map { RemoteStyleOption(it, it == chosen, name = it, previewVersion = "1") })))
        }
        override suspend fun selectStyle(kind: RemoteStyleKind, id: String): Boolean =
            (style()?.has(kind, id) == true).also { if (it) frame = id }
        override suspend fun stylePreview(kind: RemoteStyleKind, id: String): RemotePreview? =
            if (style()?.has(kind, id) == true) RemotePreview(byteArrayOf(1, 2, 3), isPng = true) else null
    }

    private fun Env.configureRemote(access: RemoteTriggerAccess, photoShare: Boolean = true) =
        runBlocking { server.configure(photoShare = photoShare, frameUpload = false, remoteTrigger = access) }

    @Test
    fun remoteIsOffByDefaultAndNotLinked() {
        withServer { env ->
            assertEquals(RemoteTriggerAccess.OFF, env.server.remoteTriggerAccess)
            assertNull(env.server.getRemoteTriggerUrl())
            assertEquals(403, open(env.port, "/remote?r=${env.remote}").responseCode)
            assertEquals(403, open(env.port, "/remote/status?r=${env.remote}").responseCode)
            assertEquals(403, open(env.port, "/remote/trigger?r=${env.remote}", method = "POST").responseCode)
            assertEquals(401, open(env.port, "/remote").responseCode)
            assertEquals(401, open(env.port, "/remote?r=${env.t(PHOTO_A)}").responseCode)
            assertEquals("admin token is no remote token", 401, open(env.port, "/remote?r=${env.admin}").responseCode)
            val html = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            assertFalse(html.contains("remoteBtn"))
            assertFalse(html.contains("/remote"))
        }
    }

    @Test
    fun qrOnlyRemoteAcceptsOnlyTheOperatorTokenAndIsNotLinkedForGuests() {
        withServer(remote = RemoteTriggerAccess.QR_ONLY) { env ->
            // QR URLs need a non-loopback IPv4; sandboxed CI may lack one.
            env.server.getRemoteTriggerUrl()?.let { url -> assertTrue(url.endsWith("/remote?r=${env.remote}")) }
            val page = open(env.port, "/remote?r=${env.remote}")
            assertEquals(200, page.responseCode)
            val html = page.bodyText()
            assertTrue(html.contains("id=\"shutter\""))
            assertFalse("remote page must not leak the admin token", html.contains(env.admin))
            assertEquals(403, open(env.port, "/remote?r=${env.guestRemote}").responseCode)
            val share = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            assertFalse(share.contains("remoteBtn"))
            assertFalse(share.contains(env.remote))
        }
    }

    @Test
    fun everyoneRemoteIsLinkedFromSharePagesWithTheGuestToken() {
        withServer(remote = RemoteTriggerAccess.EVERYONE) { env ->
            val share = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            assertTrue(share.contains("id=\"remoteBtn\""))
            assertTrue(share.contains("href=\"/remote?r=${env.guestRemote}\""))
            assertFalse("operator remote token stays private", share.contains(env.remote))
            assertEquals(200, open(env.port, "/remote?r=${env.guestRemote}").responseCode)
            assertEquals(200, open(env.port, "/remote?r=${env.remote}").responseCode)
            // Narrowing to QR_ONLY revokes guest links for good; the operator link stays.
            val oldGuest = env.guestRemote
            env.configureRemote(RemoteTriggerAccess.QR_ONLY)
            assertEquals(401, open(env.port, "/remote/status?r=$oldGuest").responseCode)
            assertEquals(200, open(env.port, "/remote/status?r=${env.remote}").responseCode)
            env.configureRemote(RemoteTriggerAccess.EVERYONE)
            assertNotEquals(oldGuest, env.guestRemote)
            assertEquals(401, open(env.port, "/remote/status?r=$oldGuest").responseCode)
            assertEquals(200, open(env.port, "/remote/status?r=${env.guestRemote}").responseCode)
        }
    }

    @Test
    fun remoteWakesTheBoothAndChoosesWhatItOffers() {
        val shutter = FakeShutter()
        withServer(remote = RemoteTriggerAccess.QR_ONLY) { env ->
            env.server.registerRemoteShutter(shutter)
            val r = "r=${env.remote}"
            assertEquals(200, open(env.port, "/remote/wake?$r", method = "POST").responseCode)
            assertEquals(1, shutter.wakes.get())

            assertEquals("operator does not allow choosing", 404, open(env.port, "/remote/style?$r").responseCode)
            assertEquals(409, open(env.port, "/remote/style?$r&kind=frame&id=none", method = "POST").responseCode)

            shutter.frame = "none"
            val offered = open(env.port, "/remote/style?$r").bodyText()
            assertTrue(offered, offered.contains("\"kind\":\"frame\"") && offered.contains("id=a%20b"))
            assertEquals(200, open(env.port, "/remote/style?$r&kind=frame&id=a%20b", method = "POST").responseCode)
            assertEquals("a b", shutter.frame)
            assertEquals("not offered", 409, open(env.port, "/remote/style?$r&kind=frame&id=other", method = "POST").responseCode)
            assertEquals("unknown kind", 400, open(env.port, "/remote/style?$r&kind=x&id=none", method = "POST").responseCode)

            val preview = open(env.port, "/remote/preview?$r&kind=frame&id=none")
            assertEquals("image/png", preview.contentType)
            assertArrayEquals(byteArrayOf(1, 2, 3), preview.bodyBytes())
            assertEquals(404, open(env.port, "/remote/preview?$r&kind=frame&id=other").responseCode)
        }
    }

    @Test
    fun wakingAndChoosingNeedTheRemoteToken() {
        val shutter = FakeShutter().apply { frame = "none" }
        withServer(remote = RemoteTriggerAccess.QR_ONLY) { env ->
            env.server.registerRemoteShutter(shutter)
            for ((token, code) in listOf("" to 401, "?r=${env.guestRemote}" to 403)) {
                val more = if (token.isEmpty()) "?" else "$token&"
                assertEquals(code, open(env.port, "/remote/wake$token", method = "POST").responseCode)
                assertEquals(code, open(env.port, "/remote/style$token").responseCode)
                assertEquals(code, open(env.port, "/remote/style${more}kind=frame&id=a%20b", method = "POST").responseCode)
                assertEquals(code, open(env.port, "/remote/preview${more}kind=frame&id=none").responseCode)
            }
            assertEquals(0, shutter.wakes.get())
            assertEquals("none", shutter.frame)
        }
    }

    @Test
    fun largePhotosDownloadCompletelyForSeveralPhonesAtOnce() {
        val photo = ByteArray(12 * 1024 * 1024) { (it * 31 + it / 251).toByte() }
        withServer { env ->
            File(env.photosDir, PHOTO_A).writeBytes(photo)
            val link = "/photo/$PHOTO_A?t=${env.t(PHOTO_A)}&download=1"
            // A guest closes the page in the middle of the transfer.
            open(env.port, link).apply { inputStream.read(ByteArray(1024)); disconnect() }
            val pool = Executors.newFixedThreadPool(8)
            try {
                val loads = (1..24).map { pool.submit<HttpURLConnection> { open(env.port, link).also { c -> assertArrayEquals(photo, c.bodyBytes()) } } }
                for (load in loads) {
                    val c = load.get(60, TimeUnit.SECONDS)
                    assertEquals("browsers call a download without its length failed if the Wi-Fi drops", photo.size.toLong(), c.contentLengthLong)
                    assertTrue(c.getHeaderField("Content-Disposition").startsWith("attachment; filename=Optibooth_"))
                }
            } finally {
                pool.shutdownNow()
            }
            val rest = open(env.port, link, headers = mapOf("Range" to "bytes=5000000-"))
            assertEquals("an interrupted download continues where it stopped", 206, rest.responseCode)
            assertArrayEquals(photo.copyOfRange(5_000_000, photo.size), rest.bodyBytes())
        }
    }

    @Test
    fun guestGalleryOffersSingleShotsAsTheirOwnSet() {
        val single = "src_0123456789abcdef01234567.jpg"
        withServer(guestGallery = true, singles = listOf(single, "notes.jpg")) { env ->
            val finished = open(env.port, "/gallery?g=${env.guest}").bodyText()
            assertTrue(finished.contains("href='/gallery?g=${env.guest}&amp;set=singles'"))
            assertFalse("finished pictures only", finished.contains(single))
            val page = open(env.port, "/gallery?g=${env.guest}&set=singles").bodyText()
            assertTrue(page.contains(single))
            assertFalse(page.contains(PHOTO_A))
            val feed = open(env.port, "/gallery/feed?g=${env.guest}&set=singles").bodyText()
            assertTrue(feed.contains(single))
            assertFalse("only files of the source store", feed.contains("notes.jpg"))
            assertEquals(200, open(env.port, "/photo/$single?t=${env.t(single)}").responseCode)
            assertEquals(401, open(env.port, "/photo/$single").responseCode)
        }
        withServer(guestGallery = false, singles = listOf(single)) { env ->
            assertEquals(403, open(env.port, "/gallery?g=${env.guest}&set=singles").responseCode)
        }
    }

    @Test
    fun oneLinkOpensExactlyThePhotosOfItsSet() {
        withServer(files = listOf(PHOTO_A, PHOTO_B, "IMG_20261224_120000.jpg")) { env ->
            fun path(names: List<String>) = env.server.photoSetPath(names)
            val link = path(listOf(PHOTO_B, PHOTO_A))
            assertEquals("the same photos keep their QR code", link, path(listOf(PHOTO_A, PHOTO_B)))

            val page = open(env.port, link).bodyText()
            assertTrue(page.contains(PHOTO_A) && page.contains(PHOTO_B))
            assertFalse("nobody else's photos", page.contains("IMG_20261224_120000.jpg"))
            assertTrue("each opens with its own token", page.contains(env.t(PHOTO_A)))

            val id = link.substringAfter("s=").substringBefore("&")
            assertEquals("the id alone opens nothing", 401, open(env.port, "/photos?s=$id").responseCode)
            assertEquals("a token of another photo neither", 401, open(env.port, "/photos?s=$id&t=${env.t(PHOTO_A)}").responseCode)

            File(env.photosDir, PHOTO_A).delete()
            assertFalse(open(env.port, link).bodyText().contains(PHOTO_A))
            File(env.photosDir, PHOTO_B).delete()
            assertEquals(404, open(env.port, link).responseCode)

            env.server.revokeAllLinks()
            assertEquals(401, open(env.port, link).responseCode)
        }
    }

    @Test
    fun setsSurviveARestartAndDoNotPileUp() {
        val file = File(Files.createTempDirectory("sets").toFile(), "sets.json")
        val id = PhotoSets(file).idFor(listOf(PHOTO_B, PHOTO_A))
        assertEquals("a QR code printed or sent must go on working", listOf(PHOTO_A, PHOTO_B).sorted(), PhotoSets(file).names(id))

        val sets = PhotoSets(null)
        val ids = (0..PhotoSets.MAX_SETS).map { sets.idFor(listOf("IMG_$it.jpg")) }
        assertNull("the oldest makes way", sets.names(ids.first()))
        assertNotNull(sets.names(ids.last()))

        file.writeText("{ broken")
        assertNull(PhotoSets(file).names(id))
    }

    @Test
    fun theGuestGalleryLeavesOutTheShotsOfADeletedCollage() {
        val kept = "src_0123456789abcdef01234567.jpg"
        withServer(guestGallery = true, singles = listOf(kept), hiddenSingles = setOf(kept)) { env ->
            assertFalse(open(env.port, "/gallery?g=${env.guest}&set=singles").bodyText().contains(kept))
            assertFalse(open(env.port, "/gallery/feed?g=${env.guest}&set=singles").bodyText().contains(kept))
            assertEquals("the QR code the booth shows for it works", 200, open(env.port, "/photo/$kept?t=${env.t(kept)}").responseCode)
        }
    }

    @Test
    fun viewSizeIsCachedNextToTheThumbnailAndNeedsThePhotoToken() {
        withServer { env ->
            val small = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 7)
            env.server.thumbEncoder = { byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1) }
            env.server.viewEncoder = { small }
            assertEquals(401, open(env.port, "/view/$PHOTO_A").responseCode)
            val link = "/view/$PHOTO_A?t=${env.t(PHOTO_A)}"
            assertArrayEquals(small, open(env.port, link).inputStream.readBytes())
            assertEquals(3, open(env.port, "/thumb/$PHOTO_A?t=${env.t(PHOTO_A)}").inputStream.readBytes().size)
            env.server.viewEncoder = { error("must come from the cache, the thumbnail must not remove it") }
            assertArrayEquals(small, open(env.port, link).inputStream.readBytes())
        }
    }

    @Test
    fun photoPageCarriesTheQrCodeOfItsOwnLink() {
        withServer { env ->
            val html = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            val link = "http://127.0.0.1:${env.port}/share/$PHOTO_A?t=${env.t(PHOTO_A)}"
            assertTrue("QR code must lead to this photo over the guest's network", html.contains(QrCodeGenerator.svg(link)))
        }
    }

    @Test
    fun guestPagesLinkEachOtherButNeverTheOperatorRemote() {
        withServer(remote = RemoteTriggerAccess.EVERYONE, guestGallery = true) { env ->
            val gallery = open(env.port, "/gallery?g=${env.guest}").bodyText()
            assertTrue(gallery, gallery.contains("id=\"remoteBtn\" href=\"/remote?r=${env.guestRemote}\""))
            assertFalse("operator remote token stays private", gallery.contains(env.remote))
            val remote = open(env.port, "/remote?r=${env.guestRemote}").bodyText()
            assertTrue(remote, remote.contains("id=\"galleryBtn\" href=\"/gallery?g=${env.guest}\""))
            assertFalse("operator remote token stays private", remote.contains(env.remote))
        }
        withServer(remote = RemoteTriggerAccess.QR_ONLY) { env ->
            val remote = open(env.port, "/remote?r=${env.remote}").bodyText()
            assertFalse("gallery is off for guests", remote.contains("/gallery"))
            assertTrue("only the operator's phone keeps its link", remote.contains("data-operator=\"true\""))
        }
    }

    @Test
    fun onlyTheOperatorSeesTheCameraState() {
        withServer(remote = RemoteTriggerAccess.EVERYONE) { env ->
            val health = de.optibooth.camera.CameraHealth(batteryPercent = 12)
            env.server.registerRemoteShutter(FakeShutter(RemoteShutterStatus(RemoteShutterState.READY, camera = health)))
            val operator = open(env.port, "/remote/status?r=${env.remote}").bodyText()
            assertTrue(operator, operator.contains("\"battery\":12") && operator.contains("\"battery_low\""))
            val guest = open(env.port, "/remote/status?r=${env.guestRemote}").bodyText()
            assertFalse("guests must not see the camera state: $guest", guest.contains("battery"))
        }
    }

    @Test
    fun remoteKeepsTheServerUpWithoutPhotoShare() {
        withServer(photoShare = false, remote = RemoteTriggerAccess.QR_ONLY) { env ->
            assertEquals(200, open(env.port, "/remote?r=${env.remote}").responseCode)
            assertEquals(403, open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").responseCode)
        }
    }

    @Test
    fun triggerReportsStatusAndOnlyTheTriggeringTicketSeesThePhoto() {
        withServer(remote = RemoteTriggerAccess.EVERYONE, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            val noBridge = open(env.port, "/remote/trigger?r=${env.remote}", method = "POST")
            assertEquals(503, noBridge.responseCode)

            val shutter = FakeShutter()
            env.server.registerRemoteShutter(shutter)
            val ready = open(env.port, "/remote/status?r=${env.guestRemote}").bodyText()
            assertTrue(ready, ready.contains("\"state\":\"ready\""))

            val trig = open(env.port, "/remote/trigger?r=${env.guestRemote}", method = "POST")
            assertEquals(200, trig.responseCode)
            val ticket = Regex("\"ticket\":\"([^\"]+)\"").find(trig.bodyText())!!.groupValues[1]
            assertEquals(1, shutter.triggers.get())

            val busy = open(env.port, "/remote/trigger?r=${env.remote}", method = "POST")
            assertEquals(409, busy.responseCode)
            assertTrue(busy.bodyText().contains("\"error\":\"countdown\""))
            assertEquals(1, shutter.triggers.get())

            val counting = open(env.port, "/remote/status?r=${env.guestRemote}&ticket=$ticket").bodyText()
            assertTrue(counting, counting.contains("\"countdown\":3"))
            assertTrue(counting, counting.contains("\"result\":{\"state\":\"pending\"}"))

            shutter.status = RemoteShutterStatus(RemoteShutterState.READY)
            shutter.pendingResult!!.invoke(File(env.photosDir, PHOTO_B))
            val done = open(env.port, "/remote/status?r=${env.guestRemote}&ticket=$ticket").bodyText()
            assertTrue(done, done.contains("\"state\":\"done\""))
            assertTrue(done, done.contains("/share/$PHOTO_B?t=${env.t(PHOTO_B)}"))
            assertTrue(done, done.contains("/thumb/$PHOTO_B?t=${env.t(PHOTO_B)}"))

            val stranger = open(env.port, "/remote/status?r=${env.guestRemote}&ticket=guessed").bodyText()
            assertFalse("no result without the right ticket", stranger.contains("result"))
            val noTicket = open(env.port, "/remote/status?r=${env.guestRemote}").bodyText()
            assertFalse(noTicket.contains(PHOTO_B))
        }
    }

    @Test
    fun remoteTriggerHasAPerAddressCooldown() {
        withServer(remote = RemoteTriggerAccess.EVERYONE) { env ->
            val shutter = FakeShutter()
            env.server.registerRemoteShutter(shutter)
            assertEquals(200, open(env.port, "/remote/trigger?r=${env.guestRemote}", method = "POST").responseCode)
            // While the booth is busy the real state wins (409), not the cooldown.
            assertEquals(409, open(env.port, "/remote/trigger?r=${env.guestRemote}", method = "POST").responseCode)
            shutter.status = RemoteShutterStatus(RemoteShutterState.READY)
            val cooling = open(env.port, "/remote/trigger?r=${env.remote}", method = "POST")
            assertEquals("same address, other token: still cooling down", 429, cooling.responseCode)
            assertTrue(cooling.bodyText().contains("\"error\":\"cooldown\""))
            assertTrue((cooling.getHeaderField("Retry-After")?.toIntOrNull() ?: 0) in 1..10)
            assertEquals(1, shutter.triggers.get())
            env.server.remoteTriggerCooldownMs = 0
            assertEquals(200, open(env.port, "/remote/trigger?r=${env.guestRemote}", method = "POST").responseCode)
            assertEquals(2, shutter.triggers.get())
        }
    }

    @Test
    fun failedOrCancelledSessionsReportFailedWithoutLinks() {
        withServer(remote = RemoteTriggerAccess.QR_ONLY) { env ->
            val shutter = FakeShutter()
            env.server.registerRemoteShutter(shutter)
            val ticket = Regex("\"ticket\":\"([^\"]+)\"")
                .find(open(env.port, "/remote/trigger?r=${env.remote}", method = "POST").bodyText())!!.groupValues[1]
            shutter.pendingResult!!.invoke(null)
            val body = open(env.port, "/remote/status?r=${env.remote}&ticket=$ticket").bodyText()
            assertTrue(body, body.contains("\"result\":{\"state\":\"failed\"}"))
        }
    }

    @Test
    fun renewingTheRemoteLinkRevokesOnlyTheOperatorRemoteToken() {
        withServer(remote = RemoteTriggerAccess.EVERYONE) { env ->
            val old = env.remote
            val guestRemote = env.guestRemote
            val photo = env.t(PHOTO_A)
            env.server.rotateRemoteToken()
            assertNotEquals(old, env.remote)
            env.server.getRemoteTriggerUrl()?.let { assertTrue(it.endsWith("/remote?r=${env.remote}")) }
            assertEquals(401, open(env.port, "/remote?r=$old").responseCode)
            assertEquals(200, open(env.port, "/remote?r=${env.remote}").responseCode)
            assertEquals(200, open(env.port, "/remote?r=$guestRemote").responseCode)
            assertEquals(200, open(env.port, "/share/$PHOTO_A?t=$photo").responseCode)
        }
    }

    // endregion

    @Test
    fun registerCallbacksRebindsSingletonServerCallbacks() {
        val tempDir = Files.createTempDirectory("optibooth_cb_test").toFile()
        try {
            val photosDir = File(tempDir, "photos").apply { mkdirs() }
            val server = LocalPhotoServer(photosDir = { photosDir }, overlayRenderer = FakeOverlayStore(), port = 0)
            var seen: String? = null
            server.registerCallbacks(onFramesUpdated = { seen = it ?: "<null>" }, getActiveFrameId = { "frame-A" })
            server.registerCallbacks(onFramesUpdated = { seen = "second-$it" }, getActiveFrameId = { "frame-B" })
            assertNull(seen)
            server.stop() // never started: must be a no-op
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun interfacePriorityPrefersHotspotOverWifiAndEthernet() {
        val tempDir = Files.createTempDirectory("optibooth_prio_test").toFile()
        try {
            val server = LocalPhotoServer(
                photosDir = { tempDir },
                overlayRenderer = FakeOverlayStore(),
                onFramesUpdated = {},
                getActiveFrameId = { "none" },
                port = 0
            )
            assertEquals(1, server.interfacePriority("ap0"))
            assertEquals(1, server.interfacePriority("swlan0"))
            assertEquals(1, server.interfacePriority("softap0"))
            assertEquals(1, server.interfacePriority("wlan1"))
            assertEquals(2, server.interfacePriority("wlan0"))
            assertEquals(3, server.interfacePriority("rndis0"))
            assertEquals(3, server.interfacePriority("eth0"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // region photo wall

    @Test
    fun wallIsOffByDefaultAndNeedsItsOwnToken() {
        withServer { env ->
            assertEquals(401, open(env.port, "/wall").responseCode)
            assertEquals(401, open(env.port, "/wall?w=${env.guest}").responseCode)
            assertEquals(403, open(env.port, "/wall?w=${env.wall}").responseCode)
            assertNull(env.server.getWallUrl())
        }
        withServer(photoWall = true) { env ->
            assertEquals(401, open(env.port, "/wall?w=${env.t(PHOTO_A)}").responseCode)
            assertEquals(401, open(env.port, "/wall/feed?w=${env.admin}").responseCode)
            val conn = open(env.port, "/wall?w=${env.wall}")
            assertEquals(200, conn.responseCode)
            val html = conn.bodyText()
            assertTrue(html.contains("/wall/events?w=${env.wall}"))
            assertTrue("initial photos embedded", html.contains("/photo/$PHOTO_A?t=${env.t(PHOTO_A)}"))
            assertFalse(html.contains(env.admin))
        }
    }

    @Test
    fun wallNeedsPhotoShareAndIsNotLinkedFromSharePages() {
        withServer(photoShare = false, photoWall = true, remote = RemoteTriggerAccess.QR_ONLY) { env ->
            assertEquals(403, open(env.port, "/wall?w=${env.wall}").responseCode)
        }
        withServer(photoWall = true, guestGallery = true) { env ->
            val html = open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()
            assertFalse(html.contains("/wall"))
            assertFalse(html.contains(env.wall))
        }
    }

    @Test
    fun wallFeedListsNewestFirstAndRenewRevokesOnlyTheWall() {
        withServer(photoWall = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            File(env.photosDir, PHOTO_A).setLastModified(1_000_000L)
            File(env.photosDir, PHOTO_B).setLastModified(2_000_000L)
            val old = env.wall
            val feed = open(env.port, "/wall/feed?w=$old").bodyText()
            assertTrue(feed.indexOf(PHOTO_B) in 0 until feed.indexOf(PHOTO_A))

            env.server.rotateWallToken()
            assertNotEquals(old, env.wall)
            assertEquals(401, open(env.port, "/wall/feed?w=$old").responseCode)
            assertEquals(200, open(env.port, "/wall/feed?w=${env.wall}").responseCode)
            assertEquals(200, open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").responseCode)
        }
    }

    @Test
    fun wallEventsStreamTheFeedAndPushNewPhotos() {
        withServer(photoWall = true) { env ->
            val conn = open(env.port, "/wall/events?w=${env.wall}")
            conn.readTimeout = 6000
            assertEquals(200, conn.responseCode)
            assertTrue(conn.contentType.orEmpty().startsWith("text/event-stream"))
            val reader = conn.inputStream.bufferedReader()
            fun nextData(): String {
                while (true) {
                    val line = reader.readLine() ?: error("stream ended")
                    if (line.startsWith("data: ")) return line.removePrefix("data: ")
                }
            }
            val first = nextData()
            assertTrue(first.contains(PHOTO_A))
            File(env.photosDir, PHOTO_B).writeBytes(jpegStub)
            val second = nextData()
            assertTrue(second.contains(PHOTO_B))
            conn.disconnect()
        }
    }

    @Test
    fun sharePageOffersNativeIosSaveWithoutSecureContext() {
        withServer { env ->
            val html = withAssets(env.port, open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText())
            assertTrue(html.contains("id=\"saveSheet\""))
            assertTrue(html.contains("-webkit-touch-callout:default"))
            assertTrue(html.contains("Save to Photos"))
        }
    }

    @Test
    fun wallStreamsAreLimitedPerAddress() {
        withServer(photoWall = true) { env ->
            val open = (1..3).map {
                open(env.port, "/wall/events?w=${env.wall}").also { c -> assertEquals(200, c.responseCode) }
            }
            val third = open(env.port, "/wall/events?w=${env.wall}")
            assertEquals(429, third.responseCode)
            open.forEach { it.disconnect() }
        }
    }

    @Test
    fun feedsAnswer304WhileUnchanged() {
        withServer(guestGallery = true, photoWall = true) { env ->
            for (path in listOf("/gallery/feed?g=${env.guest}", "/wall/feed?w=${env.wall}")) {
                val first = open(env.port, path)
                assertEquals(200, first.responseCode)
                val etag = first.getHeaderField("ETag")
                assertNotNull("$path: ETag", etag)
                val again = open(env.port, path, headers = mapOf("If-None-Match" to etag))
                assertEquals("$path unchanged", 304, again.responseCode)
                assertEquals(0, again.bodyBytes().size)
                File(env.photosDir, "IMG_20261212_09${path.length}.jpg").writeBytes(jpegStub)
                val changed = open(env.port, path, headers = mapOf("If-None-Match" to etag))
                assertEquals("$path changed", 200, changed.responseCode)
                assertNotEquals(etag, changed.getHeaderField("ETag"))
            }
        }
    }

    @Test
    fun guestGalleryIsCappedToTheNewestPhotos() {
        withServer(guestGallery = true, files = listOf(PHOTO_A, PHOTO_B)) { env ->
            File(env.photosDir, PHOTO_A).setLastModified(1_000_000L)
            File(env.photosDir, PHOTO_B).setLastModified(2_000_000L)
            env.server.guestGalleryLimit = 1
            val html = open(env.port, "/gallery?g=${env.guest}").bodyText()
            assertTrue(html.contains(PHOTO_B))
            assertFalse(html.contains(PHOTO_A))
            val feed = open(env.port, "/gallery/feed?g=${env.guest}").bodyText()
            assertTrue(feed.contains(PHOTO_B))
            assertFalse(feed.contains(PHOTO_A))
        }
    }

    @Test
    fun wallSignatureChangesWithPhotoSet() {
        val dir = Files.createTempDirectory("wall_sig").toFile()
        try {
            val a = File(dir, PHOTO_A).apply { writeBytes(jpegStub); setLastModified(1_000_000L) }
            val s1 = LocalPhotoServer.wallSignature(listOf(a))
            assertEquals(s1, LocalPhotoServer.wallSignature(listOf(a)))
            a.setLastModified(3_000_000L)
            assertNotEquals(s1, LocalPhotoServer.wallSignature(listOf(a)))
            val b = File(dir, PHOTO_B).apply { writeBytes(jpegStub) }
            assertNotEquals(LocalPhotoServer.wallSignature(listOf(a)), LocalPhotoServer.wallSignature(listOf(b, a)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun boomerangClipsGetAVideoPageAndByteRanges() {
        val clip = "BOOM_20261220_0001.mp4"
        withServer(files = listOf(PHOTO_A, clip)) { env ->
            File(env.photosDir, clip).writeBytes(ByteArray(4096) { it.toByte() })
            val t = env.t(clip)
            val html = open(env.port, "/share/$clip?t=$t").bodyText()
            assertTrue(html.contains("<video id=\"previewVideo\""))
            assertTrue(html.contains("playsinline"))
            assertTrue(html.contains("Your boomerang is ready"))
            assertFalse("no image viewer for clips", html.contains("id=\"openViewer\""))

            val full = open(env.port, "/photo/$clip?t=$t")
            assertEquals(200, full.responseCode)
            assertTrue(full.contentType.orEmpty().startsWith("video/mp4"))
            val ranged = open(env.port, "/photo/$clip?t=$t", headers = mapOf("Range" to "bytes=0-99"))
            assertEquals(206, ranged.responseCode)
            assertEquals(100, ranged.bodyBytes().size)
        }
    }

    // endregion

    // region static assets + CSP

    @Test
    fun everyPageIsAThinShellWhoseStaticAssetsResolve() {
        val clip = "BOOM_20261220_0001.mp4"
        withServer(
            frameUpload = true, galleryIndex = true, guestGallery = true, photoWall = true,
            remote = RemoteTriggerAccess.EVERYONE, files = listOf(PHOTO_A, clip)
        ) { env ->
            val pages = mapOf(
                "share" to "/share/$PHOTO_A?t=${env.t(PHOTO_A)}",
                "share clip" to "/share/$clip?t=${env.t(clip)}",
                "guest gallery" to "/gallery?g=${env.guest}",
                "operator gallery" to "/?token=${env.admin}",
                "wall" to "/wall?w=${env.wall}",
                "remote" to "/remote?r=${env.remote}",
                "frames" to "/frames?token=${env.frames}",
                "error page" to "/share/$PHOTO_A?t=expired"
            )
            val seen = mutableSetOf<String>()
            for ((label, path) in pages) {
                val conn = open(env.port, path)
                val html = conn.bodyText()
                assertTrue("$label: html", conn.contentType.orEmpty().startsWith("text/html"))
                val csp = conn.getHeaderField("Content-Security-Policy").orEmpty()
                assertFalse("$label: CSP must not allow inline script: $csp", csp.substringAfter("script-src").substringBefore(';').contains("unsafe"))
                assertFalse("$label: inline <script> without src", Regex("<script(?![^>]*\\bsrc=)[^>]*>").containsMatchIn(html))
                assertFalse("$label: inline event handler", Regex("\\son[a-z]+\\s*=", RegexOption.IGNORE_CASE).containsMatchIn(html))
                val refs = staticRefs(html)
                assertTrue("$label: base.css", refs.any { it.endsWith("/base.css") })
                assertTrue("$label: runtime.js", refs.any { it.endsWith("/runtime.js") })
                for (ref in refs) {
                    val asset = open(env.port, ref)
                    assertEquals("$label: $ref", 200, asset.responseCode)
                    val type = asset.contentType.orEmpty()
                    val expected = when (ref.substringAfterLast('.')) { "css" -> "text/css"; "png" -> "image/png"; else -> "text/javascript" }
                    assertTrue("$label: $ref has $type", type.startsWith(expected))
                    assertTrue(asset.getHeaderField("Cache-Control").orEmpty().contains("immutable"))
                    assertTrue("$label: $ref is empty", asset.bodyBytes().isNotEmpty())
                    seen += ref.substringAfterLast('/')
                }
            }
            val manifest = open(env.port, "/manifest.webmanifest").bodyText()
            for (icon in Regex("\"src\":\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }) {
                assertEquals("manifest: $icon", 200, open(env.port, icon).responseCode)
                seen += icon.substringAfterLast('/')
            }
            assertEquals("every shipped asset is used by some page", WebAssets.NAMES, seen)
        }
    }

    @Test
    fun staticAssetsNeedTheCurrentHashAndAKnownName() {
        withServer { env ->
            val ref = staticRefs(open(env.port, "/share/$PHOTO_A?t=${env.t(PHOTO_A)}").bodyText()).first()
            assertEquals(200, open(env.port, ref).responseCode)
            val name = ref.substringAfterLast('/')
            assertEquals(404, open(env.port, "/static/0000000000/$name").responseCode)
            val hash = ref.removePrefix("/static/").substringBefore('/')
            assertEquals(404, open(env.port, "/static/$hash/..%2F..%2FAndroidManifest.xml").responseCode)
            assertEquals(404, open(env.port, "/static/$hash/secret.js").responseCode)
        }
    }

    @Test
    fun assetScriptsNeverInterpolateKotlin() {
        for (name in WebAssets.NAMES.filterNot { it.endsWith(".png") }) {
            val text = File(WEB_ASSETS_DIR, name).readText()
            assertFalse("$name contains a Kotlin template", text.contains("\${"))
            assertFalse("$name contains a placeholder", Regex("@[A-Z_]+@").containsMatchIn(text))
        }
    }

    // endregion

    companion object {
        /** Gradle runs unit tests in the module dir. */
        private val WEB_ASSETS_DIR = File("src/main/assets/web")
        private const val PHOTO_A = "IMG_20261212_0001.jpg"
        private const val PHOTO_B = "IMG_20261212_0002.jpg"

        /** Minimal PNG: signature + IHDR declaring [w]x[h]; enough for header checks (not decodable). */
        fun png(w: Int, h: Int): ByteArray {
            val b = ByteArray(33)
            val sig = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            sig.forEachIndexed { i, v -> b[i] = v.toByte() }
            b[11] = 13 // IHDR length
            "IHDR".forEachIndexed { i, c -> b[12 + i] = c.code.toByte() }
            for (i in 0..3) {
                b[16 + i] = (w ushr (24 - 8 * i)).toByte()
                b[20 + i] = (h ushr (24 - 8 * i)).toByte()
            }
            b[24] = 8; b[25] = 6 // bit depth, RGBA
            return b
        }
    }
}
