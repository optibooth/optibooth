package de.optibooth.share

/**
 * Design system of the LAN web pages (share page, galleries, web remote, wall, frame management).
 *
 * Pages are thin HTML shells; all CSS/JS lives in `assets/web/` ([WebAssets]) so the CSP can forbid
 * inline script. Rules:
 * - Server → script data only via `data-*` attributes on `<body>` (escaped here) or JSON in them;
 *   icons via the `<template id="pb-icons">` (`PB.icon(name)`). No inline `<script>`/`on*=`.
 * - Shared CSS/JS (base, runtime, viewer) must not mention guest-hidden routes or texts (tests
 *   assert their absence on share pages), e.g. the gallery/remote paths.
 * - Texts come from `assets/web/i18n/` ([WebTexts]) in the guest's browser language, never from code.
 * - Every animation is decorative: `prefers-reduced-motion` turns it off, `.js` gates hidden
 *   start states so pages stay usable without scripts.
 */
internal object WebUi {

    fun escapeHtml(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /** Icons every page's runtime needs (toast, done state). */
    private val BASE_ICONS get() = mapOf("check" to Icons.CHECK, "alert" to Icons.ALERT)

    /** Icons of the fullscreen viewer (`viewer.js`). */
    private val VIEWER_ICONS
        get() = mapOf("close" to Icons.CLOSE, "left" to Icons.LEFT, "right" to Icons.RIGHT, "download" to Icons.DOWNLOAD)

    /**
     * Full HTML document. [style] / [script] name the page's own files in `assets/web/` (base CSS,
     * runtime and – with [viewer] – the photo viewer are added here). [dataAttrs] land escaped on
     * `<body>` and are the only channel from server to page scripts; [icons] fill `PB.icon(name)`.
     */
    fun page(
        assets: WebAssets,
        texts: WebTexts,
        title: String,
        body: String,
        style: String? = null,
        script: String? = null,
        bodyClass: String = "",
        dataAttrs: Map<String, String> = emptyMap(),
        icons: Map<String, String> = emptyMap(),
        viewer: Boolean = false
    ): String = buildString {
        append("<!doctype html><html lang=\"").append(texts.lang).append("\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">")
        append("<meta name=\"robots\" content=\"noindex\"><meta name=\"color-scheme\" content=\"dark\">")
        append("<meta name=\"theme-color\" content=\"#0a0c11\">")
        append("<link rel=\"icon\" type=\"image/png\" sizes=\"48x48\" href=\"").append(escapeHtml(assets.url("icon-48.png"))).append("\">")
        append("<link rel=\"icon\" type=\"image/png\" sizes=\"192x192\" href=\"").append(escapeHtml(assets.url("icon-192.png"))).append("\">")
        append("<link rel=\"apple-touch-icon\" href=\"").append(escapeHtml(assets.url("icon-180.png"))).append("\">")
        append("<link rel=\"manifest\" href=\"").append(MANIFEST_PATH).append("\"><meta name=\"apple-mobile-web-app-title\" content=\"Optibooth\">")
        append("<title>").append(escapeHtml(title)).append("</title>")
        val scripts = listOfNotNull(if (viewer) "viewer.js" else null, script)
        val styles = listOfNotNull("base.css", if (viewer) "viewer.css" else null, style)
        for (name in styles) append("<link rel=\"stylesheet\" href=\"").append(escapeHtml(assets.url(name))).append("\">")
        // Runtime in <head>: sets the `.js` class before first paint (hidden start states).
        append("<script src=\"").append(escapeHtml(assets.url("runtime.js"))).append("\"></script>")
        append("</head><body")
        if (bodyClass.isNotEmpty()) append(" class=\"").append(escapeHtml(bodyClass)).append('"')
        if (scripts.isNotEmpty()) append(" data-texts=\"").append(escapeHtml(texts.forScripts(scripts))).append('"')
        for ((k, v) in dataAttrs) append(" data-").append(k).append("=\"").append(escapeHtml(v)).append('"')
        append("><template id=\"pb-icons\">")
        val allIcons = BASE_ICONS + (if (viewer) VIEWER_ICONS else emptyMap()) + icons
        for ((name, svg) in allIcons) append("<i data-i=\"").append(escapeHtml(name)).append("\">").append(svg).append("</i>")
        append("</template><div class=\"aura\" aria-hidden=\"true\"></div>")
        append(body)
        for (name in scripts) append("<script src=\"").append(escapeHtml(assets.url(name))).append("\"></script>")
        append("</body></html>")
    }

    fun brand(label: String, icon: String = Icons.CAMERA): String =
        "<div class=\"brand\"><span class=\"brand-mark\">$icon</span><span class=\"brand-text\">${escapeHtml(label)}</span></div>"

    /** Friendly full-page error (expired link, feature switched off, …) for HTML entry points. */
    fun errorPage(assets: WebAssets, texts: WebTexts, icon: String, title: String, message: String, linkDead: Boolean = false): String = page(
        assets = assets,
        texts = texts,
        title = "Optibooth – $title",
        body = "<main class=\"wrap center\"><div class=\"err-ico pop\">$icon</div>" +
            "<h1 class=\"rise\" style=\"--d:1\">${escapeHtml(title)}</h1>" +
            "<p class=\"muted rise\" style=\"--d:2\">${escapeHtml(message)}</p></main>",
        style = "error.css",
        // Pages must not lead to this link again; one that is only switched off stays remembered.
        bodyClass = if (linkDead) "link-dead" else ""
    )

    /** Page without any further request, for peers that may load nothing else from the booth. */
    fun standalonePage(texts: WebTexts, title: String, message: String): String =
        "<!doctype html><html lang=\"${escapeHtml(texts.lang)}\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Optibooth – ${escapeHtml(title)}</title>" +
            "<style>body{margin:0;min-height:100vh;display:grid;place-content:center;text-align:center;padding:24px;box-sizing:border-box;" +
            "background:#0d0f13;color:#fff;font:16px/1.5 system-ui,sans-serif}h1{font-size:26px;margin:0 0 12px}p{max-width:340px;margin:0 auto;opacity:.75}</style>" +
            "</head><body><main><h1>${escapeHtml(title)}</h1><p>${escapeHtml(message)}</p></main></body></html>"

    object Icons {
        private fun svg(body: String, cls: String = ""): String =
            "<svg" + (if (cls.isNotEmpty()) " class=\"$cls\"" else "") +
                " viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\" " +
                "stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\">$body</svg>"

        val CAMERA = svg("<path d=\"M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z\"/><circle cx=\"12\" cy=\"13\" r=\"4\"/>")
        /** Shutter button with a signal arc: "trigger from afar". */
        val REMOTE = svg("<circle cx=\"12\" cy=\"14\" r=\"7\"/><circle cx=\"12\" cy=\"14\" r=\"3\"/><path d=\"M8 3.6a9 9 0 0 1 8 0\"/>")
        val DOWNLOAD = svg("<path d=\"M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4\"/><polyline points=\"7 10 12 15 17 10\"/><line x1=\"12\" y1=\"15\" x2=\"12\" y2=\"3\"/>")
        val SHARE = svg("<path d=\"M4 12v7a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7\"/><polyline points=\"16 6 12 2 8 6\"/><line x1=\"12\" y1=\"2\" x2=\"12\" y2=\"15\"/>")
        val GRID = svg("<rect x=\"3\" y=\"3\" width=\"7\" height=\"7\" rx=\"1.5\"/><rect x=\"14\" y=\"3\" width=\"7\" height=\"7\" rx=\"1.5\"/><rect x=\"3\" y=\"14\" width=\"7\" height=\"7\" rx=\"1.5\"/><rect x=\"14\" y=\"14\" width=\"7\" height=\"7\" rx=\"1.5\"/>")
        val COLLAGE = svg("<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"3\"/><path d=\"M12 3v18M12 12h9\"/>")
        val FACE = svg("<circle cx=\"12\" cy=\"12\" r=\"9\"/><path d=\"M8.5 14.5a4.5 4.5 0 0 0 7 0M9 9.5h.01M15 9.5h.01\"/>")
        val SUN = svg("<circle cx=\"12\" cy=\"12\" r=\"4\"/><path d=\"M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4\"/>")
        val QR = svg("<rect x=\"3\" y=\"3\" width=\"7\" height=\"7\" rx=\"1\"/><rect x=\"14\" y=\"3\" width=\"7\" height=\"7\" rx=\"1\"/><rect x=\"3\" y=\"14\" width=\"7\" height=\"7\" rx=\"1\"/><path d=\"M14 14h3v3M21 14v.01M14 21h.01M18 21h3v-3\"/>")
        val CLOSE = svg("<line x1=\"18\" y1=\"6\" x2=\"6\" y2=\"18\"/><line x1=\"6\" y1=\"6\" x2=\"18\" y2=\"18\"/>")
        val LEFT = svg("<polyline points=\"15 18 9 12 15 6\"/>")
        val RIGHT = svg("<polyline points=\"9 18 15 12 9 6\"/>")
        val UP = svg("<line x1=\"12\" y1=\"19\" x2=\"12\" y2=\"5\"/><polyline points=\"5 12 12 5 19 12\"/>")
        val EXPAND = svg("<polyline points=\"15 3 21 3 21 9\"/><polyline points=\"9 21 3 21 3 15\"/><line x1=\"21\" y1=\"3\" x2=\"14\" y2=\"10\"/><line x1=\"3\" y1=\"21\" x2=\"10\" y2=\"14\"/>")
        val CHECK = svg("<polyline points=\"20 6 9 17 4 12\"/>", "check")
        val CHECK_CIRCLE = svg("<path d=\"M22 11.1V12a10 10 0 1 1-5.9-9.1\"/><polyline points=\"22 4 12 14 9 11\"/>")
        val UPLOAD = svg("<path d=\"M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4\"/><polyline points=\"17 8 12 3 7 8\"/><line x1=\"12\" y1=\"3\" x2=\"12\" y2=\"15\"/>")
        val TRASH = svg("<polyline points=\"3 6 5 6 21 6\"/><path d=\"M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6\"/><path d=\"M10 11v6M14 11v6\"/><path d=\"M9 6V4a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2\"/>")
        val FRAME = svg("<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"3\"/><rect x=\"7\" y=\"7\" width=\"10\" height=\"10\" rx=\"1\"/>")
        val NO_FRAME = svg("<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"3\"/><line x1=\"4\" y1=\"20\" x2=\"20\" y2=\"4\"/>")
        val CHEVRON = svg("<polyline points=\"9 18 15 12 9 6\"/>", "chev")
        val CLOCK = svg("<circle cx=\"12\" cy=\"12\" r=\"10\"/><polyline points=\"12 6 12 12 16 14\"/>")
        val LOCK = svg("<rect x=\"3\" y=\"11\" width=\"18\" height=\"11\" rx=\"2\"/><path d=\"M7 11V7a5 5 0 0 1 10 0v4\"/>")
        val IMAGE_OFF = svg("<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"2\"/><circle cx=\"8.5\" cy=\"8.5\" r=\"1.5\"/><polyline points=\"21 15 16 10 5 21\"/><line x1=\"2\" y1=\"2\" x2=\"22\" y2=\"22\"/>")
        val ALERT = svg("<circle cx=\"12\" cy=\"12\" r=\"10\"/><line x1=\"12\" y1=\"8\" x2=\"12\" y2=\"12\"/><line x1=\"12\" y1=\"16\" x2=\"12.01\" y2=\"16\"/>")
        val APERTURE = svg("<circle cx=\"12\" cy=\"12\" r=\"10\"/><line x1=\"14.31\" y1=\"8\" x2=\"20.05\" y2=\"17.94\"/><line x1=\"9.69\" y1=\"8\" x2=\"21.17\" y2=\"8\"/><line x1=\"7.38\" y1=\"12\" x2=\"13.12\" y2=\"2.06\"/><line x1=\"9.69\" y1=\"16\" x2=\"3.95\" y2=\"6.06\"/><line x1=\"14.31\" y1=\"16\" x2=\"2.83\" y2=\"16\"/><line x1=\"16.62\" y1=\"12\" x2=\"10.88\" y2=\"21.94\"/>")
        /** Endless loop: boomerang clips. */
        val LOOP = svg("<path d=\"M12 12c-2-2.7-4-4-6-4a4 4 0 1 0 0 8c2 0 4-1.3 6-4zm0 0c2 2.7 4 4 6 4a4 4 0 1 0 0-8c-2 0-4 1.3-6 4z\"/>")
        val PAUSE = svg("<rect x=\"6\" y=\"4\" width=\"4\" height=\"16\" rx=\"1\"/><rect x=\"14\" y=\"4\" width=\"4\" height=\"16\" rx=\"1\"/>")
        val PLAY = svg("<polygon points=\"6 4 20 12 6 20 6 4\"/>")
        /** Finger holding a photo: long-press to save (iOS "Add to Photos"). */
        val HOLD = svg("<path d=\"M9 11V5.5a1.5 1.5 0 0 1 3 0V11\"/><path d=\"M12 10.5V9a1.5 1.5 0 0 1 3 0v2\"/><path d=\"M15 10.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-1a6 6 0 0 1-4.7-2.3L4 15.5a1.6 1.6 0 0 1 2.4-2.1L9 15\"/><path d=\"M5 4.5a4.5 4.5 0 0 1 8.4-1.9\" opacity=\".55\"/>")
        val PHOTOS = svg("<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"4\"/><circle cx=\"9\" cy=\"9\" r=\"2\"/><path d=\"M21 15l-5-5L5 21\"/>")
        val SPARKLES = svg("<path d=\"M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9z\"/><path d=\"M19 15l.9 2.1L22 18l-2.1.9L19 21l-.9-2.1L16 18l2.1-.9z\"/>")
    }

    const val MANIFEST_PATH = "/manifest.webmanifest"

    /** Home screen entry. No start_url: it opens the page it was made from, with the access in its link. */
    fun manifest(assets: WebAssets): String =
        """{"name":"Optibooth","short_name":"Optibooth","display":"standalone","background_color":"#0a0c11","theme_color":"#0a0c11","icons":[""" +
            listOf(192, 512).joinToString(",") { """{"src":"${assets.url("icon-$it.png")}","sizes":"${it}x$it","type":"image/png"}""" } + "]}"
}
