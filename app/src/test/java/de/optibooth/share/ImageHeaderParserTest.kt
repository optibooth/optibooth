package de.optibooth.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageHeaderParserTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    private fun le32(v: Int) = bytes(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF, (v ushr 24) and 0xFF)

    private fun riff(chunk: String, payload: ByteArray): ByteArray {
        val body = ascii("WEBP") + ascii(chunk) + le32(payload.size) + payload
        return ascii("RIFF") + le32(body.size) + body
    }

    private fun jpeg(sofMarker: Int, w: Int, h: Int, withApp0: Boolean = true): ByteArray {
        val soi = bytes(0xFF, 0xD8)
        val app0 = if (withApp0) bytes(0xFF, 0xE0, 0x00, 0x10) + ascii("JFIF") + ByteArray(10) else ByteArray(0)
        val dqt = bytes(0xFF, 0xDB, 0x00, 0x04, 0x00, 0x01)
        val sof = bytes(0xFF, sofMarker, 0x00, 0x11, 0x08, h ushr 8, h and 0xFF, w ushr 8, w and 0xFF, 0x03) + ByteArray(9)
        val sos = bytes(0xFF, 0xDA, 0x00, 0x02)
        return soi + app0 + dqt + sof + sos
    }

    @Test
    fun png() {
        assertEquals(ImageHeaderParser.Dimensions(3000, 2000), ImageHeaderParser.readDimensions(LocalPhotoServerTest.png(3000, 2000)))
    }

    @Test
    fun pngWithHugeU32IsClampedAndRejected() {
        val d = ImageHeaderParser.readDimensions(LocalPhotoServerTest.png(-1, -1))!! // 0xFFFFFFFF
        assertTrue(ImageHeaderParser.exceedsLimits(d))
    }

    @Test
    fun jpegBaselineAndProgressive() {
        assertEquals(ImageHeaderParser.Dimensions(4000, 3000), ImageHeaderParser.readDimensions(jpeg(0xC0, 4000, 3000)))
        assertEquals(ImageHeaderParser.Dimensions(640, 480), ImageHeaderParser.readDimensions(jpeg(0xC2, 640, 480, withApp0 = false)))
    }

    @Test
    fun jpegWithoutSofBeforeScanIsRejected() {
        val noSof = bytes(0xFF, 0xD8, 0xFF, 0xDA, 0x00, 0x02, 0x00, 0x00)
        assertNull(ImageHeaderParser.readDimensions(noSof))
        // DHT (C4) must not be mistaken for a SOF segment.
        val dhtOnly = bytes(0xFF, 0xD8, 0xFF, 0xC4, 0x00, 0x07, 0x00, 0x10, 0x00, 0x10, 0x00)
        assertNull(ImageHeaderParser.readDimensions(dhtOnly))
    }

    @Test
    fun webpLossy() {
        // frame tag (3) + start code 9D 01 2A + width 1920 + height 1080 (14 bit LE).
        val payload = bytes(0x00, 0x00, 0x00, 0x9D, 0x01, 0x2A, 1920 and 0xFF, 1920 ushr 8, 1080 and 0xFF, 1080 ushr 8)
        assertEquals(ImageHeaderParser.Dimensions(1920, 1080), ImageHeaderParser.readDimensions(riff("VP8 ", payload)))
    }

    @Test
    fun webpLossless() {
        val w = 1000
        val h = 700
        val bits = (w - 1) or ((h - 1) shl 14)
        val payload = bytes(0x2F) + le32(bits) + ByteArray(5)
        assertEquals(ImageHeaderParser.Dimensions(w, h), ImageHeaderParser.readDimensions(riff("VP8L", payload)))
    }

    @Test
    fun webpExtendedBomb() {
        val w = 16_383 * 2
        val h = 16_383 * 2
        val payload = ByteArray(4) + bytes((w - 1) and 0xFF, ((w - 1) ushr 8) and 0xFF, ((w - 1) ushr 16) and 0xFF) +
            bytes((h - 1) and 0xFF, ((h - 1) ushr 8) and 0xFF, ((h - 1) ushr 16) and 0xFF)
        val d = ImageHeaderParser.readDimensions(riff("VP8X", payload))!!
        assertEquals(w, d.width)
        assertTrue(ImageHeaderParser.exceedsLimits(d))
    }

    @Test
    fun limits() {
        assertFalse(ImageHeaderParser.exceedsLimits(ImageHeaderParser.Dimensions(10_000, 4_000)))
        assertTrue(ImageHeaderParser.exceedsLimits(ImageHeaderParser.Dimensions(10_001, 10)))
        assertTrue(ImageHeaderParser.exceedsLimits(ImageHeaderParser.Dimensions(10, 10_001)))
        assertTrue(ImageHeaderParser.exceedsLimits(ImageHeaderParser.Dimensions(8_000, 6_000)))
        assertTrue(ImageHeaderParser.exceedsLimits(ImageHeaderParser.Dimensions(20_000, 20_000)))
    }

    @Test
    fun garbageAndTruncatedInputs() {
        assertNull(ImageHeaderParser.readDimensions(ByteArray(0)))
        assertNull(ImageHeaderParser.readDimensions(ByteArray(64) { 7 }))
        assertNull(ImageHeaderParser.readDimensions(LocalPhotoServerTest.png(10, 10).copyOf(20)))
        assertNull(ImageHeaderParser.readDimensions(jpeg(0xC0, 10, 10).copyOf(30)))
        assertNull(ImageHeaderParser.readDimensions(LocalPhotoServerTest.png(0, 10)))
    }
}
