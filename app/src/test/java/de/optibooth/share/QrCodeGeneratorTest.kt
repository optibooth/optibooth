package de.optibooth.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun pixelsMatchMatrixWithQuietZone() {
        val url = "http://192.168.43.1:8080/share/IMG_20261212_0001.jpg?t=AbCdEfGhIjKlMnOpQrStUv"
        val matrix = QrCodeGenerator.encode(url, 280)
        assertEquals(280, matrix.width)
        val pixels = QrCodeGenerator.toPixels(matrix)
        assertEquals(matrix.width * matrix.height, pixels.size)
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            assertEquals(if (matrix[x, y]) black else white, pixels[y * matrix.width + x])
        }
        assertEquals("quiet zone corner must be white", white, pixels[0])
        // First dark module on the diagonal = top-left finder pattern, offset by the 2-module margin.
        val firstDark = (0 until matrix.width).first { matrix[it, it] }
        assertTrue("quiet zone present (firstDark=$firstDark)", firstDark >= 2)
    }
}
