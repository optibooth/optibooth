package de.optibooth.share

/**
 * Reads pixel dimensions from PNG / JPEG / WebP headers without decoding the image.
 *
 * Pure Kotlin (no android.graphics) so uploads can be screened for decompression bombs
 * before any bitmap allocation happens, and so the logic is unit-testable on the JVM.
 */
internal object ImageHeaderParser {

    data class Dimensions(val width: Int, val height: Int) {
        val pixels: Long get() = width.toLong() * height.toLong()
    }

    const val MAX_SIDE_PX = 10_000
    const val MAX_PIXELS = 40_000_000L

    fun readDimensions(bytes: ByteArray): Dimensions? = when {
        isPng(bytes) -> readPng(bytes)
        isJpeg(bytes) -> readJpeg(bytes)
        isWebp(bytes) -> readWebp(bytes)
        else -> null
    }?.takeIf { it.width > 0 && it.height > 0 }

    fun exceedsLimits(d: Dimensions): Boolean =
        d.width > MAX_SIDE_PX || d.height > MAX_SIDE_PX || d.pixels > MAX_PIXELS

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    private fun be16(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)

    private fun le16(b: ByteArray, i: Int): Int = u8(b, i) or (u8(b, i + 1) shl 8)

    private fun le24(b: ByteArray, i: Int): Int = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16)

    private fun be32(b: ByteArray, i: Int): Long =
        (u8(b, i).toLong() shl 24) or (u8(b, i + 1).toLong() shl 16) or
            (u8(b, i + 2).toLong() shl 8) or u8(b, i + 3).toLong()

    private fun ascii(b: ByteArray, i: Int, s: String): Boolean =
        b.size >= i + s.length && s.indices.all { u8(b, i + it) == s[it].code }

    private val PNG_SIGNATURE = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun isPng(b: ByteArray): Boolean =
        b.size >= 8 && PNG_SIGNATURE.indices.all { u8(b, it) == PNG_SIGNATURE[it] }

    private fun isJpeg(b: ByteArray): Boolean =
        b.size >= 3 && u8(b, 0) == 0xFF && u8(b, 1) == 0xD8 && u8(b, 2) == 0xFF

    private fun isWebp(b: ByteArray): Boolean = ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP")

    /** IHDR must be the first chunk: width/height are big-endian u32 at offsets 16 and 20. */
    private fun readPng(b: ByteArray): Dimensions? {
        if (b.size < 24 || !ascii(b, 12, "IHDR")) return null
        val w = be32(b, 16)
        val h = be32(b, 20)
        if (w > Int.MAX_VALUE || h > Int.MAX_VALUE) return Dimensions(Int.MAX_VALUE, Int.MAX_VALUE)
        return Dimensions(w.toInt(), h.toInt())
    }

    /** Walks marker segments until the first SOFn (baseline, progressive, lossless, arithmetic). */
    private fun readJpeg(b: ByteArray): Dimensions? {
        var i = 2
        while (i < b.size) {
            if (u8(b, i) != 0xFF) return null
            while (i < b.size && u8(b, i) == 0xFF) i++ // fill bytes
            if (i >= b.size) return null
            val marker = u8(b, i)
            i++
            when {
                marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7 -> continue // no payload
                marker == 0xD9 || marker == 0xDA -> return null // EOI / SOS before any SOF
            }
            if (i + 2 > b.size) return null
            val len = be16(b, i)
            if (len < 2) return null
            val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isSof) {
                if (i + 7 > b.size) return null
                val h = be16(b, i + 3)
                val w = be16(b, i + 5)
                return Dimensions(w, h)
            }
            i += len
        }
        return null
    }

    private fun readWebp(b: ByteArray): Dimensions? {
        if (b.size < 30) return null
        return when {
            ascii(b, 12, "VP8 ") -> {
                // 3-byte frame tag, then start code 9D 01 2A, then 14-bit LE width/height.
                if (u8(b, 23) != 0x9D || u8(b, 24) != 0x01 || u8(b, 25) != 0x2A) return null
                Dimensions(le16(b, 26) and 0x3FFF, le16(b, 28) and 0x3FFF)
            }
            ascii(b, 12, "VP8L") -> {
                if (u8(b, 20) != 0x2F) return null
                val bits = u8(b, 21).toLong() or (u8(b, 22).toLong() shl 8) or
                    (u8(b, 23).toLong() shl 16) or (u8(b, 24).toLong() shl 24)
                val w = (bits and 0x3FFF).toInt() + 1
                val h = ((bits shr 14) and 0x3FFF).toInt() + 1
                Dimensions(w, h)
            }
            ascii(b, 12, "VP8X") -> Dimensions(le24(b, 24) + 1, le24(b, 27) + 1)
            else -> null
        }
    }
}
