package de.optibooth.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BindRecoveryTest {

    private val hdr = BindPlan(onGpu = true, ultraHdr = true)
    private val gpu = BindPlan(onGpu = true, ultraHdr = false)
    private val plain = BindPlan(onGpu = false, ultraHdr = false)
    private val offered = listOf(hdr, gpu, plain)

    @Test
    fun aPlanWithoutAPictureIsNotTriedAgain() {
        assertEquals(offered, BindRecovery.plansToTry(offered, emptySet()))
        assertEquals("Ultra HDR is the first to go", listOf(gpu, plain), BindRecovery.plansToTry(offered, setOf(hdr)))
    }

    @Test
    fun oneWayIsAlwaysLeft() {
        assertEquals(listOf(plain), BindRecovery.plansToTry(offered, offered.toSet()))
        assertTrue(BindRecovery.isLastResort(plain))
        assertFalse(BindRecovery.isLastResort(gpu))
    }

    @Test
    fun aCameraOfAnotherAppIsNotAFaultOfThePlan() {
        assertEquals(CameraTrouble.IN_USE, BindRecovery.troubleOf(androidx.camera.core.CameraState.ERROR_CAMERA_IN_USE))
        assertEquals(CameraTrouble.SESSION_BROKEN, BindRecovery.troubleOf(androidx.camera.core.CameraState.ERROR_STREAM_CONFIG))
        assertEquals(
            "CameraX opens it again by itself", CameraTrouble.NONE,
            BindRecovery.troubleOf(androidx.camera.core.CameraState.ERROR_OTHER_RECOVERABLE_ERROR)
        )
        assertEquals(CameraTrouble.NONE, BindRecovery.troubleOf(null))
    }
}
