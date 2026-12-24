package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusProblem
import de.optibooth.ptp.FakePtpCamera
import de.optibooth.ptp.PtpSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonyFocusSetupTest {
    private val values = linkedMapOf(
        SonyPtp.PROP_FOCUS_MODE to (0x8004 to listOf(2, 0x8005, 0x8004, 0x8006, 1)),
        SonyPtp.PROP_FOCUS_AREA to (1 to listOf(1, 2, 3, 0x101)),
        SonyPtp.PROP_SUBJECT_RECOGNITION to (2 to listOf(2, 1)),
        SonyPtp.PROP_RECOGNITION_TARGET to (1 to listOf(1, 3, 4)),
        SonyPtp.PROP_FACE_FRAME_DISPLAY to (2 to listOf(2, 1)),
        SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED to (0 to emptyList())
    )

    /** The body ignores changes although it accepts them. */
    private var stubborn = false
    private val camera = FakePtpCamera()
    private val sony = SonyPtp(PtpSession(camera, readBufferSize = 64))
    private val setup = SonyFocusSetup(sony)

    init {
        camera.dataFor = { cmd ->
            if (cmd.opcode == SonyPtp.OP_SDIO_GET_ALL_EXT_PROPS) {
                if (!stubborn) sent().forEach { (code, value) -> values[code] = value to values.getValue(code).second }
                val held = camera.controlCommands(SonyPtp.CTRL_AF_S1).lastOrNull() == SonyPtp.CTRL_DOWN
                FakePtpCamera.sonyChoices(values, locked = held)
            } else null
        }
    }

    private var applied = 0
    private fun sent(): List<Pair<Int, Int>> {
        val all = camera.commands.filter { it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP }
        return all.drop(applied).map { it.params.first() to (it.controlValue!! and 0xFFFF) }.also { if (!stubborn) applied = all.size }
    }

    private fun set(code: Int, value: Int) { values[code] = value to values.getValue(code).second }
    private fun settingCommands() = camera.commands.filter { it.opcode == SonyPtp.OP_SDIO_SET_EXT_PROP }.map { it.params.first() }

    @Test
    fun onlyWhatKeepsTheBodyFromFacesIsChanged() {
        set(SonyPtp.PROP_FOCUS_MODE, 2) // AF-S
        set(SonyPtp.PROP_FOCUS_AREA, 0x101) // spot
        set(SonyPtp.PROP_RECOGNITION_TARGET, 3) // animal
        assertEquals("everything could be corrected", emptySet<FocusProblem>(), setup.check(pointWanted = false))
        assertEquals(listOf(SonyPtp.PROP_FOCUS_MODE, SonyPtp.PROP_FOCUS_AREA, SonyPtp.PROP_RECOGNITION_TARGET), settingCommands())
        assertEquals(emptySet<FocusProblem>(), setup.check(pointWanted = false))
        assertEquals("correct settings are left alone", 3, settingCommands().size)
        assertTrue(setup.isContinuous)
    }

    @Test
    fun aSettingChangedDuringTheEventIsCorrectedEvenWhileTheFocusIsHeld() {
        setup.check(pointWanted = false)
        sony.holdFocus(true)
        set(SonyPtp.PROP_FOCUS_AREA, 3)
        assertEquals(emptySet<FocusProblem>(), setup.check(pointWanted = false))
        assertEquals("half-pressed the body takes no settings: release first", listOf(SonyPtp.PROP_FOCUS_AREA), settingCommands())
        assertFalse(sony.holdsFocus)
    }

    @Test
    fun manualFocusIsReportedAndNeverChanged() {
        set(SonyPtp.PROP_FOCUS_MODE, 1)
        assertEquals(setOf(FocusProblem.MANUAL_FOCUS), setup.check(pointWanted = false))
        assertEquals("it may be set on purpose", emptyList<Int>(), settingCommands())
        assertFalse(setup.isContinuous)
    }

    @Test
    fun aBodyThatKeepsItsSettingIsReportedAndNotAskedForever() {
        stubborn = true
        set(SonyPtp.PROP_FOCUS_AREA, 3)
        repeat(4) { setup.check(pointWanted = false) }
        assertEquals(setOf(FocusProblem.FOCUS_AREA), setup.check(pointWanted = false))
        assertEquals("every try interrupts the focus", 1, settingCommands().size)
    }

    @Test
    fun aValueTheBodyDoesNotOfferIsReported() {
        values[SonyPtp.PROP_RECOGNITION_TARGET] = 3 to listOf(3, 4)
        assertEquals(setOf(FocusProblem.FACE_RECOGNITION), setup.check(pointWanted = false))
        assertEquals(emptyList<Int>(), settingCommands())
    }

    @Test
    fun aMissingSettingIsNoProblem() {
        values.keys.retainAll(setOf(SonyPtp.PROP_RECOGNITION_TARGET))
        assertEquals(emptySet<FocusProblem>(), setup.check(pointWanted = false))
        assertFalse("without a known focus mode the button is not held", setup.isContinuous)
    }

    @Test
    fun aPointSetOnTheBodyIsReleasedUnlessItIsOurs() {
        fun cancels() = camera.controlCommands(SonyPtp.CTRL_REMOTE_TOUCH_CANCEL).size
        set(SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED, 1)
        setup.check(pointWanted = true)
        assertEquals("the operator just tapped there", 0, cancels())
        assertEquals(emptySet<FocusProblem>(), setup.check(pointWanted = false))
        assertEquals("a point outranks every face: pressed and released", 2, cancels())
        assertEquals("the body holds on to it", setOf(FocusProblem.FOCUS_POINT), setup.check(pointWanted = false))
        assertEquals(2, cancels())
        set(SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED, 0)
        assertEquals(emptySet<FocusProblem>(), setup.check(pointWanted = false))
    }
}
