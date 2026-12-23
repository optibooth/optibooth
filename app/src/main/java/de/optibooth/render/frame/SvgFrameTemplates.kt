package de.optibooth.render.frame

/**
 * Placeholder substitution helpers for user-uploaded vector (SVG) frames.
 *
 * Uploaded SVGs must stay within the SVG 1.1 subset supported by AndroidSVG 1.4
 * (no SMIL animation, no CSS variables). Optional placeholders (`{{FRAME_TEXT}}`,
 * `{{ACCENT}}`, `{{TEXT_COLOR}}`) are resolved via [resolve] before parsing.
 */
object SvgFrameTemplates {

    const val DEFAULT_ACCENT = "#E8CFA0"
    const val DEFAULT_TEXT_COLOR = "#E8CFA0"

    private const val PLACEHOLDER_TEXT = "{{FRAME_TEXT}}"
    private const val PLACEHOLDER_ACCENT = "{{ACCENT}}"
    private const val PLACEHOLDER_TEXT_COLOR = "{{TEXT_COLOR}}"

    private val hexPattern = Regex("^#(?:[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    /**
     * Substitutes all supported placeholders in [xml]. Values are sanitized:
     * free text is XML-escaped and colors fall back to the design default when
     * the input is not a plain `#RRGGBB(AA)` string.
     */
    fun resolve(
        xml: String,
        frameText: String,
        accentHex: String = DEFAULT_ACCENT,
        textColorHex: String = DEFAULT_TEXT_COLOR
    ): String {
        val safeText = escapeXml(frameText.trim())
        val safeAccent = sanitizeHex(accentHex, DEFAULT_ACCENT)
        val safeTextColor = sanitizeHex(textColorHex, DEFAULT_TEXT_COLOR)
        return xml
            .replace(PLACEHOLDER_TEXT, safeText)
            .replace(PLACEHOLDER_ACCENT, safeAccent)
            .replace(PLACEHOLDER_TEXT_COLOR, safeTextColor)
    }

    fun sanitizeHex(input: String, fallback: String): String {
        val trimmed = input.trim()
        return if (hexPattern.matches(trimmed)) trimmed else fallback
    }

    /** Converts an ARGB int (Android Color.*) to `#RRGGBB`. */
    fun colorIntToHex(argb: Int): String {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return "#%02X%02X%02X".format(r, g, b)
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
