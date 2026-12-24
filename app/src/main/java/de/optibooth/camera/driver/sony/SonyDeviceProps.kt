package de.optibooth.camera.driver.sony

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * One entry of Sony's `SDIOGetAllExtDevicePropInfo` (0x9209) dataset, decoded generically.
 *
 * Layout per property (little endian): code u16, dataType u16, getSet u8, isEnabled u8,
 * default value, current value, formFlag u8, then the form: range (min, max, step) or enum.
 * Protocol version 300 bodies (e.g. ILCE-7M4) send two enum lists: the values selectable right now,
 * then all values the body knows; [values] prefers the first list.
 */
data class SonyDeviceProp(
    val code: Int,
    val dataType: Int,
    /** 1 = the host may set it (0 = read-only). */
    val getSet: Int,
    /** 1 = currently changeable on the body (e.g. not locked by the mode dial), 2 = display only, 0 = n/a. */
    val isEnabled: Int,
    val current: Long,
    /** Selectable values now (enum form); empty for range/none forms. */
    val values: List<Long>,
    val range: LongRange? = null,
    val rangeStep: Long = 1,
    /** All values a protocol 300 body knows, only for the diagnostics. */
    val knownValues: List<Long> = emptyList()
) {
    val writable: Boolean get() = getSet == 1 && isEnabled == 1

    /** One line for the operator diagnostics; texts are never shown, they may hold names or serial numbers. */
    fun describe(): String = buildString {
        append("%04x t%x %s%d ".format(Locale.US, code, dataType, if (getSet == 1) "rw" else "r", isEnabled))
        if (dataType == SonyDeviceProps.TYPE_STRING) {
            append("text")
            return@buildString
        }
        append("= ").append(current)
        range?.let { append(" in $it step $rangeStep") }
        if (values.isNotEmpty()) append(" of ").append(shown(values))
        if (knownValues.isNotEmpty() && knownValues != values) append(" | known ").append(shown(knownValues))
    }

    private fun shown(list: List<Long>) =
        list.take(MAX_SHOWN).joinToString(",") + if (list.size > MAX_SHOWN) ",… (${list.size})" else ""

    private companion object {
        const val MAX_SHOWN = 24
    }
}

object SonyDeviceProps {
    const val TYPE_INT8 = 0x0001
    const val TYPE_UINT8 = 0x0002
    const val TYPE_INT16 = 0x0003
    const val TYPE_UINT16 = 0x0004
    const val TYPE_INT32 = 0x0005
    const val TYPE_UINT32 = 0x0006
    const val TYPE_INT64 = 0x0007
    const val TYPE_UINT64 = 0x0008
    const val TYPE_STRING = 0xFFFF

    /** Values are read as signed where the type is signed (e.g. exposure bias in 1/1000 EV). */
    internal fun readValue(buf: ByteBuffer, type: Int): Long? = when (type) {
        TYPE_INT8 -> if (buf.remaining() >= 1) buf.get().toLong() else null
        TYPE_UINT8 -> if (buf.remaining() >= 1) (buf.get().toInt() and 0xFF).toLong() else null
        TYPE_INT16 -> if (buf.remaining() >= 2) buf.short.toLong() else null
        TYPE_UINT16 -> if (buf.remaining() >= 2) (buf.short.toInt() and 0xFFFF).toLong() else null
        TYPE_INT32 -> if (buf.remaining() >= 4) buf.int.toLong() else null
        TYPE_UINT32 -> if (buf.remaining() >= 4) buf.int.toLong() and 0xFFFFFFFFL else null
        TYPE_INT64, TYPE_UINT64 -> if (buf.remaining() >= 8) buf.long else null
        TYPE_STRING -> {
            // Strings are skipped (length-prefixed UCS-2); 0 marks "no numeric value".
            if (buf.remaining() < 1) null else {
                val chars = buf.get().toInt() and 0xFF
                if (buf.remaining() < chars * 2) null else {
                    buf.position(buf.position() + chars * 2)
                    0L
                }
            }
        }
        else -> null
    }

    /** Wire width of a value of [type] (for SetExtDevicePropValue); 0 for unsupported types. */
    fun widthOf(type: Int): Int = when (type) {
        TYPE_INT8, TYPE_UINT8 -> 1
        TYPE_INT16, TYPE_UINT16 -> 2
        TYPE_INT32, TYPE_UINT32 -> 4
        TYPE_INT64, TYPE_UINT64 -> 8
        else -> 0
    }

    fun encodeValue(type: Int, value: Long): ByteArray? {
        val width = widthOf(type)
        if (width == 0) return null
        val buf = ByteBuffer.allocate(width).order(ByteOrder.LITTLE_ENDIAN)
        when (width) {
            1 -> buf.put(value.toByte())
            2 -> buf.putShort(value.toShort())
            4 -> buf.putInt(value.toInt())
            else -> buf.putLong(value)
        }
        return buf.array()
    }

    /**
     * Parses a full 0x9209 payload. [twoEnumLists] matches protocol version 300 (default, ILCE-7M4);
     * stops at the first entry it cannot decode instead of guessing further.
     */
    fun parse(data: ByteArray, twoEnumLists: Boolean = true): Map<Int, SonyDeviceProp> {
        if (data.size < 8) return emptyMap()
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.int
        buf.int // ver 300: second header word (reserved)
        val out = LinkedHashMap<Int, SonyDeviceProp>()
        repeat(minOf(count, 1000)) {
            if (buf.remaining() < 6) return out
            val code = buf.short.toInt() and 0xFFFF
            val type = buf.short.toInt() and 0xFFFF
            val getSet = buf.get().toInt() and 0xFF
            val enabled = buf.get().toInt() and 0xFF
            readValue(buf, type) ?: return out
            val current = readValue(buf, type) ?: return out
            if (buf.remaining() < 1) return out
            val form = buf.get().toInt() and 0xFF
            var values: List<Long> = emptyList()
            var range: LongRange? = null
            var step = 1L
            var known: List<Long> = emptyList()
            when (form) {
                1 -> {
                    val min = readValue(buf, type) ?: return out
                    val max = readValue(buf, type) ?: return out
                    step = (readValue(buf, type) ?: return out).coerceAtLeast(1)
                    range = min..max
                }
                2 -> {
                    val first = readEnum(buf, type) ?: return out
                    val second = if (twoEnumLists) readEnum(buf, type) ?: return out else null
                    known = second.orEmpty()
                    values = first.ifEmpty { known }
                }
            }
            out[code] = SonyDeviceProp(code, type, getSet, enabled, current, values, range, step, known)
        }
        return out
    }

    private fun readEnum(buf: ByteBuffer, type: Int): List<Long>? {
        if (buf.remaining() < 2) return null
        val n = buf.short.toInt() and 0xFFFF
        val list = ArrayList<Long>(n)
        repeat(n) { list.add(readValue(buf, type) ?: return null) }
        return list
    }
}
