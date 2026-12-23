package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusArea
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What the body recognizes and focuses on, sent along with every live-view image (protocol 300).
 * Layout: AlphaWire (github.com/watsonmw/alphawire) for the focus frames, recorded from an
 * ILCE-7M4 (firmware 6.01) for the faces.
 */
internal class SonyFocusFrames private constructor(focused: List<FocusArea>, faces: List<Face>) {
    private class Face(val area: FocusArea, val target: Boolean, val focused: Boolean)

    /** Faces the body follows: the one it will focus on, or all it sees if it has not chosen yet. */
    val faces: List<FocusArea> = faces.filter { it.target }.ifEmpty { faces }.map { it.area }

    /** What is sharp right now: the face (or eye), else the part of the picture. Empty if nothing is. */
    val inFocus: List<FocusArea> = faces.filter { it.focused }.map { it.area }.ifEmpty { listOfNotNull(FocusArea.around(focused)) }

    companion object {
        private val NONE = SonyFocusFrames(emptyList(), emptyList())
        private const val OFFSET_FIELD = 8
        private const val HEADER_BYTES = 16
        /** Version and reserved fields before the count of the reserved array. */
        private const val RESERVED_COUNT_AT = 48
        private const val ENTRY_BYTES = 24
        private const val STATE_FOCUSED = 2
        private const val TYPE_TARGET_FACE = 2
        /** More than any body has: the data is something else. */
        private const val MAX_FRAMES = 1024

        /** Never fails: a live view without readable focus data has no frames. */
        fun parse(liveView: ByteArray): SonyFocusFrames {
            if (liveView.size < HEADER_BYTES) return NONE
            val buf = ByteBuffer.wrap(liveView).order(ByteOrder.LITTLE_ENDIAN)
            val start = buf.getInt(OFFSET_FIELD)
            val size = buf.getInt(OFFSET_FIELD + 4)
            if (start < HEADER_BYTES || size <= 0 || start.toLong() + size > liveView.size) return NONE
            val reservedAt = start + RESERVED_COUNT_AT
            if (reservedAt + 8 > start + size) return NONE

            val sections = Sections(buf, reservedAt + 8 + buf.uShort(reservedAt) * ENTRY_BYTES, start + size)
            val focus = sections.next()
            val faces = sections.next()
            return SonyFocusFrames(
                focused = focus.filter { it.state == STATE_FOCUSED }.map { it.area },
                faces = faces.map { Face(it.area, target = it.type == TYPE_TARGET_FACE, focused = it.state == STATE_FOCUSED) }
            )
        }

        private class Entry(val type: Int, val state: Int, val area: FocusArea)

        /** Sections follow each other: coordinate range, number of entries, entries. */
        private class Sections(private val buf: ByteBuffer, private var at: Int, private val end: Int) {
            fun next(): List<Entry> {
                if (at + 16 > end) return emptyList()
                val xMax = buf.getInt(at)
                val yMax = buf.getInt(at + 4)
                val count = buf.uShort(at + 8)
                val first = at + 16
                if (xMax <= 0 || yMax <= 0 || count > MAX_FRAMES || first + count * ENTRY_BYTES > end) {
                    at = end // whatever follows cannot be located
                    return emptyList()
                }
                at = first + count * ENTRY_BYTES
                return (0 until count).mapNotNull { i ->
                    val e = first + i * ENTRY_BYTES
                    val x = buf.getInt(e + 8) / xMax.toFloat()
                    val y = buf.getInt(e + 12) / yMax.toFloat()
                    val h = buf.getInt(e + 16) / yMax.toFloat() // height first: faces are square then
                    val w = buf.getInt(e + 20) / xMax.toFloat()
                    if (x !in 0f..1f || y !in 0f..1f || w !in 0f..1f || h !in 0f..1f) return@mapNotNull null
                    Entry(buf.uShort(e), buf.uShort(e + 2), FocusArea(x, y, w, h))
                }
            }
        }

        private fun ByteBuffer.uShort(at: Int) = getShort(at).toInt() and 0xFFFF
    }
}
