package de.optibooth.share

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrCodeGenerator {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** ECC level M (~15 % recovery) and a 2-module quiet zone: robust scanning off glossy tablet screens. */
    private val HINTS = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 2,
        EncodeHintType.CHARACTER_SET to "UTF-8"
    )

    fun generate(content: String, sizePx: Int = 320): Bitmap? {
        return runCatching {
            val matrix = encode(content, sizePx)
            val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
            bmp.setPixels(toPixels(matrix), 0, matrix.width, 0, 0, matrix.width, matrix.height)
            bmp
        }.getOrNull()
    }

    /** For web pages: sharp at every size, no extra request. */
    fun svg(content: String): String {
        val matrix = encode(content, sizePx = 0) // smallest size = one unit per module
        val path = buildString {
            for (y in 0 until matrix.height) {
                var x = 0
                while (x < matrix.width) {
                    if (!matrix[x, y]) { x++; continue }
                    val start = x
                    while (x < matrix.width && matrix[x, y]) x++
                    append("M$start ${y}h${x - start}v1h-${x - start}z")
                }
            }
        }
        return "<svg viewBox=\"0 0 ${matrix.width} ${matrix.height}\" shape-rendering=\"crispEdges\" aria-hidden=\"true\"><path d=\"$path\"/></svg>"
    }

    internal fun encode(content: String, sizePx: Int): BitMatrix =
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, HINTS)

    /** Row-major ARGB pixels for a single [Bitmap.setPixels] call. */
    internal fun toPixels(matrix: BitMatrix): IntArray {
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix[x, y]) BLACK else WHITE
            }
        }
        return pixels
    }
}
