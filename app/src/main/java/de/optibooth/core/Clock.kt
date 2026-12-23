package de.optibooth.core

/** Wall-clock source (persisted lock times); injectable so tests can move time. */
fun interface Clock {
    fun nowMs(): Long

    companion object {
        val System: Clock = Clock { java.lang.System.currentTimeMillis() }
    }
}
