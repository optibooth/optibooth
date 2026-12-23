package de.optibooth.ui

import androidx.annotation.StringRes
import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.share.PhotoShareCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Share server switches and the operator links/QRs that point at it (frame upload, gallery, web
 * remote, photo wall) plus the footer address. Links follow the preferred network interface, so
 * they are rebuilt whenever sharing settings, the guest hotspot or the device's network change.
 */
internal class ShareLinksController(
    private val share: PhotoShareCoordinator,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val state: SubState<ShareLinksUiState>,
    private val onBanner: (UiText, Boolean) -> Unit
) {
    private val jobs = HashMap<String, Job>()

    /** Starts/stops the server parts for [settings] (sockets: on IO), then rebuilds every link. */
    suspend fun configure(settings: OptiboothSettings) {
        withContext(dispatchers.io) {
            share.configure(
                settings.httpShareEnabled,
                settings.frameUploadWebEnabled,
                settings.galleryIndexEnabled,
                settings.guestGalleryEnabled,
                settings.remoteTriggerAccess,
                settings.photoWallEnabled,
                settings.shareOpenAccess
            )
        }
        refreshAll(settings)
    }

    /** True when [next] changes what the share server serves. */
    fun affectsServer(prev: OptiboothSettings, next: OptiboothSettings): Boolean =
        next.httpShareEnabled != prev.httpShareEnabled ||
            next.frameUploadWebEnabled != prev.frameUploadWebEnabled ||
            next.shareOpenAccess != prev.shareOpenAccess ||
            next.galleryIndexEnabled != prev.galleryIndexEnabled ||
            next.guestGalleryEnabled != prev.guestGalleryEnabled ||
            next.remoteTriggerAccess != prev.remoteTriggerAccess ||
            next.photoWallEnabled != prev.photoWallEnabled

    /** Operator QRs and footer address follow the preferred interface (e.g. the app hotspot coming up). */
    fun refreshAll(settings: OptiboothSettings) {
        refreshFrameUpload(settings)
        refreshGallery(settings)
        refreshRemoteTrigger(settings)
        refreshWall(settings)
        launchLatest("ip") {
            val ip = withContext(dispatchers.io) { share.getServerAddress() }
            state.update { it.copy(serverIp = ip) }
        }
    }

    /**
     * Rebuilds every link once the device has settled on other LAN [addresses] (Wi-Fi switched, new
     * IP). [settings] is null until they are loaded; [configure] builds the first links then.
     */
    @OptIn(FlowPreview::class)
    suspend fun followNetwork(
        addresses: Flow<Set<String>>,
        settings: () -> OptiboothSettings?,
        onRefreshed: () -> Unit
    ) {
        addresses.debounce(NETWORK_SETTLE_MS).distinctUntilChanged().collect {
            settings()?.let { current ->
                refreshAll(current)
                onRefreshed()
            }
        }
    }

    /** Revokes the frame-management link (devices that opened the old one) and shows the new QR. */
    fun renewFrameUpload(settings: OptiboothSettings) {
        if (!settings.frameUploadWebEnabled) return
        renew(R.string.banner_frame_link_renewed, share::rotateFramesToken) { refreshFrameUpload(settings) }
    }

    /** Revokes the photo-wall link (screens that opened the old QR) and shows the new QR. */
    fun renewWall(settings: OptiboothSettings) {
        if (!settings.photoWallEnabled) return
        renew(R.string.banner_wall_link_renewed, share::rotateWallToken) { refreshWall(settings) }
    }

    /** Revokes the operator remote link (phones that scanned the old QR) and shows the new QR. */
    fun renewRemoteTrigger(settings: OptiboothSettings) {
        if (settings.remoteTriggerAccess == RemoteTriggerAccess.OFF) return
        renew(R.string.banner_remote_link_renewed, share::rotateRemoteToken) { refreshRemoteTrigger(settings) }
    }

    /** Ends every link handed out so far, guests' photo links included, and shows new QRs. */
    fun revokeAll(settings: OptiboothSettings) = renew(R.string.banner_all_links_revoked, share::revokeAllLinks) { refreshAll(settings) }

    private fun renew(@StringRes banner: Int, rotate: () -> Unit, refresh: () -> Unit) {
        scope.launch {
            withContext(dispatchers.io) { rotate() }
            refresh()
            onBanner(UiText.Res(banner), false)
        }
    }

    private fun refreshFrameUpload(settings: OptiboothSettings) {
        if (!settings.frameUploadWebEnabled) {
            jobs.remove("upload")?.cancel()
            state.update { it.copy(frameUploadQr = null, frameUploadUrl = null) }
            return
        }
        launchLatest("upload") {
            val info = share.buildFrameUploadShareInfo(enabled = true)
            state.update { it.copy(frameUploadUrl = info.url, frameUploadQr = info.qr) }
        }
    }

    private fun refreshGallery(settings: OptiboothSettings) {
        if (!settings.galleryIndexEnabled || !settings.httpShareEnabled) {
            jobs.remove("gallery")?.cancel()
            state.update { it.copy(galleryQr = null, galleryUrl = null) }
            return
        }
        launchLatest("gallery") {
            val info = share.buildGalleryShareInfo()
            state.update { it.copy(galleryQr = info.qr, galleryUrl = info.url) }
        }
    }

    private fun refreshRemoteTrigger(settings: OptiboothSettings) {
        if (settings.remoteTriggerAccess == RemoteTriggerAccess.OFF) {
            jobs.remove("remote")?.cancel()
            state.update { it.copy(remoteTriggerQr = null, remoteTriggerUrl = null) }
            return
        }
        launchLatest("remote") {
            val info = share.buildRemoteTriggerShareInfo()
            state.update { it.copy(remoteTriggerQr = info.qr, remoteTriggerUrl = info.url) }
        }
    }

    private fun refreshWall(settings: OptiboothSettings) {
        if (!settings.photoWallEnabled || !settings.httpShareEnabled) {
            jobs.remove("wall")?.cancel()
            state.update { it.copy(wallQr = null, wallUrl = null) }
            return
        }
        launchLatest("wall") {
            val info = share.buildWallShareInfo()
            state.update { it.copy(wallQr = info.qr, wallUrl = info.url) }
        }
    }

    /** A newer refresh of the same link supersedes a running one (no stale QR wins the race). */
    private fun launchLatest(key: String, block: suspend () -> Unit) {
        jobs.remove(key)?.cancel()
        jobs[key] = scope.launch { block() }
    }

    companion object {
        /** A Wi-Fi switch reports several steps (lost, connected, DHCP lease); wait for the last one. */
        internal const val NETWORK_SETTLE_MS = 1_000L
    }
}
