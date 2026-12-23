package de.optibooth.diagnostics

import android.content.Context
import android.os.Build
import de.optibooth.core.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rolling log file in app storage: a full file becomes the previous one, so at most two of
 * [maxBytes] exist. Callers never wait for the disk; if it cannot keep up, messages are dropped and
 * counted instead of slowing down the booth.
 */
internal class RollingLog(private val dir: File, private val maxBytes: Long = MAX_BYTES, private val nowMs: () -> Long = System::currentTimeMillis) : Log.Sink {
    private val current = File(dir, "log.txt")
    private val previous = File(dir, "log_previous.txt")

    private val writerThread = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(QUEUE), { r ->
        Thread(r, "event-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    })
    private val dropped = AtomicInteger()

    // writer thread only
    private var out: BufferedWriter? = null
    private var size = 0L
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    override fun write(level: Char, tag: String, message: String, error: Throwable?) {
        val at = nowMs()
        val queued = runCatching { writerThread.execute { append(at, level, tag, message, error) } }.isSuccess
        if (!queued) dropped.incrementAndGet()
    }

    private fun append(at: Long, level: Char, tag: String, message: String, error: Throwable?) {
        runCatching {
            val lost = dropped.getAndSet(0)
            if (lost > 0) line(at, 'W', "EventLog", "LOG_DROPPED messages=$lost")
            line(at, level, tag, message)
            error?.stackTraceToString()?.lineSequence()?.take(STACK_LINES)?.forEach { line(at, level, tag, it.trimEnd()) }
            if (writerThread.queue.isEmpty()) out?.flush()
        }.onFailure {
            // Full or broken storage must not cost more than the log.
            runCatching { out?.close() }
            out = null
        }
    }

    private fun line(at: Long, level: Char, tag: String, message: String) {
        if (out == null || size >= maxBytes) roll()
        val text = "${time.format(Date(at))} $level $tag: ${redact(message.replace('\n', ' '))}\n"
        out?.write(text)
        size += text.length
    }

    private fun roll() {
        out?.close()
        dir.mkdirs()
        if (current.length() >= maxBytes) {
            previous.delete()
            current.renameTo(previous)
        }
        size = current.length()
        out = FileOutputStream(current, true).bufferedWriter()
    }

    /** The newest [maxLines] lines, oldest first. */
    fun recent(maxLines: Int): List<String> = onWriter(emptyList()) {
        out?.flush()
        val newest = if (current.exists()) current.readLines() else emptyList()
        val older = if (newest.size < maxLines && previous.exists()) previous.readLines() else emptyList()
        (older + newest).takeLast(maxLines)
    }

    fun clear() = onWriter(Unit) {
        out?.close()
        out = null
        current.delete()
        previous.delete()
        Unit
    }

    /** Everything logged so far is on disk afterwards (before the process dies). */
    fun flush() = onWriter(Unit) { out?.flush() ?: Unit }

    private fun <T> onWriter(fallback: T, block: () -> T): T =
        runCatching { writerThread.submit(block).get(WAIT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(fallback)

    internal companion object {
        const val MAX_BYTES = 1_000_000L
        private const val QUEUE = 2_000
        private const val STACK_LINES = 15
        private const val WAIT_MS = 2_000L

        private val SECRET = Regex("""(?i)\b(token|key|api_?key|pin|password|passphrase)=[^\s&,;]+""")

        /** Safety net: links and exception texts may carry access tokens. */
        fun redact(message: String): String = SECRET.replace(message) { "${it.groupValues[1]}=***" }
    }
}

/** The log of the running app, see [RollingLog]. Stays on the device unless the operator shares it. */
object EventLog {
    private const val TAG = "EventLog"

    @Volatile
    private var log: RollingLog? = null

    fun install(context: Context) {
        val rolling = RollingLog(File(context.applicationContext.filesDir, "logs"))
        log = rolling
        Log.sink = rolling
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        Log.i(TAG, "APP_START version=$version android=${Build.VERSION.RELEASE} device=${Build.MANUFACTURER} ${Build.MODEL}")
    }

    fun recent(maxLines: Int): List<String> = log?.recent(maxLines).orEmpty()

    fun clear() {
        log?.clear()
    }

    fun flush() {
        log?.flush()
    }
}
