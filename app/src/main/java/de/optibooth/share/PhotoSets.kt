package de.optibooth.share

import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.io.AtomicFiles
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Photos handed out together under one link: their names would make a QR code too dense to scan, so the link only
 * carries an id. It is made of the names, so the same selection keeps its link. Kept in [file] (null: tests) like the
 * keys, or links would end with a restart of the app.
 *
 * An id opens nothing, that takes [ShareTokens.photoSetToken].
 */
internal class PhotoSets(private val file: File?) {

    /** Oldest first. Lazy: reads the file, not on the main thread. */
    private val sets: LinkedHashMap<String, List<String>> by lazy {
        val saved = file?.takeIf { it.isFile }?.let { f ->
            runCatching { Json.decodeFromString<Map<String, List<String>>>(f.readText()) }
                .onFailure { Log.w(LogTags.APP, "PHOTO_SETS_UNREADABLE: ${it.javaClass.simpleName}") }.getOrNull()
        }
        LinkedHashMap(saved.orEmpty())
    }

    @Synchronized
    fun idFor(names: Collection<String>): String {
        val sorted = names.toSortedSet().toList()
        val id = MessageDigest.getInstance("SHA-256").digest(sorted.joinToString("\n").toByteArray())
            .take(ID_BYTES).joinToString("") { "%02x".format(it) }
        sets.remove(id)
        sets[id] = sorted
        while (sets.size > MAX_SETS) sets.remove(sets.keys.first())
        save()
        return id
    }

    @Synchronized
    fun names(id: String): List<String>? = sets[id]

    @Synchronized
    fun clear() {
        sets.clear()
        save()
    }

    private fun save() {
        val target = file ?: return
        runCatching { AtomicFiles.writeText(target, Json.encodeToString<Map<String, List<String>>>(sets)) }
            .onFailure { Log.w(LogTags.APP, "PHOTO_SETS_NOT_SAVED: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val ID_BYTES = 8

        /** Far more than one event hands out; the oldest links end then. */
        const val MAX_SETS = 500
    }
}
