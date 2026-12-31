package de.optibooth.share

import java.io.IOException
import kotlinx.coroutines.CancellationException
import de.optibooth.core.LogTags
import android.graphics.Bitmap
import de.optibooth.core.Log
import de.optibooth.render.frame.FrameOverlayStore
import de.optibooth.render.OverlayRenderer
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.storage.ShareThumbnails
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.delay
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private typealias ServerEngine = EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>

/**
 * Embedded LAN share server.
 *
 * Access model:
 * - Guests get a per-photo capability link (`/share/{name}?t=…`); the token is an HMAC of the file
 *   name and only unlocks that one photo (`/share`, `/photo`, `/thumb`).
 * - Only if [guestGalleryEnabled]: share pages additionally link the read-only guest gallery
 *   (`/gallery?g=…`), which hands out per-photo links for every photo. Off by default.
 *   Its JSON feed (`/gallery/feed?g=…`, same gate) lets open galleries show new photos live.
 * - Remote shutter (`/remote?r=…`, see [remoteTriggerAccess]): the operator QR carries a revocable
 *   remote token; only with [RemoteTriggerAccess.EVERYONE] share pages also link a guest remote
 *   token. Results go back only to the phone that triggered (ticket, see [RemoteTickets]).
 * - Photo wall (`/wall?w=…`, only if [photoWallEnabled]): read-only fullscreen slideshow for a
 *   TV/laptop browser; operator QR only, revocable via [rotateWallToken]. New photos are pushed
 *   over Server-Sent Events (`/wall/events`), with `/wall/feed` as polling fallback.
 * - The operator gets a frames link (`/frames?token=…`, revocable via [rotateFramesToken]) and –
 *   if [galleryIndexEnabled] – an admin link to the gallery index at `/`. The token stays in the
 *   address bar, so the operator can pass the page on to a second device, and the page repeats it
 *   in its own requests. No cookies: phones that drop them could not use the page. Neither link
 *   is ever handed to guests.
 * - With [openAccess] no page asks for a token (operator's choice for trusted networks). The
 *   feature switches and the subnet check still apply, and so does [isDirectLanRequest].
 * - Links survive an app restart ([ShareKeyStore]); [revokeAllLinks] ends all of them.
 * - Guest-gallery and guest-remote links die when the feature is switched off (token generation).
 * - Only peers in the subnet of the interface a request arrived on are served (see [LanAccessPolicy]);
 *   cellular/VPN interfaces never, loopback only from loopback (tests).
 * - Markup lives in [WebPages] / [WebUi], CSS/JS in `assets/web/` ([WebAssets], `/static/<hash>/…`);
 *   this class only authorizes and builds capability URLs.
 */
