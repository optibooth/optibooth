package de.optibooth.share

import android.content.res.AssetManager
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Static CSS/JS of the web pages (`app/src/main/assets/web/`), served under
 * `/static/<content-hash>/<name>`: the hash changes with the content, so responses are cached
 * forever (`immutable`), and since no page carries inline script the CSP allows `script-src 'self'` only.
 *
 * Only names in [NAMES] are ever opened (no path traversal into other assets).
 */
class WebAssets(private val source: (String) -> ByteArray?) {

    class Asset(val name: String, val bytes: ByteArray, val hash: String) {
        val path: String get() = "$PREFIX$hash/$name"
        val contentType: ContentType
            get() = if (name.endsWith(".png")) ContentType.Image.PNG
            else if (name.endsWith(".css")) ContentType.Text.CSS.withCharset(Charsets.UTF_8)
            else ContentType.Text.JavaScript.withCharset(Charsets.UTF_8)
    }

    private val loaded = ConcurrentHashMap<String, Asset>()

    fun get(name: String): Asset? {
        if (name !in NAMES) return null
        loaded[name]?.let { return it }
        val bytes = runCatching { source(name) }.getOrNull() ?: return null
        return loaded.getOrPut(name) { Asset(name, bytes, contentHash(bytes)) }
    }

    /** URL of [name] for pages; an unknown/missing asset yields a URL that answers 404. */
    fun url(name: String): String = get(name)?.path ?: "${PREFIX}missing/$name"

    private val texts = ConcurrentHashMap<String, WebTexts>()

    /** Page texts for a guest's `Accept-Language` header (never served as files themselves). */
    fun texts(acceptLanguage: String?): WebTexts {
        val lang = WebTexts.pickLanguage(acceptLanguage)
        return texts.getOrPut(lang) {
            val bytes = runCatching { source("i18n/$lang.json") }.getOrNull()
            WebTexts.parse(lang, bytes?.toString(Charsets.UTF_8) ?: "{}")
        }
    }

    companion object {
        const val PREFIX = "/static/"
        const val CACHE_CONTROL = "public, max-age=31536000, immutable"

        val NAMES = setOf(
            "base.css", "error.css", "viewer.css", "share.css", "gallery.css", "remote.css", "wall.css", "frames.css",
            "runtime.js", "viewer.js", "share.js", "gallery.js", "remote.js", "wall.js", "frames.js",
            "icon-48.png", "icon-180.png", "icon-192.png", "icon-512.png"
        )

        fun contentHash(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }

        /** Production: the APK's `assets/web/`. */
        fun fromAssetManager(assets: AssetManager) = WebAssets { name -> assets.open("web/$name").use { it.readBytes() } }

        /** JVM tests: the source tree (`app/src/main/assets/web`). */
        fun fromDirectory(dir: File) = WebAssets { name -> File(dir, name).takeIf(File::isFile)?.readBytes() }

        /** Fallback without a Context: APK entries are reachable through the app class loader. */
        fun fromClassLoader(loader: ClassLoader? = WebAssets::class.java.classLoader) =
            WebAssets { name -> loader?.getResourceAsStream("assets/web/$name")?.use { it.readBytes() } }
    }
}
