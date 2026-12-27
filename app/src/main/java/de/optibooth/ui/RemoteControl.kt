package de.optibooth.ui

import android.graphics.Bitmap
import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.CameraLook
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.MOSAIC_GRID_MAX
import de.optibooth.settings.MOSAIC_GRID_MIN
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.settings.SkinSmoothing
import de.optibooth.settings.isMosaic
import de.optibooth.settings.mosaicColumns
import de.optibooth.share.RemoteIdleScreen
import de.optibooth.share.RemotePreview
import de.optibooth.share.RemoteShutter
import de.optibooth.share.RemoteShutterState
import de.optibooth.share.RemoteShutterStatus
import de.optibooth.share.RemoteStyle
import de.optibooth.share.RemoteStyleKind
import de.optibooth.share.RemoteStyleOption
import de.optibooth.share.RemoteStyleSection
import de.optibooth.ui.components.LookQuickControlState
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** Web remote (`/remote`): same gates as the controls on the booth screen, changes run on the main thread. */
internal class RemoteControl(
    private val screen: () -> OptiboothUiState,
    private val dispatchers: DispatcherProvider,
    private val capture: (onFinished: (File?) -> Unit) -> Boolean,
    private val refreshStorage: suspend () -> Unit,
    private val updateSettings: (SettingsTransform) -> Unit,
    private val wakeScreen: () -> Unit,
    private val templatePreview: suspend (CaptureMode) -> Bitmap?,
    private val framePreview: suspend (String) -> Bitmap?
) : RemoteShutter {

    /** Reported by the activity, which owns both idle timers. */
    @Volatile
    var idleScreen: RemoteIdleScreen? = null

    private val OptiboothUiState.isRemoteOn: Boolean get() = settings.remoteTriggerAccess != RemoteTriggerAccess.OFF

    override fun status(): RemoteShutterStatus = OptiboothViewModel.remoteShutterStatus(screen()).copy(idleScreen = idleScreen)

    override suspend fun trigger(onResult: (File?) -> Unit): Boolean = withContext(dispatchers.mainImmediate) {
        // Space may have been freed outside the app since the last photo.
        if (screen().isRemoteOn && screen().isStorageFull) refreshStorage()
        val s = screen()
        s.isRemoteOn && OptiboothViewModel.remoteShutterStatus(s).state == RemoteShutterState.READY && capture(onResult)
    }

    override suspend fun wake(): Boolean = withContext(dispatchers.mainImmediate) {
        screen().isRemoteOn.also { if (it) wakeScreen() }
    }

    override fun style(): RemoteStyle? = screen().let { s ->
        if (s.isRemoteOn && s.settings.remoteStyleEnabled) RemoteStyles.of(s) else null
    }

    override suspend fun selectStyle(kind: RemoteStyleKind, id: String): Boolean = withContext(dispatchers.mainImmediate) {
        val s = screen()
        if (style()?.has(kind, id) != true) return@withContext false
        if (OptiboothViewModel.remoteShutterStatus(s).state != RemoteShutterState.READY) return@withContext false
        updateSettings(RemoteStyles.transform(kind, id))
        // The choice shows on the booth screen, so it must not stay dark.
        wakeScreen()
        true
    }

    override suspend fun stylePreview(kind: RemoteStyleKind, id: String): RemotePreview? {
        if (style()?.has(kind, id) != true) return null
        val bitmap = when (kind) {
            RemoteStyleKind.TEMPLATE -> templatePreview(CaptureMode.valueOf(id))
            RemoteStyleKind.FRAME -> framePreview(id)
            else -> null
        } ?: return null
        return withContext(dispatchers.default) {
            val png = bitmap.hasAlpha()
            val out = ByteArrayOutputStream(32 * 1024)
            val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            if (bitmap.compress(format, PREVIEW_JPEG_QUALITY, out)) RemotePreview(out.toByteArray(), png) else null
        }
    }

    private companion object {
        const val PREVIEW_JPEG_QUALITY = 82
    }
}

/** The choices of the template and look menus of the booth screen, as the web remote offers them. */
internal object RemoteStyles {
    private const val APP_LOOK = "app:"
    private const val CAMERA_LOOK = "camera:"