class LocalPhotoServer(
    /** Asked every time: the photos can move while the server runs. */
    private val photosDir: () -> File,
    private val overlayRenderer: FrameOverlayStore,
    private val port: Int = 8080,
    thumbCacheDir: File? = null,
    /** CSS/JS of the pages; production passes the APK's AssetManager (see AppModule). */
    private val webAssets: WebAssets = WebAssets.fromClassLoader(),
    /** Null: links only live as long as this instance (tests). */
    keyStore: ShareKeyStore? = null,
    /** App string by resource id in a guest's language (see [GuestLabels]). */
    private val guestLabel: (id: Int, lang: String) -> String = { id, _ -> "#$id" },
    /** Null: the booth is only reachable by address (tests). */
    private val boothName: LocalNameResponder? = null,
    /** Single shots without frame or collage (`src_*.jpg`); null: the galleries do not offer them. */
    private val singlesDir: (() -> File)? = null,
    /** Whether the guest gallery lists a single shot: those of a deleted collage are only in the booth. A link to one works. */
    private val isSingleListed: (name: String) -> Boolean = { true },
    /** Remembers which photos belong to a link for several; null: only as long as this instance (tests). */
    photoSetsFile: File? = null
) {
    constructor(
        photosDir: () -> File,
        overlayRenderer: FrameOverlayStore,
        onFramesUpdated: suspend (activateFrameId: String?) -> Unit,
        getActiveFrameId: () -> String,
        port: Int = 8080,
        webAssets: WebAssets = WebAssets.fromClassLoader()
    ) : this(photosDir, overlayRenderer, port, webAssets = webAssets) {
        registerCallbacks(onFramesUpdated, getActiveFrameId)
    }

    private val photoSets = PhotoSets(photoSetsFile)

    /** Guards start/stop/configure. Plain monitor (no suspension inside) → callable from non-suspend [stop]. */
    private val lifecycleLock = Any()
    private val running = AtomicBoolean(false)
    private var server: ServerEngine? = null
    @Volatile
    private var boundPort: Int = port

    /** Lazy: reads a file, first used in [configure] (off the main thread). */
    private val tokens: ShareTokens by lazy { ShareTokens(keyStore) }

    @Volatile
    private var onFramesUpdated: suspend (activateFrameId: String?) -> Unit = {}

    @Volatile
    private var getActiveFrameId: () -> String = { "none" }

    @Volatile
    private var remoteShutter: RemoteShutter? = null

    private val remoteTickets = RemoteTickets()

    /** Same-subnet gate for every request; swappable so tests can fake interfaces. */
    @Volatile
    internal var lanPolicy: LanAccessPolicy = LanAccessPolicy()

    /** Peer and local address of a request → may it be served? Tests only ever connect from loopback. */
    @Volatile
    internal var isPeerAllowed: (String?, String?) -> Boolean = { remote, local -> lanPolicy.isAllowed(remote, local) }

    /** Encodes a JPEG thumbnail; swappable for tests (android.graphics is stubbed on the JVM). */
    @Volatile
    internal var thumbEncoder: (File) -> ByteArray? = ::encodeThumbJpeg

    private val thumbCache = ThumbnailCache(
        cacheDir = thumbCacheDir ?: ShareThumbnails.dirFor(photosDir()),
        encoder = { thumbEncoder(it) },
        maxConcurrentDecodes = MAX_CONCURRENT_THUMB_DECODES
    )

    @Volatile
    internal var viewEncoder: (File) -> ByteArray? = ::encodeViewJpeg

    /** For looking and zooming on a phone; next to the thumbnails, so deleting a photo removes it as well. */
    private val viewCache = ThumbnailCache(
        cacheDir = thumbCacheDir ?: ShareThumbnails.dirFor(photosDir()),
        encoder = { viewEncoder(it) },
        maxConcurrentDecodes = 1,
        suffix = ".view.jpg"
    )

    fun registerCallbacks(
        onFramesUpdated: suspend (activateFrameId: String?) -> Unit,
        getActiveFrameId: () -> String
    ) {
        this.onFramesUpdated = onFramesUpdated
        this.getActiveFrameId = getActiveFrameId
    }

    fun registerRemoteShutter(shutter: RemoteShutter?) {
        remoteShutter = shutter
    }

    fun onPhotoOpened(listener: (fileName: String) -> Unit) {
        photoOpened = listener
    }

    @Volatile
    private var photoOpened: (fileName: String) -> Unit = {}

    fun listeningPort(): Int = boundPort
    internal fun currentAdminToken(): String = tokens.adminToken
    internal fun currentFramesToken(): String = tokens.framesToken
    internal fun currentGuestGalleryToken(): String = tokens.guestGalleryToken
    internal fun currentRemoteToken(): String = tokens.remoteToken
    internal fun currentGuestRemoteToken(): String = tokens.guestRemoteToken
    internal fun currentWallToken(): String = tokens.wallToken
    internal fun photoTokenFor(fileName: String): String = tokens.photoToken(File(fileName).name)
    internal fun thumbCacheFileFor(photo: File): File = thumbCache.cacheFileFor(photo)

    @Volatile
    var photoShareEnabled: Boolean = true
        private set

    @Volatile
    var frameUploadEnabled: Boolean = false
        private set

    /** Every enabled page without a token for the whole subnet. Off by default. */
    @Volatile
    var openAccess: Boolean = false
        private set

    /** Operator gallery at `/` (admin token required). Off by default: guests must never see other guests' photos. */
    @Volatile
    var galleryIndexEnabled: Boolean = false
        private set

    /** Guest gallery at `/gallery`, linked from every share page. Off by default (privacy). */
    @Volatile
    var guestGalleryEnabled: Boolean = false
        private set

    /** Web remote shutter at `/remote`. Off by default. */
    @Volatile
    var remoteTriggerAccess: RemoteTriggerAccess = RemoteTriggerAccess.OFF
        private set

    /** Photo wall at `/wall`. Off by default; needs photo sharing (it reuses the photo routes). */
    @Volatile
    var photoWallEnabled: Boolean = false
        private set

    private val openWallStreams = AtomicInteger(0)
    private val wallStreamsPerAddress = ConcurrentHashMap<String, Int>()

    /** Phones that found the booth by its name since the start, for the log only. */
    private val phonesUsingName: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Last accepted remote trigger per peer address (elapsed ms). */
    private val lastRemoteTrigger = ConcurrentHashMap<String, Long>()

    /** Per-address pause between two remote triggers, so one phone cannot monopolize the booth. */
    @Volatile
    internal var remoteTriggerCooldownMs: Long = REMOTE_TRIGGER_COOLDOWN_MS

    /** Newest photos on the guest gallery page and in its feed. */
    @Volatile
    internal var guestGalleryLimit: Int = GUEST_GALLERY_LIMIT

    suspend fun configure(
        photoShare: Boolean,
        frameUpload: Boolean,
        galleryIndex: Boolean = false,
        guestGallery: Boolean = false,
        remoteTrigger: RemoteTriggerAccess = RemoteTriggerAccess.OFF,
        photoWall: Boolean = false,
        open: Boolean = false
    ) {
        val started = synchronized(lifecycleLock) {
            // Switching a guest feature off revokes its links for good (re-enabling issues new ones).
            if (guestGalleryEnabled && !guestGallery) tokens.rotateGuestGalleryToken()
            if (remoteTriggerAccess == RemoteTriggerAccess.EVERYONE && remoteTrigger != RemoteTriggerAccess.EVERYONE) {
                tokens.rotateGuestRemoteToken()
            }
            photoShareEnabled = photoShare
            frameUploadEnabled = frameUpload
            openAccess = open
            galleryIndexEnabled = galleryIndex
            guestGalleryEnabled = guestGallery
            remoteTriggerAccess = remoteTrigger
            photoWallEnabled = photoWall
            if (photoShare || frameUpload || remoteTrigger != RemoteTriggerAccess.OFF) {
                startEngineLocked()
            } else {
                stopLocked()
                null
            }
        }
        started?.let { publishStarted(it) }
    }

    suspend fun start() {
        val started = synchronized(lifecycleLock) { startEngineLocked() }
        started?.let { publishStarted(it) }
    }

    /** Phase 1 (under the monitor, non-suspending): bind a new engine unless one exists. */
    private fun startEngineLocked(): ServerEngine? {
        if (server != null) return null
        val engine = startEngineWithFallback(port)
        server = engine
        return engine
    }

    /** Phase 2 (outside the monitor): resolve the bound port, then mark running if not stopped meanwhile. */
    private suspend fun publishStarted(engine: ServerEngine) {
        val resolved = runCatching { engine.engine.resolvedConnectors().first().port }.getOrDefault(port)
        synchronized(lifecycleLock) {
            if (server !== engine) return
            boundPort = resolved
            running.set(true)
        }
        boothName?.start()
        Log.i(
            LogTags.APP,
            "KTOR_HTTP_SERVER_STARTED port=$resolved ip=${getLocalIpAddress()} candidates=${getCandidateIpAddresses()}"
        )
    }

    private fun startEngineWithFallback(preferredPort: Int): ServerEngine {
        return try {
            createServerEngine(preferredPort).start(wait = false)
        } catch (e: Exception) {
            if (preferredPort != 0) {
                Log.w(LogTags.APP, "KTOR_BIND_FAILED port=$preferredPort, retrying ephemeral port: ${e.message}")
                createServerEngine(0).start(wait = false)
            } else {
                throw e
            }
        }
    }

    private fun createServerEngine(bindPort: Int): ServerEngine =
        embeddedServer(CIO, port = bindPort) {
            // Byte ranges: iOS Safari only plays <video> from servers that honor Range requests.
            install(PartialContent)
            // Ktor's own log goes nowhere here. Only the first part of the path: links contain tokens and names.
            intercept(ApplicationCallPipeline.Setup) {
                try {
                    proceed()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    throw e // the phone went away
                } catch (e: Throwable) {
                    Log.e(LogTags.APP, "HTTP_FAILED /${call.request.path().split('/').getOrNull(1).orEmpty()}", e)
                    throw e
                }
            }
            intercept(ApplicationCallPipeline.Plugins) {
                applySecurityHeaders(call, call.request.path())
                // Raw socket addresses only: X-Forwarded-For & co. are deliberately ignored.
                if (!isPeerAllowed(call.request.local.remoteAddress, call.request.local.localAddress)) {
                    respondWrongNetwork(call)
                    finish()
                }
            }
            routing {
                get("${WebAssets.PREFIX}{hash}/{name}") {
                    val asset = webAssets.get(call.parameters["name"].orEmpty())
                    if (asset == null || asset.hash != call.parameters["hash"]) {
                        call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
                        return@get
                    }
                    call.response.header(HttpHeaders.CacheControl, WebAssets.CACHE_CONTROL)
                    call.respondBytes(asset.bytes, asset.contentType)
                }
                get("/favicon.ico") { respondIcon(call, "icon-48.png") }
                get("/apple-touch-icon.png") { respondIcon(call, "icon-180.png") }
                get("/apple-touch-icon-precomposed.png") { respondIcon(call, "icon-180.png") }
                get(WebUi.MANIFEST_PATH) { call.respondText(WebUi.manifest(webAssets), ContentType("application", "manifest+json")) }
                get(HELLO_PATH) {
                    // Read by a page of this booth under its address, to see whether the phone finds the name too.
                    call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    if (phonesUsingName.size < MAX_TRACKED_PEERS && phonesUsingName.add(peerKey(call))) {
                        Log.i(LogTags.APP, "BOOTH_NAME_FOUND phones=${phonesUsingName.size}")
                    }
                    call.respondText(tokens.boothId)
                }
                get("/frames") {
                    if (!frameUploadEnabled) {
                        respondErrorPage(call, PageError.FRAMES_OFF)
                        return@get
                    }
                    if (!requireFrameAccess(call, html = true)) return@get
                    respondHtml(call, buildFramesPageHtml(textsFor(call)))
                }
                get("/frames/list") {
                    if (!frameUploadEnabled) {
                        respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
                        return@get
                    }
                    if (!requireFrameAccess(call)) return@get
                    respondJson(call, buildFramesListJson())
                }
                post("/frames/upload") {
                    if (!frameUploadEnabled) {
                        respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
                        return@post
                    }
                    if (!requireFrameAccess(call)) return@post
                    handleFrameUpload(call)
                }
                get("/frames/preview/{id...}") {
                    if (!frameUploadEnabled) {
                        call.respondText("Forbidden", ContentType.Text.Plain, HttpStatusCode.Forbidden)
                        return@get
                    }
                    if (!requireFrameAccess(call)) return@get
                    val decoded = safeUrlDecode(rawPathAfter(call, FRAME_PREVIEW_PREFIX))
                    if (decoded == null) {
                        call.respondText("Bad Request", ContentType.Text.Plain, HttpStatusCode.BadRequest)
                        return@get
                    }
                    val id = File(decoded).name
                    val file = overlayRenderer.listFrames().firstOrNull { it.id == id }?.file
                    if (file != null && file.exists()) {
                        call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Inline.toString())
                        call.response.header(HttpHeaders.CacheControl, "no-store")
                        call.respondFile(file)
                    } else {
                        val design = overlayRenderer.designPreview(id)
                        if (design != null) {
                            call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                            call.respondBytes(design, ContentType.Image.PNG)
                        } else {
                            call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
                        }
                    }
                }
                post("/frames/select/{id...}") {
                    if (!frameUploadEnabled) {
                        respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
                        return@post
                    }
                    if (!requireFrameAccess(call)) return@post
                    val id = safeUrlDecode(rawPathAfter(call, "/frames/select/"))
                    if (id == null) {
                        respondJson(call, """{"ok":false}""", HttpStatusCode.BadRequest)
                        return@post
                    }
                    if (overlayRenderer.listFrames().any { it.id == id }) {
                        onFramesUpdated(id)
                        respondJson(call, """{"ok":true}""")
                    } else {
                        respondJson(call, """{"ok":false}""", HttpStatusCode.NotFound)
                    }
                }
                post("/frames/delete/{id...}") {
                    if (!frameUploadEnabled) {
                        respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
                        return@post
                    }
                    if (!requireFrameAccess(call)) return@post
                    val decoded = safeUrlDecode(rawPathAfter(call, "/frames/delete/"))
                    if (decoded == null) {
                        respondJson(call, """{"ok":false}""", HttpStatusCode.BadRequest)
                        return@post
                    }
                    val id = File(decoded).name
                    if (id.startsWith("custom_")) {
                        overlayRenderer.deleteCustomOverlay(id)
                        val fallback = if (getActiveFrameId() == id) "none" else null
                        onFramesUpdated(fallback)
                        respondJson(call, """{"ok":true}""")
                    } else {
                        respondJson(call, """{"ok":false}""", HttpStatusCode.BadRequest)
                    }
                }
                get("/thumb/{name...}") {
                    val file = authorizedPhoto(call, "/thumb/") ?: return@get
                    val cached = thumbCache.getOrCreate(file)
                    call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                    call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Inline.toString())
                    // Fallback to the original only when no thumbnail can be produced (e.g. undecodable file).
                    call.respondFile(cached ?: file)
                }
                get(VIEW_PREFIX + "{name...}") {
                    val file = authorizedPhoto(call, VIEW_PREFIX) ?: return@get
                    val view = if (de.optibooth.io.MediaFiles.isVideoName(file.name)) null else viewCache.getOrCreate(file)
                    call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                    call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Inline.withParameter(ContentDisposition.Parameters.FileName, downloadName(file)).toString())
                    // The original if it is small enough already, or cannot be decoded.
                    call.respondFile(view ?: file)
                }
                get("/share/{name...}") {
                    val file = authorizedPhoto(call, "/share/", html = true) ?: return@get
                    respondHtml(call, buildSharePageHtml(textsFor(call), file, call.request.local.localAddress, nameOffer(call)))
                    photoOpened(file.name)
                }
                get(SET_PATH) {
                    val id = call.request.queryParameters[SET_ID_PARAM].orEmpty()
                    val photos = authorizedSet(call, id) ?: return@get
                    respondHtml(call, buildPhotoSetHtml(textsFor(call), photos, nameOffer(call)))
                }
                get("/gallery") {
                    if (!authorizeGuestGallery(call, json = false)) return@get
                    respondHtml(call, buildGuestGalleryHtml(textsFor(call), nameOffer(call), wantsSingles(call)))
                }
                get("/gallery/feed") {
                    if (!authorizeGuestGallery(call, json = true)) return@get
                    respondFeed(call, galleryPhotos(wantsSingles(call)))
                }
                get("/wall") {
                    if (!authorizeWall(call, json = false)) return@get
                    respondHtml(call, buildWallHtml(textsFor(call)))
                }
                get("/wall/feed") {
                    if (!authorizeWall(call, json = true)) return@get
                    respondFeed(call, listPhotosNewestFirst().take(WALL_LIMIT))
                }
                get("/wall/events") {
                    if (!authorizeWall(call, json = true)) return@get
                    streamWallEvents(call)
                }
                get("/remote") {
                    if (!authorizeRemote(call, json = false)) return@get
                    val token = call.request.queryParameters[REMOTE_TOKEN_PARAM].orEmpty()
                    respondHtml(call, WebPages.remote(webAssets, textsFor(call), REMOTE_TOKEN_PARAM, token, guestGalleryHref(), isRemoteOperator(call), nameOffer(call)))
                }
                get("/remote/status") {
                    if (!authorizeRemote(call, json = true)) return@get
                    respondJson(call, Json.encodeToString(buildRemoteStatus(call.request.queryParameters["ticket"], isRemoteOperator(call))))
                }
                post("/remote/trigger") {
                    if (!authorizeRemote(call, json = true)) return@post
                    val shutter = remoteShutter
                    if (shutter == null) {
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false, error = RemoteShutterState.NO_CAMERA.wire)), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val peer = peerKey(call)
                    val cooldownLeft = remoteCooldownLeftMs(peer)
                    if (cooldownLeft > 0 && shutter.status().state == RemoteShutterState.READY) {
                        call.response.header(HttpHeaders.RetryAfter, ((cooldownLeft + 999) / 1000).toString())
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false, error = "cooldown")), HttpStatusCode.TooManyRequests)
                        return@post
                    }
                    val ticket = remoteTickets.open()
                    val started = runCatching { shutter.trigger { file -> remoteTickets.complete(ticket, file) } }
                        .onFailure { Log.w(LogTags.APP, "REMOTE_TRIGGER_FAILED", it) }
                        .getOrDefault(false)
                    if (started) {
                        lastRemoteTrigger[peer] = elapsedMs()
                        if (lastRemoteTrigger.size > MAX_TRACKED_PEERS) pruneRemoteCooldowns()
                        Log.i(LogTags.APP, "REMOTE_TRIGGER_STARTED")
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = true, ticket = ticket)))
                    } else {
                        remoteTickets.discard(ticket)
                        val reason = shutter.status().state.takeIf { it != RemoteShutterState.READY } ?: RemoteShutterState.CAPTURING
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false, error = reason.wire)), HttpStatusCode.Conflict)
                    }
                }
                post("/remote/wake") {
                    if (!authorizeRemote(call, json = true)) return@post
                    val awake = remoteShutter?.wake() == true
                    respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = awake)), if (awake) HttpStatusCode.OK else HttpStatusCode.Conflict)
                }
                get("/remote/style") {
                    if (!authorizeRemote(call, json = true)) return@get
                    respondRemoteStyle(call)
                }
                post("/remote/style") {
                    if (!authorizeRemote(call, json = true)) return@post
                    val kind = RemoteStyleKind.of(call.request.queryParameters["kind"])
                    val id = call.request.queryParameters["id"]
                    if (kind == null || id == null) {
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false)), HttpStatusCode.BadRequest)
                        return@post
                    }
                    if (remoteShutter?.selectStyle(kind, id) == true) {
                        Log.i(LogTags.APP, "REMOTE_STYLE ${kind.wire}")
                        respondRemoteStyle(call)
                    } else {
                        respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false)), HttpStatusCode.Conflict)
                    }
                }
                get("/remote/preview") {
                    if (!authorizeRemote(call, json = true)) return@get
                    val kind = RemoteStyleKind.of(call.request.queryParameters["kind"])
                    val id = call.request.queryParameters["id"]
                    val preview = if (kind != null && id != null) remoteShutter?.stylePreview(kind, id) else null
                    if (preview == null) {
                        call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
                        return@get
                    }
                    call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                    call.respondBytes(preview.bytes, if (preview.isPng) ContentType.Image.PNG else ContentType.Image.JPEG)
                }
                route("/photo/{name...}") {
                    handle {
                        if (call.request.httpMethod != HttpMethod.Get) {
                            call.respondText("Method Not Allowed", ContentType.Text.Plain, HttpStatusCode.MethodNotAllowed)
                            return@handle
                        }
                        val file = authorizedPhoto(call, "/photo/") ?: return@handle
                        val forceDownload = call.request.queryParameters["download"] == "1"
                        val base = if (forceDownload) ContentDisposition.Attachment else ContentDisposition.Inline
                        val disposition = base.withParameter(ContentDisposition.Parameters.FileName, downloadName(file))
                        call.response.header(HttpHeaders.ContentDisposition, disposition.toString())
                        call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                        call.respondFile(file)
                    }
                }
                get("/") {
                    if (!photoShareEnabled && !frameUploadEnabled) {
                        respondErrorPage(call, PageError.SHARE_OFF)
                        return@get
                    }
                    val isAdmin = isOpen(call) || tokens.isValidAdminToken(call.request.queryParameters[ADMIN_TOKEN_PARAM])
                    if (!isAdmin && call.request.queryParameters[ADMIN_TOKEN_PARAM] == null) {
                        // Somebody typed the address shown at the booth.
                        respondUnauthorized(call, html = true, page = PageError.WELCOME)
                        return@get
                    }
                    if (!requireAdmin(call)) return@get
                    if (!galleryIndexEnabled || !photoShareEnabled) {
                        respondErrorPage(call, PageError.WELCOME, HttpStatusCode.NotFound)
                        return@get
                    }
                    respondHtml(call, buildIndexHtml(textsFor(call)))
                }
                get("{...}") {
                    call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
                }
            }
        }

    fun stop() {
        synchronized(lifecycleLock) { stopLocked() }
    }

    private fun stopLocked() {
        val engine = server ?: return
        server = null
        running.set(false)
        boothName?.stop()
        remoteTickets.clear()
        runCatching { engine.stop(gracePeriodMillis = 200, timeoutMillis = 1000) }
        Log.i(LogTags.APP, "KTOR_HTTP_SERVER_STOPPED")
    }

    /** Guest link for exactly one photo. */
    fun getPhotoUrl(fileName: String): String? {
        if (!running.get() || !photoShareEnabled) return null
        val ip = getLocalIpAddress() ?: return null
        val name = File(fileName).name
        return "http://$ip:$boundPort/share/${urlEncodeSegment(name)}?t=${tokens.photoToken(name)}"
    }

    /** One link for several photos; the same photos get the same link again. Writes a file: not on the main thread. */
    fun getPhotoSetUrl(fileNames: List<String>): String? {
        if (!running.get() || !photoShareEnabled || fileNames.isEmpty()) return null
        val ip = getLocalIpAddress() ?: return null
        return "http://$ip:$boundPort${photoSetPath(fileNames)}"
    }

    internal fun photoSetPath(fileNames: List<String>): String {
        val id = photoSets.idFor(fileNames.map { File(it).name })
        return "$SET_PATH?$SET_ID_PARAM=$id&$PHOTO_TOKEN_PARAM=${tokens.photoSetToken(id)}"
    }

    /** Operator link for frame management (frames token unless [openAccess]). Never show this to guests. */
    fun getFrameUploadUrl(): String? {
        if (!running.get() || !frameUploadEnabled) return null
        val ip = getLocalIpAddress() ?: return null
        return "http://$ip:$boundPort/frames${operatorQuery(ADMIN_TOKEN_PARAM, tokens.framesToken)}"
    }

    /** Operator link (admin token) to the gallery of all photos; null unless [galleryIndexEnabled]. */
    fun getGalleryUrl(): String? {
        if (!running.get() || !photoShareEnabled || !galleryIndexEnabled) return null
        val ip = getLocalIpAddress() ?: return null
        return "http://$ip:$boundPort/${operatorQuery(ADMIN_TOKEN_PARAM, tokens.adminToken)}"
    }

    /** Operator link to the web remote (revocable via [rotateRemoteToken]); null while it is off. */
    fun getRemoteTriggerUrl(): String? {
        if (!running.get() || remoteTriggerAccess == RemoteTriggerAccess.OFF) return null
        val ip = getLocalIpAddress() ?: return null
        return "http://$ip:$boundPort/remote${operatorQuery(REMOTE_TOKEN_PARAM, tokens.remoteToken)}"
    }

    /** Operator link to the photo wall; null while the wall (or photo sharing) is off. */
    fun getWallUrl(): String? {
        if (!running.get() || !photoShareEnabled || !photoWallEnabled) return null
        val ip = getLocalIpAddress() ?: return null
        return "http://$ip:$boundPort/wall${operatorQuery(WALL_TOKEN_PARAM, tokens.wallToken)}"
    }

    /**
     * Without access protection operator links are short enough to type. Links on guest pages keep
     * their token: they go on working when the operator switches the protection back on.
     */
    private fun operatorQuery(param: String, token: String): String = if (openAccess) "" else "?$param=$token"

    /** Invalidates every link handed out so far, guests' photo links included. */
    fun revokeAllLinks() {
        tokens.revokeAll()
        photoSets.clear()
    }

    /** Invalidates the frame-management link on every device that has it. */
    fun rotateFramesToken() {
        tokens.rotateFramesToken()
    }

    /** Invalidates the photo-wall link; open walls fall back to the "link expired" page. */
    fun rotateWallToken() {
        tokens.rotateWallToken()
    }

    /** Invalidates the operator remote link (e.g. a phone that should no longer trigger). */
    fun rotateRemoteToken() {
        tokens.rotateRemoteToken()
    }

    fun getLocalIpAddress(): String? = getCandidateIpAddresses().firstOrNull()?.second

    private fun getCandidateIpAddresses(): List<Pair<String, String>> {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
            val candidates = mutableListOf<Triple<Int, String, String>>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback || intf.isPointToPoint) continue
                val name = intf.name.lowercase()
                if (LanInterfaces.isExcluded(name)) continue
                val prio = interfacePriority(name)
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress && !addr.isMulticastAddress) {
                        val host = addr.hostAddress ?: continue
                        val effectivePrio = if (addr.isSiteLocalAddress) prio else prio + 10
                        candidates.add(Triple(effectivePrio, name, host))
                    }
                }
            }
            candidates.sortedBy { it.first }.map { it.second to it.third }
        }.getOrDefault(emptyList())
    }

    internal fun interfacePriority(name: String): Int = when {
        name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") ||
            name.startsWith("sap") || name == "wlan1" || name == "wlan2" -> 1
        name.startsWith("wlan") || name.startsWith("wl") -> 2
        name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("eth") || name.startsWith("en") -> 3
        else -> 4
    }

    // region request helpers

    private fun applySecurityHeaders(call: ApplicationCall, path: String) {
        call.response.header("Referrer-Policy", "no-referrer")
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("X-Frame-Options", "DENY")
        // Frame previews may be SVG: opened directly they must neither run script nor act as our origin.
        val csp = if (path.startsWith(FRAME_PREVIEW_PREFIX)) FRAME_PREVIEW_CSP else CONTENT_SECURITY_POLICY
        val name = boothName?.name
        call.response.header("Content-Security-Policy", if (name == null) csp else "$csp; connect-src 'self' http://$name:$boundPort")
    }

    private suspend fun respondIcon(call: ApplicationCall, name: String) {
        val icon = webAssets.get(name)
        if (icon == null) {
            call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
            return
        }
        call.response.header(HttpHeaders.CacheControl, "public, max-age=86400")
        call.respondBytes(icon.bytes, icon.contentType)
    }

    /**
     * For a page of the tab bar opened by address: the booth's name, which the page changes to once the
     * phone has found it (`runtime.js`). Not for the operator's gallery and frame pages: their links must
     * not go to whoever answers to a name.
     */
    private fun nameOffer(call: ApplicationCall): Map<String, String> {
        val name = boothName?.name ?: return emptyMap()
        val host = call.request.headers[HttpHeaders.Host].orEmpty().substringBeforeLast(':')
        if (LanAccessPolicy.parseIpLiteral(host) == null) return emptyMap()
        return mapOf("name" to "$name:$boundPort", "booth" to tokens.boothId)
    }

    /** "Optibooth_2026-12-24_20-28-30.jpg": still says what it is among a phone's other downloads. */
    private fun downloadName(file: File): String {
        val taken = file.lastModified().takeIf { it > 0 } ?: return file.name
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault()))
        return "Optibooth_$time.${file.extension.lowercase()}"
    }

    private suspend fun respondHtml(call: ApplicationCall, html: String, status: HttpStatusCode = HttpStatusCode.OK) {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.response.header(HttpHeaders.Vary, HttpHeaders.AcceptLanguage)
        call.respondText(html, ContentType.Text.Html, status)
    }

    private suspend fun respondJson(call: ApplicationCall, json: String, status: HttpStatusCode = HttpStatusCode.OK) {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(json, ContentType.Application.Json, status)
    }

    private fun rawPathAfter(call: ApplicationCall, prefix: String): String =
        call.request.uri.substringBefore("?").removePrefix(prefix)

    /**
     * Resolves `{prefix}{name}?t=…` to a photo file if photo sharing is on and the per-photo token
     * matches. Responds with the error itself and returns null otherwise. The token is checked
     * before the file system so unauthenticated callers learn nothing about existing names.
     */
    private suspend fun authorizedPhoto(call: ApplicationCall, prefix: String, html: Boolean = false): File? {
        if (!photoShareEnabled) {
            if (html) respondErrorPage(call, PageError.SHARE_OFF)
            else call.respondText("Photo share disabled", ContentType.Text.Plain, HttpStatusCode.Forbidden)
            return null
        }
        val rawName = safeUrlDecode(rawPathAfter(call, prefix))
        if (rawName == null) {
            call.respondText("Bad Request", ContentType.Text.Plain, HttpStatusCode.BadRequest)
            return null
        }
        val safeName = File(rawName).name
        if (!isOpen(call) && !tokens.isValidPhotoToken(safeName, call.request.queryParameters[PHOTO_TOKEN_PARAM])) {
            respondUnauthorized(call, html)
            return null
        }
        val file = photoFile(safeName)
        if (!file.isFile || !isSupportedPhotoName(safeName)) {
            if (html) respondErrorPage(call, PageError.PHOTO_GONE)
            else call.respondText("Not Found", ContentType.Text.Plain, HttpStatusCode.NotFound)
            return null
        }
        return file
    }

    /** The photos of a set that still exist; answers the request itself and returns null if the link opens nothing. */
    private suspend fun authorizedSet(call: ApplicationCall, id: String): List<File>? {
        if (!photoShareEnabled) {
            respondErrorPage(call, PageError.SHARE_OFF)
            return null
        }
        // Also with open access: which photos were handed out together is nobody else's business.
        if (!tokens.isValidPhotoSetToken(id, call.request.queryParameters[PHOTO_TOKEN_PARAM])) {
            respondUnauthorized(call, html = true)
            return null
        }
        val photos = photoSets.names(id).orEmpty().filter(::isSupportedPhotoName).map(::photoFile).filter { it.isFile }
        if (photos.isEmpty()) {
            respondErrorPage(call, PageError.PHOTO_GONE)
            return null
        }
        return photos.sortedByDescending { it.lastModified() }
    }

    /** No token needed: only while the operator allows it, never for requests of foreign web pages. */
    private fun isOpen(call: ApplicationCall): Boolean =
        openAccess && isDirectLanRequest(call.request.headers[HttpHeaders.Host], call.request.headers[HttpHeaders.Origin], boothName?.name)

    /** `/` gate: 401 unless access is open or the admin token is in the link. */
    private suspend fun requireAdmin(call: ApplicationCall): Boolean {
        if (isOpen(call) || tokens.isValidAdminToken(call.request.queryParameters[ADMIN_TOKEN_PARAM])) return true
        respondUnauthorized(call, html = true, page = PageError.OPERATOR_LINK)
        return false
    }

    /** `/frames*` gate: 401 unless access is open or the frames token is presented (query, or header for API clients). */
    private suspend fun requireFrameAccess(call: ApplicationCall, html: Boolean = false): Boolean {
        val presented = call.request.queryParameters[ADMIN_TOKEN_PARAM] ?: call.request.headers[ADMIN_TOKEN_HEADER]
        if (isOpen(call) || tokens.isValidFramesToken(presented)) return true
        respondUnauthorized(call, html, PageError.OPERATOR_LINK)
        return false
    }

    private suspend fun respondUnauthorized(call: ApplicationCall, html: Boolean = false, page: PageError = PageError.EXPIRED) {
        call.response.header(HttpHeaders.WWWAuthenticate, """Bearer realm="optibooth", error="invalid_token"""")
        if (html) respondErrorPage(call, page)
        else call.respondText("Unauthorized", ContentType.Text.Plain, HttpStatusCode.Unauthorized)
    }

    /** Guest-facing HTML errors: a friendly page instead of bare status text (status code unchanged). */
    private enum class PageError(val status: HttpStatusCode, val icon: String) {
        EXPIRED(HttpStatusCode.Unauthorized, WebUi.Icons.CLOCK),
        OPERATOR_LINK(HttpStatusCode.Unauthorized, WebUi.Icons.LOCK),
        WELCOME(HttpStatusCode.Unauthorized, WebUi.Icons.CAMERA),
        FRAMES_OFF(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        SHARE_OFF(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        GALLERY_OFF(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        REMOTE_OFF(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        WALL_OFF(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        WRONG_NETWORK(HttpStatusCode.Forbidden, WebUi.Icons.LOCK),
        PHOTO_GONE(HttpStatusCode.NotFound, WebUi.Icons.IMAGE_OFF);

        /** Prefix of this error's `title` and `message` in [WebTexts]. */
        val textKey: String get() = "error.${name.lowercase()}"
    }

    /** Page texts in the language the guest's browser asks for. */
    private fun textsFor(call: ApplicationCall): WebTexts = webAssets.texts(call.request.headers[HttpHeaders.AcceptLanguage])

    private suspend fun respondErrorPage(call: ApplicationCall, error: PageError, status: HttpStatusCode = error.status) {
        val t = textsFor(call)
        val linkDead = error.status == HttpStatusCode.Unauthorized || error.status == HttpStatusCode.NotFound
        respondHtml(call, WebUi.errorPage(webAssets, t, error.icon, t["${error.textKey}.title"], t["${error.textKey}.message"], linkDead), status)
    }

    /**
     * Peer outside the booth's network. A browser gets a page that says so (self-contained: the
     * stylesheets are blocked for this peer as well), everything else plain text.
     */
    private suspend fun respondWrongNetwork(call: ApplicationCall) {
        val error = PageError.WRONG_NETWORK
        val wantsPage = call.request.httpMethod == HttpMethod.Get &&
            call.request.headers[HttpHeaders.Accept].orEmpty().contains("text/html")
        if (!wantsPage) {
            call.respondText("Forbidden", ContentType.Text.Plain, error.status)
            return
        }
        val t = textsFor(call)
        respondHtml(call, WebUi.standalonePage(t, t["${error.textKey}.title"], t["${error.textKey}.message"]), error.status)
    }

    /** `/gallery*` gate: 403 while sharing or the guest gallery is off, 401 for wrong tokens. */
    private suspend fun authorizeGuestGallery(call: ApplicationCall, json: Boolean): Boolean {
        if (!photoShareEnabled) {
            if (json) respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
            else respondErrorPage(call, PageError.SHARE_OFF)
            return false
        }
        if (!isOpen(call) && !tokens.isValidGuestGalleryToken(call.request.queryParameters[GUEST_GALLERY_TOKEN_PARAM])) {
            respondUnauthorized(call, html = !json)
            return false
        }
        if (!guestGalleryEnabled) {
            if (json) respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
            else respondErrorPage(call, PageError.GALLERY_OFF)
            return false
        }
        return true
    }

    /** `/wall*` gate: 401 for wrong tokens, 403 while the wall or photo sharing is off. */
    private suspend fun authorizeWall(call: ApplicationCall, json: Boolean): Boolean {
        if (!isOpen(call) && !tokens.isValidWallToken(call.request.queryParameters[WALL_TOKEN_PARAM])) {
            respondUnauthorized(call, html = !json)
            return false
        }
        if (!photoShareEnabled || !photoWallEnabled) {
            if (json) respondJson(call, """{"ok":false,"error":"disabled"}""", HttpStatusCode.Forbidden)
            else respondErrorPage(call, PageError.WALL_OFF)
            return false
        }
        return true
    }

    /**
     * Server-Sent Events for open walls: one `photos` event with the full feed on connect and on
     * every change of the photo set (checked once per second), comment heartbeats in between so
     * proxies and sleeping TVs notice dead connections. Ends when the wall/token is switched off.
     */
    private suspend fun streamWallEvents(call: ApplicationCall) {
        val peer = peerKey(call)
        if (!acquireWallStream(peer)) {
            respondJson(call, """{"ok":false,"error":"busy"}""", HttpStatusCode.TooManyRequests)
            return
        }
        val token = call.request.queryParameters[WALL_TOKEN_PARAM]
        try {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.response.header("X-Accel-Buffering", "no")
            call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
                writeStringUtf8("retry: 3000\n\n")
                flush()
                var lastSignature: String? = null
                var idleTicks = 0
                while (running.get() && photoWallEnabled && photoShareEnabled && (openAccess || tokens.isValidWallToken(token))) {
                    val photos = listPhotosNewestFirst()
                    val signature = wallSignature(photos)
                    if (signature != lastSignature) {
                        lastSignature = signature
                        val feed = Json.encodeToString(GalleryFeed(photos.take(WALL_LIMIT).map(::webPhoto)))
                        writeStringUtf8("event: photos\ndata: $feed\n\n")
                        flush()
                        idleTicks = 0
                    } else if (++idleTicks >= WALL_HEARTBEAT_TICKS) {
                        writeStringUtf8(": ping\n\n")
                        flush()
                        idleTicks = 0
                    }
                    delay(WALL_TICK_MS)
                }
                writeStringUtf8("event: closed\ndata: {}\n\n")
                flush()
            }
        } finally {
            releaseWallStream(peer)
        }
    }

    /** Global cap plus a per-address cap: one screen (or attacker) cannot hold every stream. */
    private fun acquireWallStream(peer: String): Boolean {
        var granted = false
        wallStreamsPerAddress.compute(peer) { _, n ->
            val current = n ?: 0
            if (current >= MAX_WALL_STREAMS_PER_ADDRESS) return@compute n
            if (openWallStreams.incrementAndGet() > MAX_WALL_STREAMS) {
                openWallStreams.decrementAndGet()
                return@compute n
            }
            granted = true
            current + 1
        }
        return granted
    }

    private fun releaseWallStream(peer: String) {
        wallStreamsPerAddress.compute(peer) { _, n -> if (n == null || n <= 1) null else n - 1 }
        openWallStreams.decrementAndGet()
    }

    /** Peer identity for rate limits: the socket address (never forwarding headers), IPv4-unmapped. */
    private fun peerKey(call: ApplicationCall): String {
        val raw = call.request.local.remoteAddress
        return LanAccessPolicy.parseIpLiteral(raw)?.hostAddress ?: raw
    }

    private fun elapsedMs(): Long = System.nanoTime() / 1_000_000

    private fun remoteCooldownLeftMs(peer: String): Long {
        val last = lastRemoteTrigger[peer] ?: return 0
        return (last + remoteTriggerCooldownMs - elapsedMs()).coerceAtLeast(0)
    }

    private fun pruneRemoteCooldowns() {
        val now = elapsedMs()
        lastRemoteTrigger.entries.removeIf { now - it.value >= remoteTriggerCooldownMs }
    }

    /**
     * JSON photo feed with an ETag (photo set + token generation): polling clients send
     * `If-None-Match` and get an empty 304 while nothing changed.
     */
    private suspend fun respondFeed(call: ApplicationCall, photos: List<File>) {
        val etag = "\"" + feedEtag(photos) + "\""
        call.response.header(HttpHeaders.ETag, etag)
        val ifNoneMatch = call.request.headers[HttpHeaders.IfNoneMatch]
        if (ifNoneMatch != null && ifNoneMatch.split(',').any { it.trim() == etag }) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(HttpStatusCode.NotModified)
            return
        }
        respondJson(call, Json.encodeToString(GalleryFeed(photos.map(::webPhoto))))
    }

    private fun feedEtag(photos: List<File>): String {
        // Links embed per-photo tokens: a restart (new secret) must change the tag as well.
        val input = wallSignature(photos) + "|" + tokens.photoToken("\u0000feed-etag")
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * `/remote*` gate: 401 for unknown tokens, 403 if the presented token kind isn't allowed by
     * [remoteTriggerAccess] (operator token: QR_ONLY/EVERYONE; guest token: EVERYONE only).
     */
    private suspend fun authorizeRemote(call: ApplicationCall, json: Boolean): Boolean {
        val presented = call.request.queryParameters[REMOTE_TOKEN_PARAM]
        val isOperator = isRemoteOperator(call)
        if (!isOperator && !tokens.isValidGuestRemoteToken(presented)) {
            respondUnauthorized(call, html = !json)
            return false
        }
        val allowed = when (remoteTriggerAccess) {
            RemoteTriggerAccess.OFF -> false
            RemoteTriggerAccess.QR_ONLY -> isOperator
            RemoteTriggerAccess.EVERYONE -> true
        }
        if (!allowed) {
            if (json) {
                respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false, error = "disabled")), HttpStatusCode.Forbidden)
            } else {
                respondErrorPage(call, PageError.REMOTE_OFF)
            }
        }
        return allowed
    }

    private suspend fun respondRemoteStyle(call: ApplicationCall) {
        val style = remoteShutter?.style()
        if (style == null) {
            respondJson(call, Json.encodeToString(RemoteTriggerResponse(ok = false)), HttpStatusCode.NotFound)
            return
        }
        val lang = textsFor(call).lang
        val sections = style.sections.map { section ->
            RemoteStyleSectionDto(
                kind = section.kind.wire,
                title = guestLabel(section.kind.titleRes, lang),
                options = section.options.map { option ->
                    RemoteStyleOptionDto(
                        id = option.id,
                        label = option.labelRes?.let { guestLabel(it, lang) } ?: option.name,
                        selected = option.selected,
                        group = option.groupRes?.let { guestLabel(it, lang) },
                        preview = option.previewVersion?.let {
                            "/remote/preview?kind=${section.kind.wire}&id=${urlEncodeSegment(option.id)}&v=$it"
                        }
                    )
                }
            )
        }
        respondJson(call, Json.encodeToString(RemoteStyleResponse(style.revision, sections)))
    }

    private fun isRemoteOperator(call: ApplicationCall): Boolean =
        isOpen(call) || tokens.isValidRemoteToken(call.request.queryParameters[REMOTE_TOKEN_PARAM])

    private fun buildRemoteStatus(ticket: String?, forOperator: Boolean): RemoteStatusResponse {
        val status = remoteShutter?.status() ?: RemoteShutterStatus(RemoteShutterState.NO_CAMERA)
        val result = when (val outcome = remoteTickets.outcome(ticket)) {
            null -> null
            RemoteTickets.Outcome.Pending -> RemoteResultDto(state = "pending")
            RemoteTickets.Outcome.Failed -> RemoteResultDto(state = "failed")
            is RemoteTickets.Outcome.Done -> {
                val name = outcome.fileName
                val linkable = photoShareEnabled && isSupportedPhotoName(name) && File(photosDir(), name).isFile
                val enc = urlEncodeSegment(name)
                RemoteResultDto(
                    state = "done",
                    share = if (linkable) "/share/$enc?${photoQuery(name)}" else null,
                    thumb = if (linkable) "/thumb/$enc?${versionedQuery(File(photosDir(), name))}" else null
                )
            }
        }
        return RemoteStatusResponse(
            state = status.state.wire,
            countdown = status.countdown,
            shot = status.shot,
            total = status.total,
            result = result,
            idle = status.idleScreen?.wire,
            style = remoteShutter?.style()?.revision,
            camera = if (forOperator) RemoteCameraDto(status.camera.batteryPercent, status.camera.warnings.map { it.wire }) else null
        )
    }

    // endregion

    private val concurrentUploads = AtomicInteger(0)

    private suspend fun handleFrameUpload(call: ApplicationCall) {
        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L
        if (contentLength <= 0L) {
            respondJson(call, """{"ok":false,"error":"invalid_size"}""", HttpStatusCode.BadRequest)
            return
        }
        if (contentLength > MAX_UPLOAD_BYTES) {
            respondJson(call, """{"ok":false,"error":"file_too_large"}""", HttpStatusCode.PayloadTooLarge)
            return
        }
        if (concurrentUploads.incrementAndGet() > MAX_CONCURRENT_UPLOADS) {
            concurrentUploads.decrementAndGet()
            respondJson(call, """{"ok":false,"error":"busy"}""", HttpStatusCode.TooManyRequests)
            return
        }
        try {
            val body = call.receiveChannel().readBuffer(MAX_UPLOAD_BYTES.toLong()).readByteArray()
            if (body.size.toLong() != contentLength) {
                respondJson(call, """{"ok":false,"error":"incomplete_body"}""", HttpStatusCode.BadRequest)
                return
            }
            if (!looksLikeSupportedImage(body)) {
                respondJson(call, """{"ok":false,"error":"invalid_image"}""", HttpStatusCode.BadRequest)
                return
            }
            // Decompression-bomb guard: check declared pixel size before any bitmap is allocated.
            val dims = ImageHeaderParser.readDimensions(body)
            if (dims == null) {
                respondJson(call, """{"ok":false,"error":"invalid_image"}""", HttpStatusCode.BadRequest)
                return
            }
            if (ImageHeaderParser.exceedsLimits(dims)) {
                Log.w(LogTags.APP, "FRAME_UPLOAD_REJECTED_DIMENSIONS ${dims.width}x${dims.height}")
                respondJson(call, """{"ok":false,"error":"too_large"}""", HttpStatusCode.PayloadTooLarge)
                return
            }
            val frameName = call.request.queryParameters["name"]?.trim()?.take(40)
            val actParam = call.request.queryParameters["activate"]
            val activate = actParam == "1" || actParam == "true"
            val imported = overlayRenderer.importCustomOverlayBytes(body, frameName)
            if (imported == null) {
                respondJson(call, """{"ok":false,"error":"invalid_image"}""", HttpStatusCode.BadRequest)
                return
            }
            onFramesUpdated(if (activate) imported.id else null)
            val resp = FrameUploadResponse(ok = true, id = imported.id, label = imported.label, active = activate)
            respondJson(call, Json.encodeToString(resp))
        } finally {
            concurrentUploads.decrementAndGet()
        }
    }

    private fun looksLikeSupportedImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        if (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            bytes[8].toInt() and 0xFF == 0x57 && bytes[9].toInt() and 0xFF == 0x45 &&
            bytes[10].toInt() and 0xFF == 0x42 && bytes[11].toInt() and 0xFF == 0x50
        ) return true
        return false
    }

    private fun isSupportedPhotoName(name: String): Boolean =
        name.endsWith(".jpg", true) || name.endsWith(".webp", true) ||
            de.optibooth.io.MediaFiles.isVideoName(name)

    private fun urlEncodeSegment(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun safeUrlDecode(raw: String): String? =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()

    private fun photoQuery(name: String): String = "$PHOTO_TOKEN_PARAM=${tokens.photoToken(name)}"

    private fun versionedQuery(file: File): String = "${photoQuery(file.name)}&v=${file.lastModified()}"

    private fun isSingle(name: String): Boolean = singlesDir != null && SINGLE_NAME.matches(name)

    private fun photoFile(name: String): File = if (isSingle(name)) File(singlesDir!!(), name) else File(photosDir(), name)

    private fun wantsSingles(call: ApplicationCall): Boolean = singlesDir != null && call.request.queryParameters[SET_PARAM] == SET_SINGLES

    private fun galleryPhotos(singles: Boolean): List<File> =
        (if (singles) singlesDir!!().listFiles { f -> isSingle(f.name) && f.isFile && isSingleListed(f.name) }.orEmpty().sortedByDescending { it.lastModified() } else listPhotosNewestFirst())
            .take(guestGalleryLimit)

    private fun listPhotosNewestFirst(): List<File> =
        photosDir().listFiles { f -> f.isFile && isSupportedPhotoName(f.name) }.orEmpty()
            .map { it to it.lastModified() } // read once: a photo deleted while sorting would change its key
            .sortedByDescending { it.second }
            .map { it.first }

    /** Stable fragment id per photo so "All photos" jumps back to the photo the guest came from. */
    private fun photoAnchorId(name: String): String =
        "p-" + name.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    /** Links for guests; null while guests may not use the page. */
    private fun guestGalleryHref(anchorFor: String? = null): String? =
        if (!guestGalleryEnabled || !photoShareEnabled) null
        else galleryHref("/gallery", singles = anchorFor != null && isSingle(anchorFor)) + (anchorFor?.let { "#" + photoAnchorId(it) } ?: "")

    private fun galleryHref(path: String, singles: Boolean): String =
        "$path?$GUEST_GALLERY_TOKEN_PARAM=${tokens.guestGalleryToken}" + (if (singles) "&$SET_PARAM=$SET_SINGLES" else "")

    private fun guestRemoteHref(): String? =
        if (remoteTriggerAccess == RemoteTriggerAccess.EVERYONE) "/remote?$REMOTE_TOKEN_PARAM=${tokens.guestRemoteToken}" else null

    /**
     * The pictures carry the time of the last change: a photo may be saved again under its name (new
     * look, edited), and phones keep what they have loaded for an hour. The page itself needs none.
     */
    private fun webPhoto(file: File): WebPhoto {
        val name = file.name
        val enc = urlEncodeSegment(name)
        val page = photoQuery(name)
        val q = versionedQuery(file)
        return WebPhoto(
            id = photoAnchorId(name),
            share = "/share/$enc?$page",
            thumb = "/thumb/$enc?$q",
            view = "$VIEW_PREFIX$enc?$q",
            full = "/photo/$enc?$q",
            dl = "/photo/$enc?$q&download=1",
            video = de.optibooth.io.MediaFiles.isVideoName(name)
        )
    }

    private fun buildIndexHtml(t: WebTexts): String {
        val all = listPhotosNewestFirst()
        return WebPages.gallery(
            assets = webAssets,
            t = t,
            photos = all.take(OPERATOR_GALLERY_LIMIT).map(::webPhoto),
            total = all.size,
            feedUrl = null,
            framesHref = if (frameUploadEnabled) "/frames${operatorQuery(ADMIN_TOKEN_PARAM, tokens.framesToken)}" else null
        )
    }

    /** [localAddress]: the booth's address in the guest's network; a friend next to them reaches it the same way. */
    private fun buildSharePageHtml(t: WebTexts, file: File, localAddress: String?, extra: Map<String, String>): String = WebPages.share(
        assets = webAssets,
        t = t,
        photo = webPhoto(file),
        fileName = file.name,
        takenAt = formatTakenAt(t, file.lastModified()),
        passOnUrl = ((LanAccessPolicy.parseIpLiteral(localAddress) as? java.net.Inet4Address)?.hostAddress ?: getLocalIpAddress())
            ?.let { "http://$it:$boundPort${webPhoto(file).share}" },
        galleryHref = guestGalleryHref(anchorFor = file.name),
        remoteHref = guestRemoteHref(),
        remoteOff = remoteTriggerAccess == RemoteTriggerAccess.OFF,
        downloadName = downloadName(file),
        extra = extra
    )

    private fun buildPhotoSetHtml(t: WebTexts, photos: List<File>, extra: Map<String, String>): String = WebPages.photoSet(
        assets = webAssets,
        t = t,
        photos = photos.map(::webPhoto),
        tabs = WebPages.tabs(t, WebPages.Tab.PHOTO, guestGalleryHref(), guestRemoteHref(), remoteOff = remoteTriggerAccess == RemoteTriggerAccess.OFF),
        extra = extra
    )

    /** Read-only gallery for guests: every tile opens the regular per-photo share page; new photos pop in live. */
    private fun buildGuestGalleryHtml(t: WebTexts, extra: Map<String, String>, singles: Boolean): String = WebPages.gallery(
        assets = webAssets,
        t = t,
        photos = galleryPhotos(singles).map(::webPhoto),
        feedUrl = galleryHref("/gallery/feed", singles),
        sets = if (singlesDir == null) "" else WebPages.gallerySets(t, singles, galleryHref("/gallery", false), galleryHref("/gallery", true)),
        framesHref = null,
        tabs = WebPages.tabs(t, WebPages.Tab.GALLERY, galleryHref = null, remoteHref = guestRemoteHref(), remoteOff = remoteTriggerAccess == RemoteTriggerAccess.OFF),
        extra = extra
    )

    private fun buildWallHtml(t: WebTexts): String {
        val q = "$WALL_TOKEN_PARAM=${tokens.wallToken}"
        return WebPages.wall(
            assets = webAssets,
            t = t,
            photos = listPhotosNewestFirst().take(WALL_LIMIT).map(::webPhoto),
            eventsUrl = "/wall/events?$q",
            feedUrl = "/wall/feed?$q"
        )
    }


    private fun formatTakenAt(t: WebTexts, millis: Long): String? =
        if (millis <= 0L) null else runCatching { DateTimeFormatter.ofPattern(t["taken_at_pattern"], Locale.forLanguageTag(t.lang)).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())) }.getOrNull()

    private fun buildFramesListJson(): String {
        val activeId = getActiveFrameId()
        val items = overlayRenderer.listFrames().map { f ->
            FrameSummaryDto(
                id = f.id,
                label = f.label,
                active = f.id == activeId,
                custom = f.id.startsWith("custom_"),
                hasPreview = f.isDesign || f.file?.exists() == true
            )
        }
        return Json.encodeToString(items)
    }

    @Serializable
    private data class RemoteTriggerResponse(
        val ok: Boolean,
        val ticket: String? = null,
        val error: String? = null
    )

    @Serializable
    private data class RemoteResultDto(
        val state: String,
        val share: String? = null,
        val thumb: String? = null
    )

    @Serializable
    private data class RemoteStatusResponse(
        val state: String,
        val countdown: Int? = null,
        val shot: Int = 0,
        val total: Int = 0,
        val result: RemoteResultDto? = null,
        val camera: RemoteCameraDto? = null,
        /** What covers the live view, see [RemoteIdleScreen]. */
        val idle: String? = null,
        /** Revision of `/remote/style`; null if phones may not choose. */
        val style: String? = null
    )

    @Serializable
    private data class RemoteStyleResponse(val rev: String, val sections: List<RemoteStyleSectionDto>)

    @Serializable
    private data class RemoteStyleSectionDto(val kind: String, val title: String, val options: List<RemoteStyleOptionDto>)

    @Serializable
    private data class RemoteStyleOptionDto(
        val id: String,
        val label: String,
        val selected: Boolean,
        val group: String? = null,
        val preview: String? = null
    )

    @Serializable
    private data class RemoteCameraDto(val battery: Int? = null, val warnings: List<String> = emptyList())

    @Serializable
    private data class FrameUploadResponse(
        val ok: Boolean,
        val id: String,
        val label: String,
        val active: Boolean
    )

    @Serializable
    private data class FrameSummaryDto(
        val id: String,
        val label: String,
        val active: Boolean,
        val custom: Boolean,
        val hasPreview: Boolean
    )

    private fun buildFramesPageHtml(t: WebTexts): String = WebPages.frames(
        assets = webAssets,
        t = t,
        query = operatorQuery(ADMIN_TOKEN_PARAM, tokens.framesToken),
        maxUploadBytes = MAX_UPLOAD_BYTES,
        maxSidePx = ImageHeaderParser.MAX_SIDE_PX,
        maxMegapixels = (ImageHeaderParser.MAX_PIXELS / 1_000_000).toInt()
    )

    companion object {
        private const val SET_PARAM = "set"
        private const val SET_PATH = "/photos"
        private const val SET_ID_PARAM = "s"
        private const val SET_SINGLES = "singles"
        private val SINGLE_NAME = Regex("src_[0-9a-f]+\\.jpg")
        private const val VIEW_PREFIX = "/view/"
        /**
         * Sharp up to about three times on a phone screen, at a quarter of the pixels of a 24 MP photo.
         * Decoding halves the size until it fits: 6000 px become 3000, but would be 1500 below that.
         */
        private const val VIEW_MAX_DIM = 3072
        private const val HELLO_PATH = "/hello"
        private const val MAX_UPLOAD_BYTES = 15 * 1024 * 1024
        private const val MAX_CONCURRENT_UPLOADS = 2
        private const val MAX_CONCURRENT_THUMB_DECODES = 2
        private const val THUMB_MAX_DIM = 480
        private const val OPERATOR_GALLERY_LIMIT = 300
        private const val PHOTO_TOKEN_PARAM = "t"
        private const val GUEST_GALLERY_TOKEN_PARAM = "g"
        private const val REMOTE_TOKEN_PARAM = "r"
        private const val WALL_TOKEN_PARAM = "w"
        /** Photos a wall rotates through (newest first). */
        internal const val WALL_LIMIT = 200
        private const val MAX_WALL_STREAMS = 6
        /** One screen needs 1; reloads overlap until the old stream's next heartbeat fails. */
        private const val MAX_WALL_STREAMS_PER_ADDRESS = 3
        private const val REMOTE_TRIGGER_COOLDOWN_MS = 10_000L
        private const val MAX_TRACKED_PEERS = 256
        /** Guest gallery page + feed: newest photos only (bounded HTML/JSON, thumbnail load). */
        internal const val GUEST_GALLERY_LIMIT = 300
        private const val WALL_TICK_MS = 1000L
        /** Heartbeat every 5 s: writes are how a dropped wall (reload, TV off) frees its stream slot. */
        private const val WALL_HEARTBEAT_TICKS = 5

        /** Changes whenever a photo is added, removed or re-saved. */
        internal fun wallSignature(photos: List<File>): String =
            photos.joinToString("|") { it.name + "@" + it.lastModified() }.hashCode().toString() + ":" + photos.size
        private const val ADMIN_TOKEN_PARAM = "token"
        private const val ADMIN_TOKEN_HEADER = "X-Frame-Token"
        private const val FRAME_PREVIEW_PREFIX = "/frames/preview/"
        /** Uploaded SVG frames: sandboxed (opaque origin, no script), only inline styles and data: images. */
        internal const val FRAME_PREVIEW_CSP =
            "sandbox; default-src 'none'; img-src data:; style-src 'unsafe-inline'"
        /** Scripts only from our own `/static/` files (no inline script, no handlers); inline styles stay allowed. */
        internal const val CONTENT_SECURITY_POLICY =
            "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline'; " +
                "script-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'"

        private fun encodeThumbJpeg(file: File): ByteArray? = encodeJpeg(file, THUMB_MAX_DIM, quality = 82)

        /** Null if the photo is not larger anyway. */
        private fun encodeViewJpeg(file: File): ByteArray? {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.path, bounds)
            if (maxOf(bounds.outWidth, bounds.outHeight) <= VIEW_MAX_DIM) return null
            return encodeJpeg(file, VIEW_MAX_DIM, quality = 88)
        }

        private fun encodeJpeg(file: File, maxDim: Int, quality: Int): ByteArray? {
            val bmp = OverlayRenderer.decodeSampledBitmap(file, maxDim) ?: return null
            return try {
                val baos = ByteArrayOutputStream(32 * 1024)
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)) return null
                baos.toByteArray()
            } finally {
                bmp.recycle()
            }
        }
    }
}
