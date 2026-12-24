package de.optibooth.camera.driver.sony

import de.optibooth.camera.ExposureBias
import de.optibooth.camera.EvIndexLabels
import de.optibooth.camera.ExposureParam
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SonyDevicePropsTest {

    /** Builds a protocol-300 style 0x9209 payload. */
    private class Dataset {
        private val body = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        private var count = 0

        private fun put(type: Int, v: Long) {
            when (SonyDeviceProps.widthOf(type)) {
                1 -> body.put(v.toByte())
                2 -> body.putShort(v.toShort())
                4 -> body.putInt(v.toInt())
                else -> body.putLong(v)
            }
        }

        fun enumProp(code: Int, type: Int, current: Long, selectable: List<Long>, known: List<Long>, getSet: Int = 1, isEnabled: Int = 1) = apply {
            body.putShort(code.toShort()).putShort(type.toShort()).put(getSet.toByte()).put(isEnabled.toByte())
            put(type, current); put(type, current)
            body.put(2)
            body.putShort(selectable.size.toShort()); selectable.forEach { put(type, it) }
            body.putShort(known.size.toShort()); known.forEach { put(type, it) }
            count++
        }

        fun rangeProp(code: Int, type: Int, current: Long, min: Long, max: Long, step: Long) = apply {
            body.putShort(code.toShort()).putShort(type.toShort()).put(1).put(1)
            put(type, current); put(type, current)
            body.put(1); put(type, min); put(type, max); put(type, step)
            count++
        }

        fun bytes(): ByteArray {
            val out = ByteBuffer.allocate(8 + body.position()).order(ByteOrder.LITTLE_ENDIAN)
            out.putInt(count).putInt(0).put(body.array(), 0, body.position())
            return out.array()
        }
    }

    @Test
    fun parsesEnumAndRangeFormsWithSignedValues() {
        val data = Dataset()
            .enumProp(0x5007, SonyDeviceProps.TYPE_UINT16, 280, listOf(280, 400), listOf(140, 280, 400, 560))
            .enumProp(0x5010, SonyDeviceProps.TYPE_INT16, -700, listOf(-1000, -700, 0, 700), listOf(-1000, -700, 0, 700))
            .rangeProp(0xD2FF, SonyDeviceProps.TYPE_UINT8, 3, 0, 10, 1)
            .bytes()
        val props = SonyDeviceProps.parse(data)
        assertEquals("offer only what the body accepts right now", listOf(280L, 400L), props.getValue(0x5007).values)
        assertEquals(-700L, props.getValue(0x5010).current)
        assertEquals(0L..10L, props.getValue(0xD2FF).range)
        assertTrue(props.getValue(0x5007).writable)
    }

    @Test
    fun diagnosticsShowValuesButNeverTexts() {
        val prop = SonyDeviceProp(0xD218, SonyDeviceProps.TYPE_INT8, 0, 1, 87, emptyList())
        assertEquals("d218 t1 r1 = 87", prop.describe())
        assertEquals("d218 t1 rw1 = 87 of 1,87", prop.copy(getSet = 1, values = listOf(1, 87)).describe())
        assertEquals("a text may hold a name or serial number", "d218 tffff r1 text", prop.copy(dataType = SonyDeviceProps.TYPE_STRING).describe())
    }

    @Test
    fun truncatedDataStopsWithoutGuessing() {
        val full = Dataset().enumProp(0x5007, SonyDeviceProps.TYPE_UINT16, 280, listOf(280), listOf(280)).bytes()
        val props = SonyDeviceProps.parse(full.copyOf(full.size - 3))
        assertTrue(props.isEmpty())
        assertTrue(SonyDeviceProps.parse(ByteArray(3)).isEmpty())
    }

    @Test
    fun encodeUsesThePropertyWidth() {
        assertArrayEquals(byteArrayOf(0x18, 0x01), SonyDeviceProps.encodeValue(SonyDeviceProps.TYPE_UINT16, 280))
        assertArrayEquals(byteArrayOf(0x44, 0xFD.toByte()), SonyDeviceProps.encodeValue(SonyDeviceProps.TYPE_INT16, -700))
        assertEquals(4, SonyDeviceProps.encodeValue(SonyDeviceProps.TYPE_UINT32, 0xFFFFFF)!!.size)
        assertNull(SonyDeviceProps.encodeValue(SonyDeviceProps.TYPE_STRING, 1))
    }

    @Test
    fun exposureMappingLocksModeAndDialControlledValues() {
        val data = Dataset()
            .enumProp(0x500E, SonyDeviceProps.TYPE_UINT16, 0x0003, listOf(1, 2, 3, 4), listOf(1, 2, 3, 4))
            .enumProp(0x5007, SonyDeviceProps.TYPE_UINT16, 280, listOf(280, 400), listOf(280, 400))
            .enumProp(0xD20D, SonyDeviceProps.TYPE_UINT32, (1L shl 16) or 125, listOf((1L shl 16) or 125), listOf((1L shl 16) or 125), isEnabled = 2)
            .enumProp(0xD21E, SonyDeviceProps.TYPE_UINT32, 0xFFFFFF, listOf(0xFFFFFF, 100, 800), listOf(0xFFFFFF, 100, 800))
            .bytes()
        val state = SonyExposure.toState(SonyDeviceProps.parse(data))!!
        assertFalse("mode follows the dial", state[ExposureParam.MODE]!!.writable)
        assertTrue(state[ExposureParam.APERTURE]!!.writable)
        assertFalse("shutter fixed in A mode", state[ExposureParam.SHUTTER]!!.writable)
        assertEquals("f/2.8 • 1/125 • ISO Auto", state.summary())
        assertNull(SonyExposure.toState(emptyMap()))
    }

    @Test
    fun formatsExposureValues() {
        assertEquals("f/4", SonyExposureLabels.aperture(400))
        assertEquals("f/5.6", SonyExposureLabels.aperture(560))
        assertEquals("1/250", SonyExposureLabels.shutter((1L shl 16) or 250))
        assertEquals("2\"", SonyExposureLabels.shutter((20L shl 16) or 10))
        assertEquals("0.3\"", SonyExposureLabels.shutter((3L shl 16) or 10))
        assertEquals("BULB", SonyExposureLabels.shutter(0))
        assertEquals("ISO 1600", SonyExposureLabels.iso(1600))
        assertEquals("ISO 1600", SonyExposureLabels.iso(0x01000000L or 1600))
        assertEquals("−2/3 EV", SonyExposureLabels.label(ExposureParam.EV, -667))
        assertEquals("+1 1/3 EV", EvIndexLabels(1f / 3f).label(ExposureParam.EV, 4))
        assertEquals("±0 EV", EvIndexLabels(1f / 3f).label(ExposureParam.EV, 0))
        assertEquals("Auto", SonyExposureLabels.whiteBalance(2))
        assertEquals("A", SonyExposureLabels.mode(3))
        assertEquals("ILCE-7M4 sets flags in the high word", "A", SonyExposureLabels.mode(0x20003))
    }
}

class ExposureEvOptionsTest {
    @org.junit.Test
    fun finerDeviceStepsCollapseToThirds() {
        val sixth = 1f / 6f
        val options = ExposureBias.indexOptions(-12, 12, sixth, current = 0)
        org.junit.Assert.assertEquals((-12..12 step 2).map { it.toLong() }, options)
        val labels = options.map { EvIndexLabels(sixth).label(ExposureParam.EV, it) }
        org.junit.Assert.assertEquals("labels unique", labels.size, labels.toSet().size)
        org.junit.Assert.assertTrue(3L in ExposureBias.indexOptions(-12, 12, sixth, current = 3))
        org.junit.Assert.assertEquals((-6..6).map { it.toLong() }, ExposureBias.indexOptions(-6, 6, 1f / 3f, current = 0))
    }
}
