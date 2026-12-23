package de.optibooth.render.frame

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class SvgSanitizerTest {

    private fun clean(svg: String): String {
        val out = SvgSanitizer.sanitize(svg)
        assertNotNull("sanitizer rejected a valid SVG", out)
        return out!!
    }

    private fun assertWellFormed(xml: String) {
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
    }

    @Test
    fun keepsDrawingContentGradientsTextAndPlaceholders() {
        val svg = """<?xml version="1.0"?>
<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 300 200">
  <defs><linearGradient id="g"><stop offset="0" stop-color="{{ACCENT}}"/></linearGradient></defs>
  <style>.t{fill:#fff} g > rect{stroke:url(#g)}</style>
  <rect width="300" height="200" fill="url(#g)" style="opacity:.5"/>
  <use xlink:href="#g"/>
  <image href="data:image/png;base64,iVBORw0KGgo=" width="10" height="10"/>
  <text class="t" x="10" y="190">{{FRAME_TEXT}} &amp; Co</text>
</svg>"""
        val out = clean(svg)
        assertWellFormed(out)
        for (kept in listOf(
            "viewBox=\"0 0 300 200\"", "xmlns=\"http://www.w3.org/2000/svg\"", "stop-color=\"{{ACCENT}}\"",
            "fill=\"url(#g)\"", "style=\"opacity:.5\"", "xlink:href=\"#g\"", "data:image/png;base64,",
            "{{FRAME_TEXT}} &amp; Co", "g &gt; rect"
        )) assertTrue("kept: $kept\n$out", out.contains(kept))
    }

    @Test
    fun stripsScriptsHandlersForeignObjectsAnimationAndExternalRefs() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
     xmlns:inkscape="http://www.inkscape.org/namespaces/inkscape" onload="alert(1)" inkscape:version="1.3">
  <script>alert(1)</script>
  <svg:script xmlns:svg="http://www.w3.org/2000/svg">alert(2)</svg:script>
  <foreignObject><body xmlns="http://www.w3.org/1999/xhtml"><iframe src="http://evil"/></body></foreignObject>
  <a href="javascript:alert(3)"><rect width="1" height="1" OnClick="x()"/></a>
  <a xlink:href=" java&#x09;script:alert(4)"><circle r="1"/></a>
  <image href="http://tracker.example/p.png"/>
  <use xlink:href="https://evil.example/s.svg#x"/>
  <image href="data:image/svg+xml;base64,PHN2Zz4="/>
  <set attributeName="href" to="javascript:alert(5)"/>
  <animate attributeName="xlink:href" values="javascript:alert(6)"/>
  <rect fill="url(http://evil.example/#g)" width="2" height="2"/>
  <rect style="fill:url(https://evil.example/x)" width="3" height="3"/>
  <style>@import url(http://evil.example/x.css);</style>
  <html:script xmlns:html="http://www.w3.org/1999/xhtml">alert(7)</html:script>
  <!-- comment --><?php echo 1; ?>
</svg>"""
        val out = clean(svg)
        assertWellFormed(out)
        val lower = out.lowercase()
        for (gone in listOf(
            "<script", "script>", "alert", "foreignobject", "iframe", "onload", "onclick", "javascript",
            "http://evil", "https://evil", "tracker.example", "svg+xml", "<set", "<animate", "@import",
            "inkscape:version", "comment", "<?php"
        )) assertFalse("must strip '$gone':\n$out", lower.contains(gone))
        // Harmless shapes inside stripped links/attributes survive.
        assertTrue(out, out.contains("<circle r=\"1\"/>"))
        assertTrue(out, out.contains("width=\"2\""))
    }

    @Test
    fun rejectsNonSvgAndMalformedDocuments() {
        assertNull(SvgSanitizer.sanitize("<html><script>alert(1)</script></html>"))
        assertNull(SvgSanitizer.sanitize("<svg><rect></svg>"))
        assertNull(SvgSanitizer.sanitize("not xml"))
        assertNull(
            "DOCTYPE/entities never parsed",
            SvgSanitizer.sanitize("""<?xml version="1.0"?><!DOCTYPE svg [<!ENTITY x SYSTEM "file:///etc/passwd">]><svg>&x;</svg>""")
        )
    }
}
