package de.optibooth.ui.automation

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import java.lang.reflect.Method
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/**
 * Host-side automation marker, set by `scripts/pad-*.sh` while they drive the tablet:
 * `adb shell setprop debug.optibooth.automation <label>` (empty = off).
 *
 * `debug.*` properties are writable by `adb shell`, readable by apps and reset on reboot, so a
 * crashed script can never leave the banner stuck forever. Debuggable builds only.
 */
object AutomationSignal {
    const val PROPERTY = "debug.optibooth.automation"
    private const val POLL_MS = 1_000L

    /** Active session label, or null. Polls only while collected (UI: while STARTED). */
    fun labels(context: Context): Flow<String?> {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable || getter == null) return flowOf(null)
        return flow {
            while (true) {
                emit(read())
                delay(POLL_MS)
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    private val getter: Method? by lazy(::systemPropertiesGetter)

    // SystemProperties.get is on the SDK greylist ("unsupported", still allowed); no public reader exists.
    @SuppressLint("PrivateApi")
    private fun systemPropertiesGetter(): Method? =
        runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java) }.getOrNull()

    private fun read(): String? =
        runCatching { getter?.invoke(null, PROPERTY) as? String }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
