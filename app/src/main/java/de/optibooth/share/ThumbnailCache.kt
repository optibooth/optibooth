package de.optibooth.share

import de.optibooth.storage.ShareThumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Disk cache for share-server thumbnails.
 *
 * Each thumbnail is encoded once per (name, lastModified, length) and then served straight from
 * disk. Encoding is gated by a global semaphore so a gallery page firing dozens of thumbnail
 * requests cannot saturate CPU/RAM and starve the camera pipeline.
 */
internal class ThumbnailCache(
    private val cacheDir: File,
    private val encoder: (File) -> ByteArray?,
    maxConcurrentDecodes: Int = 2,
    /** End of the file names; tells the sizes of one photo apart that share [cacheDir]. */
    private val suffix: String = ".jpg"
) {
    private val ownVariant = Regex("\\d+\\.\\d+" + Regex.escape(suffix))
    private val decodePermits = Semaphore(maxConcurrentDecodes)

    internal fun cacheFileFor(source: File): File {
        return File(cacheDir, "${ShareThumbnails.prefixFor(source.name)}${source.lastModified()}.${source.length()}$suffix")
    }

    /** Returns the cached thumbnail file, encoding it if needed; null when encoding is impossible. */
    suspend fun getOrCreate(source: File): File? {
        val target = cacheFileFor(source)
        if (target.isFile && target.length() > 0) return target
        return decodePermits.withPermit {
            withContext(Dispatchers.IO) {
                // Another request may have produced it while we were waiting for a permit.
                if (target.isFile && target.length() > 0) return@withContext target
                val bytes = runCatching { encoder(source) }.getOrNull() ?: return@withContext null
                if (!cacheDir.isDirectory && !cacheDir.mkdirs()) return@withContext null
                val tmp = File(cacheDir, "${target.name}.${UUID.randomUUID()}.tmp")
                runCatching {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) {
                        tmp.delete()
                        if (!target.isFile) return@withContext null
                    }
                    pruneStaleVariants(source, target)
                    if (!source.exists()) { // deleted meanwhile: no copy may outlive the photo
                        target.delete()
                        return@withContext null
                    }
                    target
                }.getOrElse {
                    tmp.delete()
                    null
                }
            }
        }
    }

    /** Removes thumbnails of earlier versions of the same photo (different mtime/length). */
    private fun pruneStaleVariants(source: File, keep: File) {
        val prefix = ShareThumbnails.prefixFor(source.name)
        cacheDir.listFiles { f -> f.name.startsWith(prefix) && f.name != keep.name && ownVariant.matches(f.name.removePrefix(prefix)) }
            ?.forEach { it.delete() }
    }
}
