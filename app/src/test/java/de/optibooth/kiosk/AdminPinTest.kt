package de.optibooth.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminPinTest {

    @Test
    fun pinsNeedSixToEightDigits() {
        assertFalse(AdminPin.isValidFormat("1234"))
        assertFalse(AdminPin.isValidFormat("12345"))
        assertTrue(AdminPin.isValidFormat("123456"))
        assertTrue(AdminPin.isValidFormat("12345678"))
        assertFalse(AdminPin.isValidFormat("123456789"))
        assertFalse(AdminPin.isValidFormat("12345a"))
    }

    @Test
    fun pbkdf2HashVerifiesAndUsesARandomSalt() {
        val a = AdminPin.hash("246810", iterations = 1_000)
        val b = AdminPin.hash("246810", iterations = 1_000)
        assertTrue(a.startsWith("pbkdf2-sha256$1000$"))
        assertNotEquals("same PIN, different salt", a, b)
        assertTrue(AdminPin.matches("246810", a))
        assertTrue(AdminPin.matches("246810", b))
        assertFalse(AdminPin.matches("246811", a))
    }

    @Test
    fun malformedOrUnreadableHashesMatchNothing() {
        for (stored in listOf(AdminPin.UNREADABLE, "", "pbkdf2-sha256\$x\$y\$z", "pbkdf2-sha256$1000\$!!\$!!", "abc")) {
            assertFalse(stored, AdminPin.matches("1234", stored))
            assertFalse(stored, AdminPin.matches("", stored))
        }
        assertTrue("no PIN = open", AdminPin.matches("", null))
    }

    @Test
    fun backoffIsFreeForTyposThenDoublesUpToTheCap() {
        assertEquals(0L, PinThrottle.lockDurationMs(1))
        assertEquals(0L, PinThrottle.lockDurationMs(3))
        assertEquals(30_000L, PinThrottle.lockDurationMs(4))
        assertEquals(60_000L, PinThrottle.lockDurationMs(5))
        assertEquals(120_000L, PinThrottle.lockDurationMs(6))
        assertEquals(PinThrottle.MAX_LOCK_MS, PinThrottle.lockDurationMs(40))

        var t = PinThrottle()
        repeat(3) { t = t.afterFailure(1_000L) }
        assertFalse(t.isLocked(1_000L))
        t = t.afterFailure(1_000L)
        assertTrue(t.isLocked(1_000L))
        assertEquals(30_000L, t.remainingMs(1_000L))
        assertFalse(t.isLocked(31_000L))
    }

    @Test
    fun clockSetBackCannotLockForever() {
        val t = PinThrottle(failures = 4, lockedUntilMs = 10_000_000_000L)
        assertEquals(30_000L, t.remainingMs(0L))
    }
}
