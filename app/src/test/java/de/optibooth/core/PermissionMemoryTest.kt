package de.optibooth.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionMemoryTest {

    @Test
    fun closingTheDialogIsNotARefusal() {
        assertEquals(
            "closed with Back on the first start: the app must ask again, not send the operator to the app settings",
            PermissionAnswer.DISMISSED,
            PermissionMemory.answer(granted = false, rationale = false, deniedBefore = false)
        )
        assertTrue(PermissionMemory.mayAsk(userInitiated = false, rationale = false, deniedBefore = false))
    }

    @Test
    fun theSecondRefusalIsPermanent() {
        assertEquals(PermissionAnswer.DENIED, PermissionMemory.answer(granted = false, rationale = true, deniedBefore = false))
        assertEquals(PermissionAnswer.BLOCKED, PermissionMemory.answer(granted = false, rationale = false, deniedBefore = true))
        assertFalse("a cold start stays silent", PermissionMemory.mayAsk(userInitiated = false, rationale = false, deniedBefore = true))
        assertTrue("a tap finds out whether it was reset meanwhile", PermissionMemory.mayAsk(userInitiated = true, rationale = false, deniedBefore = true))
    }

    @Test
    fun grantedIsGranted() {
        assertEquals(PermissionAnswer.GRANTED, PermissionMemory.answer(granted = true, rationale = false, deniedBefore = true))
    }
}
