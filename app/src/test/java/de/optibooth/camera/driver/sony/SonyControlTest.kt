package de.optibooth.camera.driver.sony

import de.optibooth.R
import de.optibooth.camera.CameraLooks
import de.optibooth.camera.driver.ShotRequest
import de.optibooth.core.LocalizedException
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import de.optibooth.settings.CameraLook
import de.optibooth.settings.SkinSmoothing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/** What the app sets on the body besides the focus: look, clock, single shots; and why a photo fails. */
class SonyControlTest {
    private val values = linkedMapOf(
        SonyLook.PROP_CREATIVE_LOOK to (1 to listOf(1, 2, 6, 9, 257)),
        SonyLook.PROP_SOFT_SKIN to (1 to listOf(1, 4, 3, 2)),
        SonyClock.PROP_DATE_TIME to (0 to emptyList()),
        SonyPtp.PROP_DRIVE_MODE to (1 to listOf(1, 0x8010)),
        SonyExposure.PROP_EXPOSURE_MODE to (3 to emptyList()),
        SonyHealth.PROP_SAVE_DESTINATION to (17 to listOf(1, 16, 17)),
        SonyHealth.PROP_SLOT1_STATUS to (1 to emptyList()),
        SonyHealth.PROP_SLOT1_PHOTOS_LEFT to (900 to emptyList()),
        SonyTrouble.PROP_OPERATING_MODE to (1 to emptyList())
    )
    private val camera = FakePtpCamera().apply {
        dataFor = { cmd ->
            when (cmd.opcode) {
                SonyPtp.OP_SDIO_GET_EXT_DEVICE_INFO -> FakePtpCamera.sonyExtInfo(300)
                SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS -> FakePtpCamera.sonyChoices(values)
                else -> null
            }
        }
    }
    private val driver = SonyDriver(PtpSession(camera, readBufferSize = 64), SonyProfile(afTimeoutMs = 60, shutterHoldMs = 0)) {
        ZonedDateTime.parse("2026-12-24T18:05:09+01:00")
    }.apply { open() }

    private fun set(code: Int, value: Int) { values[code] = value to values.getValue(code).second }
    private fun sent(code: Int) = camera.commands.filter { it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP && it.params.first() == code }
    private fun presses() = camera.controlCommands(SonyPtp.CTRL_SHUTTER_S2).count { it == SonyPtp.CTRL_DOWN }
    private fun failure() = assertThrows(LocalizedException::class.java) {
        driver.capture(ShotRequest(useAf = false, focusPoint = null, {}, {}, photoWaitMs = 100))
    }.textRes

    @Test
    fun theClockFollowsTheTabletWithItsOffset() {
        val text = sent(SonyClock.PROP_DATE_TIME).single().dataOut!!
        assertEquals("20261224T180509.0+0100\u0000", String(text, 1, text.size - 1, Charsets.UTF_16LE))
        assertEquals("length in characters, with the end mark", 23, text[0].toInt())
    }

    @Test
    fun looksAreOfferedAsTheBodyListsThem() {
        assertEquals(
            CameraLooks(listOf(CameraLook.STANDARD, CameraLook.PORTRAIT, CameraLook.FILM, CameraLook.BLACK_WHITE), SkinSmoothing.entries),
            driver.looks
        )
    }

    @Test
    fun aLookIsRepeatedUntilTheBodyConfirmsItButNotForever() {
        driver.setLook(null, null)
        assertTrue("nothing chosen: the body keeps its own look", sent(SonyLook.PROP_CREATIVE_LOOK).isEmpty())
        driver.setLook(CameraLook.FILM, SkinSmoothing.OFF)
        assertEquals(6, sent(SonyLook.PROP_CREATIVE_LOOK).single().controlValue)
        assertTrue("already off", sent(SonyLook.PROP_SOFT_SKIN).isEmpty())
        repeat(5) { driver.readHealth() }
        assertEquals(3, sent(SonyLook.PROP_CREATIVE_LOOK).size)
    }

    @Test
    fun aSelfTimerSetOnTheBodyIsSwitchedOff() {
        set(SonyPtp.PROP_DRIVE_MODE, 0x8010)
        failure()
        assertEquals(1, sent(SonyPtp.PROP_DRIVE_MODE).single().controlValue)
    }

    @Test
    fun aHopelessPhotoFailsAtOnceWithTheReason() {
        set(SonyExposure.PROP_EXPOSURE_MODE, 0x8050)
        assertEquals(R.string.capture_error_movie_mode, failure())
        set(SonyExposure.PROP_EXPOSURE_MODE, 3)
        set(SonyHealth.PROP_SAVE_DESTINATION, 16)
        assertEquals(R.string.capture_error_card_only, failure())
        assertEquals("the shutter was not pressed", 0, presses())
    }

    @Test
    fun aRefusedPhotoNamesTheLikelyReason() {
        assertEquals("nothing suspicious", R.string.capture_error_no_jpeg, failure())
        set(SonyHealth.PROP_SLOT1_PHOTOS_LEFT, 0)
        assertEquals(R.string.capture_error_card_full, failure())
        set(SonyHealth.PROP_SLOT1_STATUS, 2)
        assertEquals(R.string.capture_error_no_card, failure())
        set(SonyTrouble.PROP_OPERATING_MODE, 2)
        assertEquals(R.string.capture_error_playback, failure())
        assertEquals(R.string.capture_error_no_focus, SonyTrouble.explain(emptyMap(), focused = false)?.textRes)
    }
}
