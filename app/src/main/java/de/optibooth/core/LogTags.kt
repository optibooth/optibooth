package de.optibooth.core

/** Shared logcat tags: one place instead of borrowing another class's constant. */
object LogTags {
    /** App-wide tag (camera, USB/PTP, storage); `adb logcat -s Optibooth` shows the booth story. */
    const val APP = "Optibooth"
}
