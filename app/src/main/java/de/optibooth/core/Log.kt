package de.optibooth.core

/**
 * The app's log: same calls as [android.util.Log], which it still feeds. Everything also goes to
 * [sink], the log file the operator can read in the settings. Some devices drop the messages of an
 * app below "error" (Honor), so logcat alone is not enough to explain what happened at an event.
 *
 * Never log secrets, guest data or texts guests typed.
 */
object Log {
    fun interface Sink {
        fun write(level: Char, tag: String, message: String, error: Throwable?)
    }

    @Volatile
    var sink: Sink? = null

    fun i(tag: String, message: String) {
        android.util.Log.i(tag, message)
        sink?.write('I', tag, message, null)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        android.util.Log.w(tag, message, error)
        sink?.write('W', tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        android.util.Log.e(tag, message, error)
        sink?.write('E', tag, message, error)
    }
}
