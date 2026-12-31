package de.optibooth.storage

import java.io.File

/**
 * Location and naming of the share server's thumbnail copies. Storage owns every derived copy of
 * a photo (and deletes them with it), so the layout lives here; the share server only fills it.
 */
object ShareThumbnails {
    private val UNSAFE_CHARS = Regex("[^A-Za-z0-9._-]")
    private val THUMB_NAME = Regex("(.+?\\.(?:jpg|webp|mp4))\\..*")

    /** Sibling of the photos dir (e.g. filesDir/share_thumbs) so thumbnails never show up as photos. */
    fun dirFor(photosDir: File): File =
        photosDir.absoluteFile.parentFile?.let { File(it, "share_thumbs") } ?: File(photosDir, ".share_thumbs")

    /** File-name prefix shared by every cached variant (mtime/length) of [photoName]. */
    fun prefixFor(photoName: String): String = photoName.replace(UNSAFE_CHARS, "_") + "."

    /** The photo a cached file belongs to; null if it is none of ours. */
    fun photoNameOf(thumbName: String): String? = THUMB_NAME.matchEntire(thumbName)?.groupValues?.get(1)

    /** Drops every cached thumbnail of [photoName] (photo deleted: no derived copy may survive). */
    fun evict(cacheDir: File, photoName: String) {
        val prefix = prefixFor(photoName)
        cacheDir.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    fun clear(cacheDir: File) {
        cacheDir.listFiles()?.forEach { it.delete() }
    }
}
