package de.optibooth.share

import de.optibooth.share.WebUi.Icons
import de.optibooth.share.WebUi.escapeHtml
import kotlinx.serialization.Serializable

/** One photo as the web pages see it: capability URLs only (all carry the per-photo token). */
@Serializable
internal data class WebPhoto(
    /** Stable DOM anchor (`p-…`), also the gallery feed's identity. */
    val id: String,
    val share: String,
    val thumb: String,
    /** Large enough for the screen and for zooming; [full] is the original. */
    val view: String,
    val full: String,
    val dl: String,
    /** Boomerang clip (MP4): pages use a looping <video> instead of an <img>. */
    val video: Boolean = false
)

@Serializable
internal data class GalleryFeed(val photos: List<WebPhoto>)

/**
 * HTML shells of every page the share server renders (CSS/JS: `assets/web/`, see [WebAssets]).
 * Pure functions of their inputs; authorization and URL/token construction stay in [LocalPhotoServer].
 */
internal object WebPages {

    // region tab bar

    /** Name and icon are the same in the tab bar and in the header of the page. */
    enum class Tab(val textKey: String, val icon: String) {
        PHOTO("tabs.photo", Icons.PHOTOS),
        GALLERY("gallery.title", Icons.GRID),
        REMOTE("tabs.remote", Icons.REMOTE)
    }

    /** Same place, height and look on every page of the tab bar; [extra] stands on the right. */
    private fun header(t: WebTexts, tab: Tab, extra: String = ""): String =
        "<header class=\"topbar\">${WebUi.brand(t[tab.textKey], tab.icon)}<span class=\"spacer\"></span>$extra</header>"

    /**
     * Bar at the bottom of the guest pages. Only links the guest may use are in the markup. The
     * browser tab remembers the guest's own photo and the operator's remote link (`runtime.js`),
     * so those two entries can appear later; with fewer than two entries the bar stays hidden.
     * [remoteOff]: nobody may use the remote now, not even with a remembered link.
     */
    fun tabs(t: WebTexts, current: Tab, galleryHref: String?, remoteHref: String?, remoteOff: Boolean = false): String {
        fun entry(tab: Tab, id: String, href: String?): String {
            val state = when {
                tab == current -> " aria-current=\"page\""
                href != null -> " id=\"$id\" href=\"${escapeHtml(href)}\""
                tab == Tab.REMOTE && remoteOff -> " data-off=\"1\" hidden"
                else -> " hidden"
            }
            return "<a class=\"tab\" data-tab=\"${tab.name.lowercase()}\"$state><span class=\"tab-ico\">${tab.icon}</span><span>${t.html(tab.textKey)}</span></a>"
        }
        val known = Tab.entries.count { it == current || (it == Tab.GALLERY && galleryHref != null) || (it == Tab.REMOTE && remoteHref != null) }
        return "<nav id=\"tabs\" class=\"tabs\" aria-label=\"${t.html("tabs.label")}\"${if (known < 2) " hidden" else ""}>" +
            entry(Tab.PHOTO, "photoBtn", null) +
            (if (galleryHref != null || current == Tab.GALLERY) entry(Tab.GALLERY, "galleryBtn", galleryHref) else "") +
            entry(Tab.REMOTE, "remoteBtn", remoteHref) + "</nav>"
    }

    // endregion

    // region share page

