package de.optibooth.share

import kotlinx.serialization.json.Json

/**
 * Texts of the web pages in one language (`assets/web/i18n/<lang>.json`, flat keys, `{0}`
 * placeholders). `js.<script>.*` keys belong to that page script and travel to it on `<body>`.
 */
class WebTexts(val lang: String, private val texts: Map<String, String>) {

    /** Plain text; escape it (or use [html]) before it goes into markup. An unknown key shows itself. */
    operator fun get(key: String, vararg args: Any): String =
        args.foldIndexed(texts[key] ?: key) { i, text, arg -> text.replace("{$i}", arg.toString()) }

    fun html(key: String, vararg args: Any): String = WebUi.escapeHtml(get(key, *args))

    /** JSON of the texts the given page scripts (`share.js`, …) need, and nothing else. */
    fun forScripts(scripts: List<String>): String {
        val prefixes = scripts.map { "js.${it.removeSuffix(".js")}." }
        return Json.encodeToString(texts.filterKeys { key -> prefixes.any(key::startsWith) })
    }

    companion object {
        const val DEFAULT_LANGUAGE = "en"
        val LANGUAGES = listOf(DEFAULT_LANGUAGE, "de")

        /** Best supported language of an `Accept-Language` header; English if none matches. */
        fun pickLanguage(acceptLanguage: String?): String =
            acceptLanguage.orEmpty().split(',')
                .mapNotNull { part ->
                    val fields = part.trim().split(';')
                    val lang = fields[0].trim().substringBefore('-').lowercase().takeIf { it in LANGUAGES }
                    val quality = fields.drop(1).firstOrNull { it.trim().startsWith("q=") }
                        ?.substringAfter('=')?.trim()?.toDoubleOrNull() ?: 1.0
                    lang?.takeIf { quality > 0 }?.let { it to quality }
                }
                .maxByOrNull { it.second }?.first ?: DEFAULT_LANGUAGE

        fun parse(lang: String, json: String) = WebTexts(lang, Json.decodeFromString<Map<String, String>>(json))
    }
}
