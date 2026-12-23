package de.optibooth.io

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * Crash-safe file writes (pure JVM, unit-testable): data goes to a temp file in the same
 * directory, is fsync'ed and then renamed over the target. Readers therefore see either the
 * old or the new complete file, never a truncated one.
 */
object AtomicFiles {

    private const val TMP_MARK = ".tmp-"

    fun write(target: File, bytes: ByteArray) = write(target) { it.write(bytes) }

    fun writeText(target: File, text: String) = write(target, text.toByteArray(Charsets.UTF_8))

    fun write(target: File, block: (OutputStream) -> Unit) {
        val tmp = tempFileFor(target)
        try {
            FileOutputStream(tmp).use { out ->
                block(out)
                out.flush()
                out.fd.sync() // throws if the disk is full: then the old file stays
            }
            moveReplacing(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    /**
     * Fresh temp sibling of [target] (same directory, so the final rename is atomic). Matches
     * [isTempFile], so [cleanTempFiles] removes it if the process dies before the rename. For
     * writers that need a path instead of a stream (e.g. MediaMuxer), followed by [commit].
     */
    fun tempFileFor(target: File): File {
        val dir = target.absoluteFile.parentFile ?: throw IOException("no parent for $target")
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("cannot create $dir")
        return File(dir, ".${target.name}$TMP_MARK${UUID.randomUUID()}")
    }

    /** fsyncs a finished [tempFileFor] file and renames it over [target]. */
    fun commit(temp: File, target: File) {
        RandomAccessFile(temp, "rw").use { it.fd.sync() }
        moveReplacing(temp, target)
    }

    /**
     * Atomically replaces [target] with [source] (same file system) and persists the rename: after a
     * power loss the photo would otherwise still have its temp name, which [cleanTempFiles] deletes.
     */
    fun moveReplacing(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        // Best effort: not every file system allows syncing a directory.
        runCatching { FileChannel.open(target.absoluteFile.parentFile!!.toPath(), StandardOpenOption.READ).use { it.force(true) } }
    }

    /** True for leftovers of interrupted [write] calls (safe to delete). */
    fun isTempFile(file: File): Boolean = file.name.startsWith(".") && file.name.contains(TMP_MARK)

    /** Removes stale temp files in [dir] (e.g. after a crash mid-write). */
    fun cleanTempFiles(dir: File) {
        dir.listFiles { f -> f.isFile && isTempFile(f) }?.forEach { it.delete() }
    }
}
