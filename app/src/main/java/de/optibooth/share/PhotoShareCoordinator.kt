package de.optibooth.share

import android.graphics.Bitmap
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.RemoteTriggerAccess
import kotlinx.coroutines.withContext

data class FrameUploadShareInfo(
    val url: String?,
    val qr: Bitmap?,
    val serverIp: String?
)

data class PhotoShareInfo(
    val url: String?,
    val qr: Bitmap?
)

/**
 * Coordinates the embedded HTTP photo/frame server lifecycle, IP resolution, and QR code generation.
 */
class PhotoShareCoordinator(
    photoServerFactory: PhotoServerFactory,
    onFramesUpdated: suspend (activateFrameId: String?) -> Unit,
    getActiveFrameId: () -> String,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider
) {
    private val server: LocalPhotoServer = photoServerFactory.create(onFramesUpdated, getActiveFrameId)

    /**
     * @param galleryIndexEnabled operator gallery of all photos at `/` (admin token only, see
     *   [buildGalleryShareInfo]).
     * @param guestGalleryEnabled guests may browse all photos from their share page. Default off –
     *   guests only ever get links to their own photo.
     * @param remoteTriggerAccess web remote shutter at `/remote`; keeps the server running even
     *   without photo share.
     * @param openAccess every enabled page works without a token for everyone in the network.
     */
    suspend fun configure(
        httpShareEnabled: Boolean,
        frameUploadWebEnabled: Boolean,
        galleryIndexEnabled: Boolean = false,
        guestGalleryEnabled: Boolean = false,
        remoteTriggerAccess: RemoteTriggerAccess = RemoteTriggerAccess.OFF,
        photoWallEnabled: Boolean = false,
        openAccess: Boolean = false
    ) {
        server.configure(
            photoShare = httpShareEnabled,
            frameUpload = frameUploadWebEnabled,
            galleryIndex = galleryIndexEnabled,
            guestGallery = guestGalleryEnabled,
            remoteTrigger = remoteTriggerAccess,
            photoWall = photoWallEnabled,
            open = openAccess
        )
    }

    fun registerRemoteShutter(shutter: RemoteShutter?) = server.registerRemoteShutter(shutter)

    /** [listener] hears the file name whenever a phone opens the page of a photo; on any thread. */
    fun onPhotoOpened(listener: (fileName: String) -> Unit) = server.onPhotoOpened(listener)

    fun getLocalIpAddress(): String? = server.getLocalIpAddress()

    /** "ip:port" guests reach the share server at (the port may differ from 8080 after a bind fallback). */
    fun getServerAddress(): String? = server.getLocalIpAddress()?.let { "$it:${server.listeningPort()}" }

    suspend fun buildFrameUploadShareInfo(enabled: Boolean): FrameUploadShareInfo {
        if (!enabled) {
            return FrameUploadShareInfo(url = null, qr = null, serverIp = server.getLocalIpAddress())
        }
        return withContext(dispatchers.default) {
            val url = server.getFrameUploadUrl()
            val qr = url?.let { QrCodeGenerator.generate(it, 260) }
            FrameUploadShareInfo(url = url, qr = qr, serverIp = server.getLocalIpAddress())
        }
    }

    suspend fun buildPhotoShareInfo(fileName: String, httpShareEnabled: Boolean): PhotoShareInfo {
        if (!httpShareEnabled) {
            return PhotoShareInfo(url = null, qr = null)
        }
        return withContext(dispatchers.io) {
            val url = server.getPhotoUrl(fileName)
            val qr = url?.let { QrCodeGenerator.generate(it, 280) }
            PhotoShareInfo(url = url, qr = qr)
        }
    }

    /** One QR code for several photos. */
    suspend fun buildPhotoSetShareInfo(fileNames: List<String>, httpShareEnabled: Boolean): PhotoShareInfo {
        val single = fileNames.singleOrNull()
        if (!httpShareEnabled || single != null) return buildPhotoShareInfo(single.orEmpty(), httpShareEnabled)
        return withContext(dispatchers.io) {
            val url = server.getPhotoSetUrl(fileNames)
            PhotoShareInfo(url = url, qr = url?.let { QrCodeGenerator.generate(it, 280) })
        }
    }

    /** Operator-only QR for the gallery index; url/qr are null unless the gallery index is enabled. */
    suspend fun buildGalleryShareInfo(): PhotoShareInfo = withContext(dispatchers.default) {
        val url = server.getGalleryUrl()
        PhotoShareInfo(url = url, qr = url?.let { QrCodeGenerator.generate(it, 260) })
    }

    /** Operator QR for the web remote; url/qr are null while the remote is off or there is no network. */
    suspend fun buildRemoteTriggerShareInfo(): PhotoShareInfo = withContext(dispatchers.default) {
        val url = server.getRemoteTriggerUrl()
        PhotoShareInfo(url = url, qr = url?.let { QrCodeGenerator.generate(it, 260) })
    }

    /** Operator QR for the photo wall; url/qr are null while the wall is off or there is no network. */
    suspend fun buildWallShareInfo(): PhotoShareInfo = withContext(dispatchers.default) {
        val url = server.getWallUrl()
        PhotoShareInfo(url = url, qr = url?.let { QrCodeGenerator.generate(it, 260) })
    }

    /** Ends every link handed out so far (writes a file: not on the main thread, like all rotations). */
    fun revokeAllLinks() = server.revokeAllLinks()

    /** New frame-management link; devices holding the old one lose access immediately. */
    fun rotateFramesToken() = server.rotateFramesToken()

    /** New photo-wall link; screens showing the old one stop updating. */
    fun rotateWallToken() = server.rotateWallToken()

    /** New operator remote link; phones holding the old one lose access immediately. */
    fun rotateRemoteToken() = server.rotateRemoteToken()

    fun stop() {
        server.stop()
    }
}
