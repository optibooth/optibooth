package de.optibooth.render.frame

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.SAXParseException
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Makes uploaded SVG frames inert before they are stored (and later served by the operator
 * frame preview). XML-based, not regex-based: the document is parsed (no DTD, no entities),
 * rebuilt from an allowlist and re-serialized.
 *
 * Kept: SVG drawing elements, gradients, patterns, masks, filters, text, `<style>` without
 * external references, local (`#id`) and inline raster (`data:image/png|jpeg|gif|webp`) hrefs.
 * Dropped: `<script>`, `<foreignObject>`, SMIL animation (`<set>` can rewrite hrefs), any element
 * outside the SVG namespace prefix, `on*` handlers, external/`javascript:` hrefs and `url(…)`
 * references, editor metadata attributes (`inkscape:*`, `sodipodi:*`), comments and PIs.
 *
 * Template placeholders (`{{FRAME_TEXT}}`, …, see [SvgFrameTemplates]) survive unchanged.
 */
internal object SvgSanitizer {

    private val ALLOWED_ELEMENTS = setOf(
        "svg", "g", "defs", "use", "symbol", "switch", "a", "view",
        "path", "rect", "circle", "ellipse", "line", "polyline", "polygon",
        "text", "tspan", "textPath", "tref",
        "linearGradient", "radialGradient", "stop", "solidColor", "pattern", "clipPath", "mask", "marker",
        "image", "style", "title", "desc", "metadata",
        "filter", "feBlend", "feColorMatrix", "feComponentTransfer", "feComposite", "feConvolveMatrix",
        "feDiffuseLighting", "feDisplacementMap", "feDistantLight", "feDropShadow", "feFlood",
        "feFuncA", "feFuncB", "feFuncG", "feFuncR", "feGaussianBlur", "feImage", "feMerge", "feMergeNode",
        "feMorphology", "feOffset", "fePointLight", "feSpecularLighting", "feSpotLight", "feTile", "feTurbulence"
    )

    /** Prefixed attributes that keep their meaning (all other prefixes are editor metadata). */
    private val ALLOWED_PREFIXED_ATTRS = setOf("xlink:href", "xml:space", "xml:lang")

    private val SAFE_DATA_IMAGE = Regex("^data:image/(png|jpe?g|gif|webp);base64,[a-z0-9+/=\\s]*$", RegexOption.IGNORE_CASE)
    private val URL_REF = Regex("url\\(\\s*(['\"]?)(.*?)\\1\\s*\\)", RegexOption.IGNORE_CASE)
    private val CSS_FORBIDDEN = listOf("@import", "expression(", "-moz-binding", "behavior:", "javascript:")

    /** Sanitized document, or null if [svg] is not a well-formed SVG document. */
    fun sanitize(svg: String): String? {
        val doc = runCatching { parser().parse(svg.byteInputStream(Charsets.UTF_8)) }.getOrNull() ?: return null
        val root = doc.documentElement ?: return null
        if (elementName(root.tagName) != "svg") return null
        val out = StringBuilder(svg.length)
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        writeElement(root, out)
        return out.toString()
    }

    private fun parser() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isValidating = false
        isExpandEntityReferences = false
        isIgnoringComments = true
        isCoalescing = true
        // Best effort per platform (Android's parser rejects unknown features); DOCTYPE is also
        // refused up front by ImportLimits.rejectSvg.
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    }.newDocumentBuilder().apply {
        setErrorHandler(object : ErrorHandler {
            override fun warning(e: SAXParseException) = Unit
            override fun error(e: SAXParseException) = throw e
            override fun fatalError(e: SAXParseException) = throw e
        })
        setEntityResolver { _, _ -> throw SAXParseException("external entities are not allowed", null) }
    }

    /** Local SVG element name, or null for elements outside the (default or `svg:`) SVG namespace. */
    private fun elementName(tag: String): String? {
        val prefix = tag.substringBefore(':', "")
        if (prefix.isNotEmpty() && prefix != "svg") return null
        return tag.substringAfter(':')
    }

    private fun writeElement(el: Element, out: StringBuilder) {
        val name = elementName(el.tagName) ?: return
        if (name !in ALLOWED_ELEMENTS) return
        if (name == "style" && !isSafeCss(el.textContent.orEmpty())) return
        out.append('<').append(el.tagName)
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            val attrName = attr.nodeName
            val value = attr.nodeValue.orEmpty()
            if (isSafeAttribute(attrName, value)) {
                out.append(' ').append(attrName).append("=\"").append(escapeAttr(value)).append('"')
            }
        }
        val children = el.childNodes
        if (children.length == 0) {
            out.append("/>")
            return
        }
        out.append('>')
        for (i in 0 until children.length) {
            val child = children.item(i)
            when (child.nodeType) {
                Node.ELEMENT_NODE -> writeElement(child as Element, out)
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> out.append(escapeText(child.nodeValue.orEmpty()))
                // Comments, processing instructions and entity references are dropped.
            }
        }
        out.append("</").append(el.tagName).append('>')
    }

    private fun isSafeAttribute(name: String, value: String): Boolean {
        val lower = name.lowercase()
        if (lower == "xmlns" || lower.startsWith("xmlns:")) return true
        if (':' in name && lower !in ALLOWED_PREFIXED_ATTRS) return false
        if (lower.startsWith("on")) return false
        val compact = value.filterNot { it.isWhitespace() || it.isISOControl() }.lowercase()
        if ("javascript:" in compact || "vbscript:" in compact) return false
        if (lower == "href" || lower == "xlink:href") return isSafeHref(value)
        if (lower == "style" && !isSafeCss(value)) return false
        return URL_REF.findAll(value).all { it.groupValues[2].trim().startsWith("#") }
    }

    private fun isSafeHref(value: String): Boolean {
        val v = value.trim()
        return v.startsWith("#") || SAFE_DATA_IMAGE.matches(v)
    }

    private fun isSafeCss(css: String): Boolean {
        val compact = css.filterNot { it.isWhitespace() }.lowercase()
        if (CSS_FORBIDDEN.any { it in compact }) return false
        return URL_REF.findAll(css).all {
            val target = it.groupValues[2].trim()
            target.startsWith("#") || SAFE_DATA_IMAGE.matches(target)
        }
    }

    private fun escapeText(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            else -> append(c)
        }
    }

    private fun escapeAttr(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\n' -> append("&#10;")
            '\r' -> append("&#13;")
            '\t' -> append("&#9;")
            else -> append(c)
        }
    }
}