    fun of(s: OptiboothUiState): RemoteStyle = RemoteStyle(
        listOfNotNull(
            RemoteStyleSection(RemoteStyleKind.TEMPLATE, templates(s)),
            RemoteStyleSection(RemoteStyleKind.MOSAIC_GRID, mosaicGrids(s)).takeIf { s.boothSettings.captureMode.isMosaic },
            RemoteStyleSection(RemoteStyleKind.FRAME, frames(s)),
            RemoteStyleSection(RemoteStyleKind.LOOK, looks(s)),
            RemoteStyleSection(RemoteStyleKind.SKIN, skin(s)).takeIf { s.cameraLooks.skin.isNotEmpty() }
        )
    )

    /** Only for ids that [of] offers. */
    fun transform(kind: RemoteStyleKind, id: String): SettingsTransform = when (kind) {
        RemoteStyleKind.TEMPLATE -> { s -> s.copy(captureMode = CaptureMode.valueOf(id)) }
        RemoteStyleKind.MOSAIC_GRID -> { s -> s.copy(mosaicGrid = id.toInt()) }
        RemoteStyleKind.FRAME -> { s -> s.copy(selectedFrameId = id) }
        RemoteStyleKind.LOOK -> { s ->
            if (id.startsWith(CAMERA_LOOK)) {
                LookQuickControlState.withCameraLook(s, CameraLook.valueOf(id.removePrefix(CAMERA_LOOK)))
            } else {
                LookQuickControlState.withPhotoLook(s, PhotoLook.valueOf(id.removePrefix(APP_LOOK)))
            }
        }
        RemoteStyleKind.SKIN -> { s -> s.copy(skinSmoothing = SkinSmoothing.valueOf(id)) }
    }

    private fun templates(s: OptiboothUiState): List<RemoteStyleOption> {
        val settings = s.boothSettings
        return captureModeGroups.flatMap { (group, modes) ->
            modes.filter { it.isAvailable(s.cameraTraits.hasLiveView) }.map { mode ->
                val look = if (mode.isMosaic) "${settings.frameText}|${settings.mosaicGrid}" else settings.frameText
                RemoteStyleOption(
                    id = mode.name,
                    selected = mode == settings.captureMode,
                    labelRes = mode.labelRes,
                    groupRes = group,
                    previewVersion = version(look)
                )
            }
        }
    }

    private fun mosaicGrids(s: OptiboothUiState): List<RemoteStyleOption> {
        val current = mosaicColumns(s.settings.mosaicGrid)
        return (MOSAIC_GRID_MIN..MOSAIC_GRID_MAX).map { RemoteStyleOption(id = "$it", selected = it == current, name = "$it") }
    }

    private fun frames(s: OptiboothUiState): List<RemoteStyleOption> =
        LookQuickControlState.quickControlFrames(s.availableFrames, noneLabel = "", randomLabel = "").map { frame ->
            RemoteStyleOption(
                id = frame.id,
                selected = frame.id == s.settings.selectedFrameId,
                labelRes = when (frame.id) {
                    LookQuickControlState.NO_FRAME_ID -> R.string.common_none
                    LookQuickControlState.RANDOM_FRAME_ID -> R.string.common_random
                    else -> null
                },
                name = frame.label,
                previewVersion = frame.file?.let { version("${s.settings.frameText}|${s.frameRevision}") }
            )
        }

    private fun looks(s: OptiboothUiState): List<RemoteStyleOption> {
        val cameraLook = LookQuickControlState.activeCameraLook(s.settings, s.cameraLooks)
        return PhotoLook.entries.map {
            RemoteStyleOption(APP_LOOK + it.name, selected = cameraLook == null && it == s.settings.photoLook, labelRes = it.labelRes)
        } + LookQuickControlState.cameraLookChoices(s.cameraLooks).map {
            RemoteStyleOption(CAMERA_LOOK + it.name, selected = it == cameraLook, labelRes = it.labelRes)
        }
    }

    private fun skin(s: OptiboothUiState): List<RemoteStyleOption> = s.cameraLooks.skin.map {
        RemoteStyleOption(it.name, selected = it == (s.settings.skinSmoothing ?: SkinSmoothing.OFF), labelRes = it.labelRes)
    }

    private fun version(look: String): String = Integer.toHexString(look.hashCode())
}
