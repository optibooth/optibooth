package de.optibooth.share

import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.io.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/** Everything the link tokens are derived from; persisted, so links survive an app restart. */
@Serializable
internal data class ShareKeys(
    /** Base64url, 32 random bytes. */
    val secret: String,
    val framesGeneration: Int = 0,
    val guestGalleryGeneration: Int = 0,
    val guestRemoteGeneration: Int = 0,
    val remoteGeneration: Int = 0,
    val wallGeneration: Int = 0
) {
    fun secretBytes(): ByteArray = Base64.getUrlDecoder().decode(secret)

    companion object {
        const val SECRET_BYTES = 32

        fun of(secret: ByteArray) = ShareKeys(Base64.getUrlEncoder().withoutPadding().encodeToString(secret))

        fun random(): ShareKeys = of(ByteArray(SECRET_BYTES).also { SecureRandom().nextBytes(it) })
    }
}

/**
 * Keeps [ShareKeys] in one private file (production: `noBackupFilesDir`, never part of a backup).
 * Fails closed: an unreadable file means new keys, and if a revocation cannot be saved the old
 * file is deleted, so a revoked link never comes back with the next start.
 */
class ShareKeyStore(private val file: File) {

    internal fun load(): ShareKeys? {
        if (!file.isFile) return null
        return runCatching { Json.decodeFromString<ShareKeys>(file.readText()) }
            .mapCatching { keys -> keys.also { require(it.secretBytes().size == ShareKeys.SECRET_BYTES) } }
            .onFailure { Log.w(LogTags.APP, "SHARE_KEYS_UNREADABLE, all links renewed: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    internal fun save(keys: ShareKeys) {
        runCatching { AtomicFiles.writeText(file, Json.encodeToString(keys)) }.onFailure {
            Log.w(LogTags.APP, "SHARE_KEYS_NOT_SAVED, links end with this run: ${it.javaClass.simpleName}")
            file.delete()
        }
    }
}
