package de.optibooth.ptp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PtpSessionTest {

    @Test
    fun readPtpStringAndUInt16ArrayAreBoundsSafe() {
        val strBuf = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .put(3.toByte())
            .putShort('A'.code.toShort())
            .putShort('B'.code.toShort())
            .putShort(0.toShort())
        strBuf.flip()
        assertEquals("AB", PtpSession.readPtpString(strBuf))

        // Truncated string claiming length 5 with only 2 bytes remaining
        val truncStr = ByteBuffer.wrap(byteArrayOf(5, 0x41, 0x00)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("A", PtpSession.readPtpString(truncStr))

        // Negative / huge array count
        val negArr = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(-5).apply { flip() }
        assertEquals(emptyList<Int>(), PtpSession.readUInt16Array(negArr))

        val hugeArr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1000)
            .putShort(0x1001.toShort())
            .putShort(0x1002.toShort())
            .apply { flip() }
        assertEquals(listOf(0x1001, 0x1002), PtpSession.readUInt16Array(hugeArr))
    }
}
