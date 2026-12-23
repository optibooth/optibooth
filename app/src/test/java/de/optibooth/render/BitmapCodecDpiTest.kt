package de.optibooth.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BitmapCodecDpiTest {

    /**
     * Real JFIF 1.01 header as written by Android's JPEG encoder:
     * SOI, APP0, len=16, "JFIF\0", version 1.01, units=0 (aspect only), density 1x1, no thumbnail.
     */
    private fun jfifHeader(): ByteArray {
        val bytes = ByteArray(22)
        bytes[0] = 0xFF.toByte(); bytes[1] = 0xD8.toByte()           // SOI
        bytes[2] = 0xFF.toByte(); bytes[3] = 0xE0.toByte()           // APP0
        bytes[4] = 0x00; bytes[5] = 0x10                             // length = 16
        bytes[6] = 'J'.code.toByte(); bytes[7] = 'F'.code.toByte()
        bytes[8] = 'I'.code.toByte(); bytes[9] = 'F'.code.toByte()
        bytes[10] = 0x00                                             // null terminator
        bytes[11] = 0x01; bytes[12] = 0x01                           // version 1.01
        bytes[13] = 0x00                                             // units = 0 (no unit)
        bytes[14] = 0x00; bytes[15] = 0x01                           // Xdensity = 1
        bytes[16] = 0x00; bytes[17] = 0x01                           // Ydensity = 1
        bytes[18] = 0x00; bytes[19] = 0x00                           // thumbnail w/h
        bytes[20] = 0xFF.toByte(); bytes[21] = 0xD9.toByte()         // EOI (trailing data)
        return bytes
    }

    private fun u16(b: ByteArray, off: Int) = ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    @Test
    fun embedsPrintDpiAtSpecOffsets() {
        val patched = BitmapCodec.embedJpegDpi(jfifHeader(), 300)
        assertEquals("units must be dots/inch", 1, patched[13].toInt())
        assertEquals(300, u16(patched, 14))
        assertEquals(300, u16(patched, 16))
    }

    @Test
    fun keepsJfifVersionAndThumbnailUntouched() {
        val src = jfifHeader()
        val patched = BitmapCodec.embedJpegDpi(src, 300)
        // regression: the old implementation wrote units/density 2 bytes early and corrupted these
        assertEquals(0x01, patched[11].toInt())
        assertEquals(0x01, patched[12].toInt())
        assertArrayEquals(src.copyOfRange(18, src.size), patched.copyOfRange(18, patched.size))
        assertArrayEquals(src.copyOfRange(0, 11), patched.copyOfRange(0, 11))
    }

    @Test
    fun leavesNonJfifBytesUntouched() {
        val src = byteArrayOf(0x00, 0x11, 0x22, 0x33, 0x44)
        assertArrayEquals(src, BitmapCodec.embedJpegDpi(src, 300))
        val exifOnly = jfifHeader().also { it[3] = 0xE1.toByte() } // APP1 instead of APP0
        assertArrayEquals(exifOnly, BitmapCodec.embedJpegDpi(exifOnly, 300))
    }

    @Test
    fun handlesCustomDpiValues() {
        val patched = BitmapCodec.embedJpegDpi(jfifHeader(), 600)
        assertEquals(600, u16(patched, 14))
        assertEquals(600, u16(patched, 16))
    }

    @Test
    fun defaultDpiMatchesPrintConstant() {
        val patched = BitmapCodec.embedJpegDpi(jfifHeader())
        assertEquals(BitmapCodec.PRINT_DPI, u16(patched, 14))
    }

    @Test
    fun doesNotMutateInput() {
        val src = jfifHeader()
        val copy = src.copyOf()
        BitmapCodec.embedJpegDpi(src, 300)
        assertArrayEquals(copy, src)
    }
}