    /**
     * Guest landing page for one photo: the photo "develops" in, confetti on the first visit,
     * fullscreen viewer on tap, download as primary action and the native share sheet where the
     * browser can share files (secure context only, i.e. practically never on plain LAN HTTP).
     */
    fun share(assets: WebAssets, t: WebTexts, photo: WebPhoto, fileName: String, takenAt: String?, passOnUrl: String?, galleryHref: String?, remoteHref: String?, remoteOff: Boolean, downloadName: String = fileName, extra: Map<String, String> = emptyMap()): String {
        val mime = when {
            photo.video -> "video/mp4"
            fileName.endsWith(".webp", true) -> "image/webp"
            else -> "image/jpeg"
        }
        val media = if (photo.video) {
            "<div class=\"photo clip\"><video id=\"previewVideo\" src=\"${escapeHtml(photo.full)}\" poster=\"${escapeHtml(photo.thumb)}\" " +
                "autoplay loop muted playsinline aria-label=\"${t.html("share.your_clip")}\"></video></div>"
        } else {
            """<button id="openViewer" class="photo skel" type="button" aria-label="${t.html("share.open_fullscreen")}">
      <img id="previewImg" class="develop" src="${escapeHtml(photo.view)}" alt="${t.html("common.your_photo")}">
      <span class="photo-zoom" aria-hidden="true">${Icons.EXPAND}</span>
    </button>"""
        }
        val again = "<a class=\"btn btn-secondary again\" data-tab=\"remote\"" +
            (remoteHref?.let { " href=\"${escapeHtml(it)}\"" } ?: if (remoteOff) " data-off=\"1\" hidden" else " hidden") + ">${Icons.CAMERA}<span>${t.html("share.again")}</span></a>"
        val passOn = if (passOnUrl == null) "" else "<button id=\"qrBtn\" class=\"btn btn-secondary btn-sm\" type=\"button\">${Icons.QR}<span>${t.html("share.pass_on")}</span></button>"
        val qrSheet = if (passOnUrl == null) "" else """<dialog id="qrSheet" class="sheet" aria-labelledby="qrTitle">
  <header><h2 id="qrTitle">${t.html("share.pass_on")}</h2><button id="qrClose" class="icon-btn" type="button" aria-label="${t.html("common.close")}">${Icons.CLOSE}</button></header>
  <div class="qr" role="img" aria-label="${t.html("share.qr_label")}">${QrCodeGenerator.svg(passOnUrl)}</div>
  <p class="qr-hint">${t.html("share.qr_hint")}</p>
</dialog>"""
        val body = """
${header(t, Tab.PHOTO, passOn)}
<div id="scroller" class="scroller"><main class="wrap">
  <section class="hero rise" style="--d:1">
    <h1>${t.html(if (photo.video) "share.clip_ready" else "share.photo_ready")} <span class="spark">${Icons.SPARKLES}</span></h1>
    ${takenAt?.let { "<p>${escapeHtml(it)}</p>" } ?: ""}
  </section>
  <div class="stage rise" style="--d:2">
    <img class="glow" src="${escapeHtml(photo.thumb)}" alt="" aria-hidden="true">
    $media
  </div>
  <div id="actions" class="actions rise" style="--d:3">
    <button id="shareBtn" class="btn btn-primary" type="button" hidden>${Icons.SHARE}<span>${t.html("share.share")}</span></button>
    <a id="downloadBtn" class="btn btn-primary" href="${escapeHtml(photo.dl)}" download="${escapeHtml(downloadName)}">${Icons.DOWNLOAD}<span>${t.html(if (photo.video) "share.save_clip" else "share.save_photo")}</span></a>
    $again
  </div>
</main></div>
${tabs(t, Tab.PHOTO, galleryHref, remoteHref, remoteOff)}
$qrSheet
${saveSheet(t)}
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t[Tab.PHOTO.textKey]}",
            body = body,
            style = "share.css",
            script = "share.js",
            bodyClass = "shell",
            icons = mapOf("photos" to Icons.PHOTOS),
            dataAttrs = mapOf("thumb" to photo.thumb, "view" to photo.view, "full" to photo.full, "key" to photo.id, "file" to downloadName, "mime" to mime, "video" to photo.video.toString()) + extra,
            viewer = true
        )
    }



    // endregion

    /** iPhone: a large photo to press and hold; opened by the photo page and the viewer (`viewer.js`). */
    private fun saveSheet(t: WebTexts): String = """<div id="saveSheet" class="save-sheet" role="dialog" aria-modal="true" aria-label="${t.html("share.save_to_photos")}" hidden>
  <button id="saveClose" class="icon-btn save-close" type="button" aria-label="${t.html("common.close")}">${Icons.CLOSE}</button>
  <img id="saveImg" class="save-img" alt="${t.html("common.your_photo")}">
  <p class="save-hint"><span class="hold">${Icons.HOLD}</span><span>${t.html("share.hold_photo")} <strong>${t.html("share.add_to_photos")}</strong></span></p>
</div>"""

    // region gallery (guest + operator)

    /**
     * Grid of all photos, newest first. Tiles stay plain links to the share page (works without
     * JS); with JS they open the swipeable viewer. With [feedUrl] new photos pop in live.
     */
    fun gallery(assets: WebAssets, t: WebTexts, photos: List<WebPhoto>, total: Int = photos.size, feedUrl: String?, framesHref: String?, tabs: String = "", sets: String = "", extra: Map<String, String> = emptyMap()): String {
        val tiles = buildString {
            for ((i, p) in photos.withIndex()) append(tile(t, p, i))
        }
        val live = if (feedUrl != null) "<span id='live' class='live' role='status' title='${t.html("gallery.live_hint")}'><i></i><span>Live</span></span>" else ""
        val frames = framesHref?.let {
            "<a class='btn btn-ghost btn-sm' href='${escapeHtml(it)}'>${Icons.FRAME}<span>${t.html("gallery.frames")}</span></a>"
        } ?: ""
        val body = """
${header(t, Tab.GALLERY, "<span id=\"count\" class=\"count\">$total</span>$live$frames")}
<div id="scroller" class="scroller"><main class="wrap">
  $sets
  <div id="empty" class="empty"${if (photos.isEmpty()) "" else " hidden"}>
    <div class="empty-ico">${Icons.CAMERA}</div>
    <h2>${t.html("common.no_photos")}</h2>
    <p class="muted">${t.html("gallery.empty_hint")}</p>
  </div>
  <div id="grid" class="grid">$tiles</div>
</main></div>
$tabs
${saveSheet(t)}
<button id="newPill" class="pill" type="button">${Icons.UP}<span></span></button>
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t["gallery.title"]}",
            body = body,
            style = "gallery.css",
            script = "gallery.js",
            icons = mapOf("loop" to Icons.LOOP),
            bodyClass = "shell gallery",
            dataAttrs = (feedUrl?.let { mapOf("feed" to it) } ?: emptyMap()) + extra,
            viewer = true
        )
    }

    /** Photos picked for a guest in the booth. [photos] is never empty. */
    fun photoSet(assets: WebAssets, t: WebTexts, photos: List<WebPhoto>, tabs: String, extra: Map<String, String> = emptyMap()): String {
        val tiles = photos.withIndex().joinToString("") { (i, p) -> tile(t, p, i) }
        val body = """
${header(t, Tab.PHOTO, "<span id=\"count\" class=\"count\">${photos.size}</span>")}
<div id="scroller" class="scroller"><main class="wrap">
  <section class="set-head">
    <h1>${t.html("photos.ready")} <span class="spark">${Icons.SPARKLES}</span></h1>
    <p class="muted">${t.html("photos.hint")}</p>
    <button id="saveAll" class="btn btn-primary" type="button" hidden>${Icons.DOWNLOAD}<span>${t.html("photos.save_all")}</span></button>
  </section>
  <div id="grid" class="grid">$tiles</div>
</main></div>
$tabs
${saveSheet(t)}
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t["photos.ready"]}",
            body = body,
            style = "gallery.css",
            script = "gallery.js",
            icons = mapOf("loop" to Icons.LOOP),
            bodyClass = "shell gallery",
            dataAttrs = mapOf("thumb" to photos.first().thumb) + extra,
            viewer = true
        )
    }

    /** Finished pictures, or the single shots in them without frame and collage. */
    fun gallerySets(t: WebTexts, singles: Boolean, finishedHref: String, singlesHref: String): String {
        fun entry(current: Boolean, href: String, icon: String, key: String) =
            "<a class='set' ${if (current) "aria-current='page'" else "href='${escapeHtml(href)}'"}>$icon<span>${t.html(key)}</span></a>"
        return "<nav class='sets' aria-label='${t.html("gallery.sets")}'>" +
            entry(!singles, finishedHref, Icons.COLLAGE, "gallery.finished") + entry(singles, singlesHref, Icons.PHOTOS, "gallery.singles") + "</nav>"
    }

    private fun tile(t: WebTexts, p: WebPhoto, i: Int): String {
        // Above-the-fold tiles load eagerly; the rest lazily (thumb decodes are throttled server-side).
        val loading = if (i < 12) "eager" else "lazy"
        return "<a class='tile skel${if (p.video) " clip" else ""}' id='${escapeHtml(p.id)}' href='${escapeHtml(p.share)}' data-view='${escapeHtml(p.view)}' data-full='${escapeHtml(p.full)}' " +
            "data-dl='${escapeHtml(p.dl)}' aria-label='${t.html(if (p.video) "gallery.open_clip" else "gallery.open_photo", i + 1)}'>" +
            "<img src='${escapeHtml(p.thumb)}' loading='$loading' decoding='async' alt=''>" +
            (if (p.video) "<span class='clip-badge' aria-hidden='true'>${Icons.LOOP}</span>" else "") + "</a>"
    }



    // endregion

    // region remote

    /**
     * Phone remote: one big shutter mirroring the booth state (polled), countdown ring + number on
     * the phone, flash on capture, and – for the phone that triggered – the finished photo.
     */
    fun remote(assets: WebAssets, t: WebTexts, tokenParam: String, token: String, galleryHref: String?, operator: Boolean, extra: Map<String, String> = emptyMap()): String {
        val body = """
${header(t, Tab.REMOTE)}
<div id="scroller" class="scroller"><main class="wrap remote">
  <div class="status-row">
    <div id="status" class="status" role="status" aria-live="polite"><span class="dot"></span><span id="statusText">${t.html("remote.connecting")}</span></div>
    <div id="shots" class="shots" hidden></div>
    <div id="camera" class="camera" role="status" hidden></div>
    <button id="wake" class="btn btn-ghost btn-sm" type="button" hidden>${Icons.SUN}<span></span></button>
  </div>
  <div class="stage">
    <div class="halo" aria-hidden="true"></div>
    <svg class="ring" viewBox="0 0 100 100" aria-hidden="true"><circle class="ring-track" cx="50" cy="50" r="47"/><circle id="ring" class="ring-bar" cx="50" cy="50" r="47"/></svg>
    <button id="shutter" class="shutter" type="button" aria-label="${t.html("remote.trigger")}" disabled>
      <span class="core">
        <span id="shutterIcon" class="ico">${Icons.CAMERA}</span>
        <span id="shutterAperture" class="ico aperture" hidden>${Icons.APERTURE}</span>
        <span id="shutterNum" class="num" hidden></span>
      </span>
    </button>
  </div>
  <p id="hint" class="hint"></p>
  <nav id="styles" class="styles" hidden></nav>
  <section id="result" class="result" hidden aria-live="polite">
    <a id="resultLink" class="result-card" hidden>
      <span id="resultPhoto" class="result-photo skel"><img id="resultImg" class="develop" alt=""></span>
      <span class="result-txt"><strong>${t.html("common.your_photo")}</strong><small>${t.html("remote.open_and_save")}</small></span>${Icons.CHEVRON}
    </a>
    <p id="resultError" class="result-error" hidden>${Icons.ALERT}<span>${t.html("remote.failed")}</span></p>
  </section>
</main></div>
${tabs(t, Tab.REMOTE, galleryHref, remoteHref = null)}
<dialog id="sheet" class="sheet" aria-labelledby="sheetTitle">
  <header><h2 id="sheetTitle"></h2><button id="sheetClose" class="icon-btn" type="button" aria-label="${t.html("common.close")}">${Icons.CLOSE}</button></header>
  <p id="sheetNote" class="sheet-note" role="status" hidden></p>
  <div id="sheetBody" class="sheet-body"></div>
</dialog>
<div id="flash" class="flash" aria-hidden="true"></div>
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t[Tab.REMOTE.textKey]}",
            body = body,
            style = "remote.css",
            script = "remote.js",
            icons = mapOf(
                RemoteStyleKind.TEMPLATE.wire to Icons.COLLAGE,
                RemoteStyleKind.COLLAGE_STYLE.wire to Icons.GRID,
                RemoteStyleKind.COLLAGE_COLOR.wire to Icons.SPARKLES,
                RemoteStyleKind.MOSAIC_TILES.wire to Icons.GRID,
                RemoteStyleKind.BOOMERANG_LENGTH.wire to Icons.CAMERA,
                RemoteStyleKind.FRAME.wire to Icons.FRAME,
                RemoteStyleKind.FRAME_COLOR.wire to Icons.SPARKLES,
                RemoteStyleKind.LOOK.wire to Icons.SPARKLES,
                RemoteStyleKind.SKIN.wire to Icons.FACE,
                "none" to Icons.NO_FRAME
            ),
            bodyClass = "shell remote-page",
            dataAttrs = mapOf("q" to "?$tokenParam=$token", "operator" to operator.toString()) + extra
        )
    }



    // endregion

    // region photo wall

    /**
     * Fullscreen slideshow for a TV / laptop browser: crossfade with a slow Ken Burns drift over a
     * blurred backdrop of the same photo, new photos jump in immediately (pushed via SSE, polling
     * fallback), cursor hides itself, keyboard: Space pause, ←/→ step, F fullscreen.
     */
    fun wall(assets: WebAssets, t: WebTexts, photos: List<WebPhoto>, eventsUrl: String, feedUrl: String): String {
        val body = """
<main id="wall" class="wall">
  <div id="stage" class="stage" aria-live="off"></div>
  <header class="hud">
    ${WebUi.brand("Optibooth")}
    <span class="live"><i></i>Live</span>
    <span id="count" class="count">${photos.size}</span>
    <span class="spacer"></span>
    <button id="pauseBtn" class="icon-btn" type="button" aria-label="${t.html("common.pause")}">${Icons.PAUSE}</button>
    <button id="fsBtn" class="icon-btn" type="button" aria-label="${t.html("wall.fullscreen")}">${Icons.EXPAND}</button>
  </header>
  <div id="empty" class="empty"${if (photos.isEmpty()) "" else " hidden"}>
    <div class="empty-ico">${Icons.CAMERA}</div>
    <h1>${t.html("wall.empty")}</h1>
    <p class="muted">${t.html("wall.empty_hint")}</p>
  </div>
  <div id="fresh" class="fresh" hidden>${Icons.SPARKLES}<span>${t.html("wall.fresh")}</span></div>
  <div class="bar" aria-hidden="true"><i id="bar"></i></div>
</main>
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t["wall.title"]}",
            body = body,
            style = "wall.css",
            script = "wall.js",
            icons = mapOf("play" to Icons.PLAY, "pause" to Icons.PAUSE),
            bodyClass = "wall-page",
            dataAttrs = mapOf(
                "events" to eventsUrl,
                "feed" to feedUrl,
                "init" to kotlinx.serialization.json.Json.encodeToString(GalleryFeed.serializer(), GalleryFeed(photos))
            )
        )
    }



    // endregion

    // region frames (operator)

    fun frames(assets: WebAssets, t: WebTexts, query: String, maxUploadBytes: Int, maxSidePx: Int, maxMegapixels: Int): String {
        val maxMb = maxUploadBytes / (1024 * 1024)
        val body = """
<main class="wrap frames">
  <header class="topbar">${WebUi.brand(t["frames.title"], Icons.FRAME)}<span class="spacer"></span><span class="tag">${t.html("frames.operator")}</span></header>
  <section class="card rise" style="--d:1">
    <h2>${t.html("frames.new")}</h2>
    <label id="drop" class="drop" for="frameFile">
      <input id="frameFile" class="sr-only" type="file" accept="image/png,image/jpeg,image/webp" multiple>
      <span id="dropEmpty" class="drop-empty">
        <span class="drop-ico">${Icons.UPLOAD}</span>
        <strong>${t.html("frames.pick")}</strong>
        <small>${t.html("frames.pick_hint", maxMb)}</small>
      </span>
      <span id="dropPreview" class="drop-preview" hidden>
        <img id="dropImg" alt="">
        <span class="drop-meta"><strong id="dropName"></strong><small id="dropSize"></small></span>
        <span class="drop-change">${t.html("frames.change")}</span>
      </span>
    </label>
    <div id="nameField" class="field">
      <label for="frameName">${t.html("frames.name")} <span class="muted">${t.html("frames.optional")}</span></label>
      <input id="frameName" type="text" placeholder="${t.html("frames.name_example")}" maxlength="40" autocomplete="off">
    </div>
    <label class="switch">
      <input id="activateNow" type="checkbox" checked>
      <span class="switch-track"><span class="switch-thumb"></span></span>
      <span id="activateText">${t.html("frames.activate_now")}</span>
    </label>
    <button id="uploadBtn" class="btn btn-primary" type="button" disabled>${Icons.UPLOAD}<span>${t.html("frames.upload")}</span><i id="progress" class="progress"></i></button>
    <div id="status" class="status" role="status"></div>
    <ul id="uploadList" class="upload-list" hidden></ul>
  </section>
  <section class="card rise" style="--d:2">
    <div class="card-head"><h2>${t.html("frames.saved")}</h2><span id="frameCount" class="count"></span></div>
    <div id="frameList" class="frame-grid" aria-busy="true">
      <div class="frame-card skel ghost"></div><div class="frame-card skel ghost"></div>
    </div>
  </section>
</main>
"""
        return WebUi.page(
            assets = assets,
            texts = t,
            title = "Optibooth – ${t["frames.title"]}",
            body = body,
            style = "frames.css",
            script = "frames.js",
            dataAttrs = mapOf(
                // Access for the page's own requests ("?token=…", empty without access protection).
                "q" to query,
                "max-bytes" to maxUploadBytes.toString(),
                "max-side" to maxSidePx.toString(),
                "max-mp" to maxMegapixels.toString(),
                "max-mb" to maxMb.toString()
            ),
            icons = mapOf("checkCircle" to Icons.CHECK_CIRCLE, "trash" to Icons.TRASH, "noFrame" to Icons.NO_FRAME)
        )
    }



    // endregion
}
