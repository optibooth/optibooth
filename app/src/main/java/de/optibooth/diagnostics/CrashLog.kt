package de.optibooth.diagnostics

import android.content.Context
import android.os.Build
import de.optibooth.core.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

/** Last crash as the operator sees it in the settings. */
data class CrashReport(val timeMillis: Long, val summary: String, val text: String)

/**
 * Local crash journal: an uncaught exception is written to app storage (stack trace, app and OS
 * version only — no photos, settings or guest data) before the default handler kills the process.
 * Stays on the device; the operator can share it via the system share sheet.
 */
object CrashLog {
    private const val TAG = "CrashLog"
    private const val DIR = "diagnostics"
    private const val PREFIX = "crash_"
    private const val UNSEEN_MARKER = "crash_unseen"
    private const val KEEP = 5

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(dir(app), thread.name, error, versionOf(app)) }
                .onFailure { Log.e(TAG, "CRASH_LOG_WRITE_FAIL", it) }
            Log.e(TAG, "CRASH thread=${thread.name}", error)
            EventLog.flush()
            previous?.uncaughtException(thread, error)
        }
    }

    internal fun write(dir: File, threadName: String, error: Throwable, version: String, now: Long = System.currentTimeMillis()): File {
        dir.mkdirs()
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val file = File(dir, "$PREFIX$now.txt")
        file.writeText(
            buildString {
                appendLine("Optibooth $version")
                appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Time: ${Instant.ofEpochMilli(now)}")
                appendLine("Thread: $threadName")
                appendLine()
                append(trace)
            }
        )
        File(dir, UNSEEN_MARKER).writeText(file.name)
        dir.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.name.removePrefix(PREFIX).removeSuffix(".txt").toLongOrNull() ?: 0L }
            ?.drop(KEEP)
            ?.forEach { it.delete() }
        return file
    }

    fun latest(context: Context): CrashReport? = latest(dir(context))

    internal fun latest(dir: File): CrashReport? {
        val file = dir.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".txt") }
            ?.maxByOrNull { it.name.removePrefix(PREFIX).removeSuffix(".txt").toLongOrNull() ?: 0L }
            ?: return null
        val time = file.name.removePrefix(PREFIX).removeSuffix(".txt").toLongOrNull() ?: file.lastModified()
        val text = runCatching { file.readText() }.getOrDefault("")
        val summary = text.lineSequence().dropWhile { it.isNotBlank() }.drop(1).firstOrNull()?.trim().orEmpty()
        return CrashReport(time, summary.take(160), text)
    }

    /** True once per crash: the app restarted after an uncaught exception. */
    fun consumeUnseen(context: Context): Boolean {
        val marker = File(dir(context), UNSEEN_MARKER)
        return marker.exists() && marker.delete()
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun versionOf(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()})"
    }.getOrDefault("?")
}

/** Crash journal and app log access for the ViewModel (fake in JVM tests). */
interface Diagnostics {
    fun latestCrash(): CrashReport?
    fun consumeUnseenCrash(): Boolean
    fun clearCrashes()

    /** Newest lines of the app log, oldest first. */
    fun recentLog(maxLines: Int): List<String>
    fun clearLog()
}

object NoDiagnostics : Diagnostics {
    override fun latestCrash(): CrashReport? = null
    override fun consumeUnseenCrash() = false
    override fun clearCrashes() {}
    override fun recentLog(maxLines: Int): List<String> = emptyList()
    override fun clearLog() {}
}

class CrashLogDiagnostics(private val context: Context) : Diagnostics {
    override fun latestCrash() = CrashLog.latest(context)
    override fun consumeUnseenCrash() = CrashLog.consumeUnseen(context)
    override fun clearCrashes() = CrashLog.clear(context)
    override fun recentLog(maxLines: Int) = EventLog.recent(maxLines)
    override fun clearLog() = EventLog.clear()
}
