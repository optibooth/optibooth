package de.optibooth.camera.driver

import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.io.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Settings of a camera body that a driver changes for a moment, with their values from before. They
 * outlive the app and the connection: a body left in burst mode would spoil every later photo.
 * Session thread only.
 */
interface BodyMemory {
    /** Property code to the value it had; empty = nothing to put back. */
    fun load(model: String): Map<Int, Long>

    /** Throws if it cannot be stored: then nothing must be changed on the body. */
    fun save(model: String, values: Map<Int, Long>)

    /** For drivers that never change anything temporarily, and for tests. */
    class InMemory : BodyMemory {
        private val values = HashMap<String, Map<Int, Long>>()
        override fun load(model: String) = values[model].orEmpty()
        override fun save(model: String, values: Map<Int, Long>) {
            this.values[model] = values
        }
    }
}

internal class FileBodyMemory(private val file: File) : BodyMemory {
    @Serializable
    private data class Content(val bodies: Map<String, Map<Int, Long>> = emptyMap())

    private var cached: Content? = null

    private fun content(): Content = cached ?: runCatching {
        if (file.exists()) Json.decodeFromString<Content>(file.readText()) else Content()
    }.onFailure { Log.w(LogTags.APP, "BODY_MEMORY_READ_FAIL", it) }.getOrDefault(Content()).also { cached = it }

    override fun load(model: String): Map<Int, Long> = content().bodies[model].orEmpty()

    override fun save(model: String, values: Map<Int, Long>) {
        val bodies = content().bodies
        val now = Content(if (values.isEmpty()) bodies - model else bodies + (model to values))
        if (now == cached) return
        AtomicFiles.writeText(file, Json.encodeToString(now))
        cached = now
    }
}
