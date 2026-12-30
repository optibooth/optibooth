package de.optibooth.camera.driver.sony

import de.optibooth.camera.driver.BodyMemory
import de.optibooth.camera.driver.FileBodyMemory
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SonyBurstTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val usual = mapOf(SonyBurst.PROP_FILE_FORMAT to 2L, SonyBurst.PROP_IMAGE_SIZE to 1L, SonyHealth.PROP_SAVE_DESTINATION to 17L, SonyPtp.PROP_DRIVE_MODE to 1L)
    private val offered = mapOf(
        SonyBurst.PROP_FILE_FORMAT to listOf(1L, 2, 3), SonyBurst.PROP_IMAGE_SIZE to listOf(1L, 2, 3),
        SonyHealth.PROP_SAVE_DESTINATION to listOf(1L, 17, 16), SonyPtp.PROP_DRIVE_MODE to listOf(1L, 0x18010, 0x10002)
    )

    /** A body in burst mode takes a photo with every look at its counter while the shutter is down. */
    private inner class Body {
        val state = LinkedHashMap(usual)
        val buffer = ArrayDeque<ByteArray>()
        var settingsDuringBurst: Map<Int, Long>? = null

        /** Accepts settings but ignores them this many times, as after a burst. */
        var ignore = 0
        private var seen = 0

        val camera = FakePtpCamera().apply {
            dataFor = { cmd ->
                followCommands()
                when (cmd.opcode) {
                    SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo(300)
                    SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS -> {
                        if (controlCommands(SonyPtp.CTRL_SHUTTER_S2).lastOrNull() == SonyPtp.CTRL_DOWN && state[SonyPtp.PROP_DRIVE_MODE] != 1L) {
                            settingsDuringBurst = state.toMap()
                            buffer += byteArrayOf(0xFF.toByte(), 0xD8.toByte(), buffer.size.toByte(), 0xFF.toByte(), 0xD9.toByte())
                        }
                        dataset()
                    }
                    PtpSession.OP_GET_OBJECT_INFO -> ByteBuffer.allocate(53).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(1).putShort(PtpSession.FORMAT_EXIF_JPEG.toShort()).putShort(0).putInt(buffer.firstOrNull()?.size ?: 0).array()
                    PtpSession.OP_GET_OBJECT -> buffer.removeFirst()
                    else -> null
                }
            }
        }

        private fun followCommands() {
            val all = camera.commands
            all.drop(seen).filter { it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP && it.params.first() in state }.forEach { cmd ->
                val data = ByteBuffer.wrap(cmd.dataOut!!.copyOf(4)).order(ByteOrder.LITTLE_ENDIAN).int.toLong()
                if (state[SonyPtp.PROP_DRIVE_MODE] != 1L && (buffer.isNotEmpty() || ignore > 0)) ignore-- else state[cmd.params.first()] = data
            }
            seen = all.size
        }

        private fun dataset(): ByteArray {
            val bb = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN).putLong(state.size + 1L)
            fun prop(code: Int, value: Long, values: List<Long>) {
                bb.putShort(code.toShort()).putShort(6).put(1).put(1).putInt(0).putInt(value.toInt()).put(2)
                repeat(2) { bb.putShort(values.size.toShort()); values.forEach { bb.putInt(it.toInt()) } }
            }
            state.forEach { (code, value) -> prop(code, value, offered.getValue(code)) }
            prop(SonyPtp.PROP_PHOTOS_IN_RAM, if (buffer.isEmpty()) 0 else 0x8000L + buffer.size, emptyList())
            return bb.array().copyOf(bb.position())
        }
    }

    private fun driver(body: Body, memory: BodyMemory) =
        SonyDriver(PtpSession(body.camera), fastProfiles(), memory, "ILCE-7M4").apply { open() }

    private fun burst(driver: SonyDriver): List<ByteArray> = ArrayList<ByteArray>().also { photos ->
        driver.burst(ShotRequest(useAf = false, focusPoint = null, {}, {}, photoWaitMs = 500), durationMs = 200) { photos += it }
    }

    @Test
    fun theBurstIsSmallAndLeavesNothingOnTheCard() {
        val body = Body()
        val driver = driver(body, BodyMemory.InMemory())
        assertTrue(driver.canBurst)
        val photos = burst(driver)
        assertTrue("got ${photos.size}", photos.size > 5)
        assertTrue("bounded, or the photos fill the memory", photos.size <= SonyBurst.MAX_PHOTOS + 1)
        assertEquals("nothing may be left for the next guest", 0, body.buffer.size)
        assertEquals(
            mapOf(SonyBurst.PROP_FILE_FORMAT to 3L, SonyBurst.PROP_IMAGE_SIZE to 3L, SonyHealth.PROP_SAVE_DESTINATION to 1L, SonyPtp.PROP_DRIVE_MODE to 0x18010L),
            body.settingsDuringBurst
        )
        assertEquals("the settings of the operator are back", usual, body.state)
    }

    @Test
    fun aBusyBodyIsAskedAgainUntilItIsBackToNormal() {
        val body = Body()
        val driver = driver(body, BodyMemory.InMemory())
        body.ignore = 6
        burst(driver)
        assertEquals("settings were ignored for a while", usual, body.state)
    }

    @Test
    fun aCrashDuringTheBurstIsRepairedOnTheNextConnection() {
        val file = folder.root.resolve("camera_restore.json")
        FileBodyMemory(file).save("ILCE-7M4", usual)
        val body = Body().apply {
            state[SonyBurst.PROP_FILE_FORMAT] = 3
            state[SonyBurst.PROP_IMAGE_SIZE] = 3
            state[SonyHealth.PROP_SAVE_DESTINATION] = 1
            state[SonyPtp.PROP_DRIVE_MODE] = 0x18010
            repeat(3) { buffer += byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0xFF.toByte(), 0xD9.toByte()) }
        }
        driver(body, FileBodyMemory(file))
        assertEquals("every later photo would be small and part of a burst", usual, body.state)
        assertEquals("with the shutter still held the body goes on shooting", SonyPtp.CTRL_UP, body.camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).first())
        assertEquals("photos of the broken burst belong to nobody", 0, body.buffer.size)
        assertTrue("done: the operator may change the settings again", FileBodyMemory(file).load("ILCE-7M4").isEmpty())
    }

    @Test
    fun anotherBodyIsLeftAlone() {
        val memory = BodyMemory.InMemory().apply { save("ILCE-9M3", mapOf(SonyBurst.PROP_IMAGE_SIZE to 2L)) }
        val body = Body()
        driver(body, memory)
        assertEquals(usual, body.state)
        assertFalse(memory.load("ILCE-9M3").isEmpty())
    }

    /** A burst was broken off: the body still has its settings, the ones of the operator are remembered. */
    private fun Body.leftInBurst() = apply {
        state[SonyBurst.PROP_FILE_FORMAT] = 3
        state[SonyBurst.PROP_IMAGE_SIZE] = 3
        state[SonyHealth.PROP_SAVE_DESTINATION] = 1
        state[SonyPtp.PROP_DRIVE_MODE] = 0x18010
    }

    @Test
    fun theIdleBoothPutsTheSettingsBack() {
        val memory = BodyMemory.InMemory()
        val body = Body()
        val driver = driver(body, memory)
        memory.save("ILCE-7M4", usual)
        body.leftInBurst()
        driver.readExposure()
        repeat(3) { driver.readHealth() }
        assertEquals("without a time limit it still has to ask once", usual, body.state)
        assertTrue(memory.load("ILCE-7M4").isEmpty())
    }

    @Test
    fun aSecondBurstDoesNotTakeTheSettingsOfTheFirstForThoseOfTheOperator() {
        val memory = BodyMemory.InMemory()
        val body = Body()
        val driver = driver(body, memory)
        memory.save("ILCE-7M4", usual)
        body.leftInBurst()
        burst(driver)
        assertEquals("the body would stay on small JPEGs for good", usual, body.state)
    }
}
