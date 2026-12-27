package de.optibooth.share

import de.optibooth.camera.CameraHealth
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/** Booth state as the web remote shows it; [wire] is the JSON value the page switches on. */
enum class RemoteShutterState(val wire: String) {
    READY("ready"),
    COUNTDOWN("countdown"),
    PAUSED("paused"),
    CAPTURING("capturing"),
    /** Settings, gallery, an editor or a dialog is in front of the live view. */
    BUSY("busy"),
    NO_CAMERA("no_camera"),
    /** Too little space for another photo. */
    STORAGE_FULL("storage_full")
}

/** What covers the live view while nobody uses the booth; [wire] is the JSON value. */
enum class RemoteIdleScreen(val wire: String) {
    /** Power saver: the screen is black. */
    BLACKOUT("blackout"),
    /** Slideshow that invites guests. */
    ATTRACT("attract")
}

data class RemoteShutterStatus(
    val state: RemoteShutterState,
    val countdown: Int? = null,
    /** 1-based shot of a multi-photo template; 0 for single photos. */
    val shot: Int = 0,
    val total: Int = 0,
    /** Shown to the operator only, never to guests. */
    val camera: CameraHealth = CameraHealth.UNKNOWN,
    val idleScreen: RemoteIdleScreen? = null
)

/** Bridge from the share server to the booth's capture session (implemented by the ViewModel). */
interface RemoteShutter {
    /** Cheap, thread-safe snapshot; polled by every open remote page. */
    fun status(): RemoteShutterStatus

    /**
     * Starts a session exactly like the on-screen shutter. Returns false if the booth isn't
     * [RemoteShutterState.READY]. [onResult] is called once with the saved photo, or null if the
     * session failed or was cancelled.
     */
    suspend fun trigger(onResult: (File?) -> Unit): Boolean

    /** Ends blackout and slideshow and restarts their idle time. False while the remote is off. */
    suspend fun wake(): Boolean = false

    /** What phones may choose; null if the operator does not allow it. */
    fun style(): RemoteStyle? = null

    /** Applies a choice of [style] at the booth. False if it is not offered or the booth isn't [RemoteShutterState.READY]. */
    suspend fun selectStyle(kind: RemoteStyleKind, id: String): Boolean = false

    /** Small picture of a choice of [style] that has one. */
    suspend fun stylePreview(kind: RemoteStyleKind, id: String): RemotePreview? = null
}

/**
 * Outcome of remote-triggered sessions by ticket. A ticket is an unguessable id handed only to the
 * phone that pressed the button, so with an open remote guests can't fetch each other's photos.
 */
internal class RemoteTickets(private val capacity: Int = 32) {

    sealed interface Outcome {
        data object Pending : Outcome
        data class Done(val fileName: String) : Outcome
        data object Failed : Outcome
    }

    private val outcomes = object : LinkedHashMap<String, Outcome>(capacity, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Outcome>?): Boolean = size > capacity
    }

    @Synchronized
    fun open(): String = newId().also { outcomes[it] = Outcome.Pending }

    @Synchronized
    fun complete(id: String, file: File?) {
        if (id in outcomes) outcomes[id] = file?.let { Outcome.Done(it.name) } ?: Outcome.Failed
    }

    @Synchronized
    fun discard(id: String) {
        outcomes.remove(id)
    }

    @Synchronized
    fun outcome(id: String?): Outcome? = id?.let { outcomes[it] }

    @Synchronized
    fun clear() = outcomes.clear()

    private fun newId(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private companion object {
        val random = SecureRandom()
    }
}
