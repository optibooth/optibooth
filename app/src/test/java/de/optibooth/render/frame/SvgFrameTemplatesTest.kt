package de.optibooth.render.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SvgFrameTemplatesTest {

    @Test
    fun resolveSubstitutesTextAccentAndTextColor() {
        val xml = """<svg><text fill="{{TEXT_COLOR}}">{{FRAME_TEXT}}</text><rect stroke="{{ACCENT}}"/></svg>"""
        val out = SvgFrameTemplates.resolve(
            xml,
            frameText = "Frohe Fest 2026",
            accentHex = "#D4AF37",
            textColorHex = "#FFFFFF"
        )
        assertTrue(out.contains("""fill="#FFFFFF""""))
        assertTrue(out.contains(">Frohe Fest 2026<"))
        assertTrue(out.contains("""stroke="#D4AF37""""))
    }

    @Test
    fun resolveEscapesXmlEntitiesInFrameText() {
        val xml = "<svg><text>{{FRAME_TEXT}}</text></svg>"
        val out = SvgFrameTemplates.resolve(xml, "Tom & Lisa <3 'Xmas'", "#E8CFA0", "#E8CFA0")
        assertTrue("ampersand escaped", out.contains("Tom &amp; Lisa"))
        assertTrue("angle escaped", out.contains("&lt;3"))
        assertTrue("apostrophe escaped", out.contains("&apos;Xmas&apos;"))
        assertTrue("original raw text absent", !out.contains("Tom & Lisa <3"))
    }

    @Test
    fun resolveTrimsFrameText() {
        val out = SvgFrameTemplates.resolve("<svg>{{FRAME_TEXT}}</svg>", "   edge   ", "#E8CFA0", "#E8CFA0")
        assertTrue(out.contains(">edge<"))
    }

    @Test
    fun sanitizeHexAcceptsValidAndRejectsInvalid() {
        assertEquals("#A1B2C3", SvgFrameTemplates.sanitizeHex("#A1B2C3", "#000000"))
        assertEquals("#AABBCCDD", SvgFrameTemplates.sanitizeHex("#AABBCCDD", "#000000"))
        assertEquals("#000000", SvgFrameTemplates.sanitizeHex("red", "#000000"))
        assertEquals("#000000", SvgFrameTemplates.sanitizeHex("#XYZ123", "#000000"))
        assertEquals("#000000", SvgFrameTemplates.sanitizeHex("#FFF", "#000000"))
        assertEquals("#000000", SvgFrameTemplates.sanitizeHex("javascript:alert()", "#000000"))
    }

    @Test
    fun colorIntToHexDropsAlphaAndPadsBytes() {
        assertEquals("#000000", SvgFrameTemplates.colorIntToHex(0xFF000000.toInt()))
        assertEquals("#FFFFFF", SvgFrameTemplates.colorIntToHex(0xFFFFFFFF.toInt()))
        assertEquals("#E8CFA0", SvgFrameTemplates.colorIntToHex(0xFFE8CFA0.toInt()))
        assertEquals("#010203", SvgFrameTemplates.colorIntToHex(0xFF010203.toInt()))
    }

    @Test
    fun resolveFallsBackToDefaultOnInvalidColors() {
        val xml = """<svg stroke="{{ACCENT}}" fill="{{TEXT_COLOR}}"/>"""
        val out = SvgFrameTemplates.resolve(xml, "", "not-a-color", "#NotHex")
        assertTrue(out.contains("""stroke="${SvgFrameTemplates.DEFAULT_ACCENT}""""))
        assertTrue(out.contains("""fill="${SvgFrameTemplates.DEFAULT_TEXT_COLOR}""""))
    }
}
