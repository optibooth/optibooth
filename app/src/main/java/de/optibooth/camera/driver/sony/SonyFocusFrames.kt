package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusArea
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Focus frames the body sends along with every live-view image (protocol 300): the small squares
 * it shows on its own screen. Layout as read by AlphaWire (github.com/watsonmw/alphawire).
 */
internal object SonyFocusFrames {
    private const val OFFSET_FIELD = 8
    private const val HEADER_BYTES = 16
    /** Version and reserved fields before the count of the reserved array. */
    private const val RESERVED_COUNT_AT = 48
    private const val ENTRY_BYTES = 24
    private const val STATE_FOCUSED = 2
    /** More than any body has: the data is something else. */
    private const val MAX_FRAMES = 1024

    /** Areas in focus; empty if there are none or [liveView] holds no readable focus data. */
    fun focused(liveView: ByteArray): List<FocusArea> {
        if (liveView.size < HEADER_BYTES) return emptyList()
        val buf = ByteBuffer.wrap(liveView).order(ByteOrder.LITTLE_ENDIAN)
        val start = buf.getInt(OFFSET_FIELD)
        val size = buf.getInt(OFFSET_FIELD + 4)
        if (start < HEADER_BYTES || size <= 0 || start.toLong() + size > liveView.size) return emptyList()
        val end = start + size

        val reservedAt = start + RESERVED_COUNT_AT
        if (reservedAt + 8 > end) return emptyList()
        val focusAt = reservedAt + 8 + buf.uShort(reservedAt) * ENTRY_BYTES
        if (focusAt + 16 > end) return emptyList()
        val xMax = buf.getInt(focusAt)
        val yMax = buf.getInt(focusAt + 4)
        val count = buf.uShort(focusAt + 8)
        val first = focusAt + 16
        if (xMax <= 0 || yMax <= 0 || count > MAX_FRAMES || first + count * ENTRY_BYTES > end) return emptyList()

        return (0 until count).mapNotNull { i ->
            val at = first + i * ENTRY_BYTES
            if (buf.uShort(at + 2) != STATE_FOCUSED) return@mapNotNull null
            val x = buf.getInt(at + 8) / xMax.toFloat()
            val y = buf.getInt(at + 12) / yMax.toFloat()
            val w = buf.getInt(at + 16) / xMax.toFloat()
            val h = buf.getInt(at + 20) / yMax.toFloat()
            FocusArea(x, y, w, h).takeIf { x in 0f..1f && y in 0f..1f && w in 0f..1f && h in 0f..1f }
        }
    }

    private fun ByteBuffer.uShort(at: Int) = getShort(at).toInt() and 0xFFFF
}
