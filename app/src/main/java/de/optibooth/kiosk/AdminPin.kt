package de.optibooth.kiosk

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Operator PIN guarding the settings in kiosk use. Only a PBKDF2 hash with a random salt is
 * persisted (`pbkdf2-sha256$iterations$salt$hash`).
 *
 * Hashing is deliberately slow: call [hash] / [matches] off the main thread.
 */
object AdminPin {
    const val MIN_LENGTH = 6
    const val MAX_LENGTH = 8

    /**
     * Stored when a PIN was set but could not be read back (corrupt settings): matches no input,
     * so the booth stays locked instead of silently opening.
     */
    const val UNREADABLE = "unreadable"

    private const val SCHEME = "pbkdf2-sha256"
    internal const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256

    private val random = SecureRandom()

    fun isValidFormat(pin: String): Boolean = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all(Char::isDigit)

    fun hash(pin: String, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val key = pbkdf2(pin, salt, iterations)
        val b64 = Base64.getEncoder().withoutPadding()
        return "$SCHEME\$$iterations\$${b64.encodeToString(salt)}\$${b64.encodeToString(key)}"
    }

    /** No PIN stored = open. Unknown/unreadable formats never match. */
    fun matches(pin: String, storedHash: String?): Boolean {
        if (storedHash == null) return true
        val parts = storedHash.split('$')
        if (parts.size != 4 || parts[0] != SCHEME) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return false
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { dec.decode(parts[3]) }.getOrNull() ?: return false
        return MessageDigest.isEqual(pbkdf2(pin, salt, iterations), expected)
    }

    private fun pbkdf2(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * Wrong-PIN backoff, persisted so neither dismissing the dialog nor restarting the app resets it.
 * [failures] counts consecutive wrong attempts; [lockedUntilMs] is wall-clock time.
 */
data class PinThrottle(val failures: Int = 0, val lockedUntilMs: Long = 0L) {

    /** Remaining lock; clamped to the current step so a clock set back cannot lock forever. */
    fun remainingMs(nowMs: Long): Long =
        (lockedUntilMs - nowMs).coerceIn(0L, lockDurationMs(failures))

    fun isLocked(nowMs: Long): Boolean = remainingMs(nowMs) > 0

    fun afterFailure(nowMs: Long): PinThrottle {
        val next = failures + 1
        return PinThrottle(next, nowMs + lockDurationMs(next))
    }

    companion object {
        /** Wrong attempts without any wait (typos). */
        const val FREE_ATTEMPTS = 3
        const val BASE_LOCK_MS = 30_000L
        const val MAX_LOCK_MS = 15 * 60_000L

        /** 0 for the first [FREE_ATTEMPTS] failures, then 30 s, 1 min, 2 min, … capped at 15 min. */
        fun lockDurationMs(failures: Int): Long {
            if (failures <= FREE_ATTEMPTS) return 0L
            val step = (failures - FREE_ATTEMPTS - 1).coerceAtMost(20)
            return (BASE_LOCK_MS shl step).coerceAtMost(MAX_LOCK_MS)
        }
    }
}
