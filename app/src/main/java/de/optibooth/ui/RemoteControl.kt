package de.optibooth.ui

import android.graphics.Bitmap
import de.optibooth.R
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.BOOMERANG_SEC_RANGE
import de.optibooth.settings.CameraLook
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.MOSAIC_COLUMNS_RANGE
import de.optibooth.settings.isComposite
import de.optibooth.settings.isMosaic
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.RemoteTriggerAccess
import de.optibooth.settings.SkinSmoothing
import de.optibooth.share.RemoteIdleScreen
import de.optibooth.share.RemotePreview
import de.optibooth.share.RemoteShutter
import de.optibooth.share.RemoteShutterState
import de.optibooth.share.RemoteShutterStatus
import de.optibooth.share.RemoteStyle
import de.optibooth.share.RemoteStyleKind
import de.optibooth.share.RemoteStyleOption
import de.optibooth.share.RemoteStyleSection
import de.optibooth.ui.components.FrameChoice
import de.optibooth.ui.components.LookQuickControlState
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** Web remote (`/remote`): same gates as the controls on the booth screen, changes run on the main thread. */
internal class RemoteControl(
    private val screen: () -> OptiboothUiState,
    private val dispatchers: DispatcherProvider,
    private val capture: (onFinished: (File?) -> Unit) -> Boolean,
    private val recheckStorage: () -> Unit,
    private val updateSettings: (SettingsTransform) -> Unit,
    private val wakeScreen: () -> Unit,
    private val templatePreview: suspend (CaptureMode) -> Bitmap?,
    private val framePreview: suspend (String) -> Bitmap?
) : RemoteShutter {

    /** Reported by the activity, which owns both idle timers. */
    @Volatile
    var idleScreen: RemoteIdleScreen? = null

    private val OptiboothUiState.isRemoteOn: Boolean get() = settings.remoteTriggerAccess != RemoteTriggerAccess.OFF

    override fun status(): RemoteShutterStatus {
        if (screen().isStorageFull) recheckStorage()
        return currentStatus()
    }

    private fun currentStatus(): RemoteShutterStatus = OptiboothViewModel.remoteShutterStatus(screen()).copy(idleScreen = idleScreen)

    override suspend fun trigger(onResult: (File?) -> Unit): Boolean = withContext(dispatchers.mainImmediate) {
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
    private const val OWN_COLORS = "own"

    fun of(s: OptiboothUiState): RemoteStyle = RemoteStyle(
        listOfNotNull(
            RemoteStyleSection(RemoteStyleKind.TEMPLATE, templates(s)),
            RemoteStyleSection(RemoteStyleKind.COLLAGE_STYLE, collageStyles(s)).takeIf { s.boothSettings.captureMode.isComposite },
            RemoteStyleSection(RemoteStyleKind.COLLAGE_COLOR, collageColors(s)).takeIf { s.boothSettings.captureMode.isComposite },
            RemoteStyleSection(RemoteStyleKind.MOSAIC_TILES, mosaicTiles(s)).takeIf { s.boothSettings.captureMode.isMosaic },
            RemoteStyleSection(RemoteStyleKind.BOOMERANG_LENGTH, lengths(s)).takeIf { s.boothSettings.captureMode == CaptureMode.BOOMERANG },
            RemoteStyleSection(RemoteStyleKind.FRAME, frames(s)),
            RemoteStyleSection(RemoteStyleKind.FRAME_COLOR, frameColors(s)).takeIf { FrameChoice.wearsColor(FrameChoice.shown(s.boothSettings), s.availableFrames) },
            RemoteStyleSection(RemoteStyleKind.LOOK, looks(s)),
            RemoteStyleSection(RemoteStyleKind.SKIN, skin(s)).takeIf { s.cameraLooks.skin.isNotEmpty() }
        )
    )

    /** Only for ids that [of] offers. */
    fun transform(kind: RemoteStyleKind, id: String): SettingsTransform = when (kind) {
        RemoteStyleKind.TEMPLATE -> { s -> s.copy(captureMode = CaptureMode.valueOf(id)) }
        RemoteStyleKind.COLLAGE_STYLE -> { s -> s.copy(collageStyle = CollageStyle.valueOf(id)) }
        RemoteStyleKind.COLLAGE_COLOR -> { s -> s.copy(collageColor = s.collageLook.colorFor(CollageColor.valueOf(id))) }
        RemoteStyleKind.MOSAIC_TILES -> { s -> s.copy(mosaicGrid = id.toInt()) }
        RemoteStyleKind.BOOMERANG_LENGTH -> { s -> s.copy(boomerangSec = id.toInt()) }
        RemoteStyleKind.FRAME -> { s -> FrameChoice.select(s, id) }
        RemoteStyleKind.FRAME_COLOR -> { s -> s.copy(frameColor = CollageColor.entries.firstOrNull { it.name == id }) }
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
        return captureModeGroups(settings.occasion, settings.captureMode).flatMap { (group, modes) ->
            modes.filter { it.isAvailable(s.cameraTraits.hasLiveView) }.map { mode ->
                RemoteStyleOption(
                    id = mode.name,
                    selected = mode == settings.captureMode,
                    labelRes = mode.labelRes,
                    groupRes = group,
                    previewVersion = version("${settings.collageTitle}|${settings.collageLook.on(mode)}")
                )
            }
        }
    }

    private fun collageStyles(s: OptiboothUiState): List<RemoteStyleOption> =
        CollageStyle.entries.map { RemoteStyleOption(id = it.name, selected = it == s.settings.collageStyle, labelRes = it.labelRes) }

    private fun collageColors(s: OptiboothUiState): List<RemoteStyleOption> =
        CollageColor.entries.map { RemoteStyleOption(id = it.name, selected = it == s.settings.collageLook.shownColor, labelRes = it.labelRes) }

    private fun mosaicTiles(s: OptiboothUiState): List<RemoteStyleOption> =
        MOSAIC_COLUMNS_RANGE.map { RemoteStyleOption(id = it.toString(), selected = it == s.settings.collageLook.mosaicColumns, name = "$it × $it") }

    private fun lengths(s: OptiboothUiState): List<RemoteStyleOption> =
        BOOMERANG_SEC_RANGE.map { RemoteStyleOption(id = it.toString(), selected = it == s.settings.boomerangSec, name = "$it s") }

    private fun frames(s: OptiboothUiState): List<RemoteStyleOption> =
        LookQuickControlState.quickControlFrames(s.availableFrames, s.settings, noneLabel = "", randomLabel = "").map { frame ->
            RemoteStyleOption(
                id = frame.id,
                selected = frame.id == FrameChoice.shown(s.settings),
                labelRes = when (frame.id) {
                    LookQuickControlState.NO_FRAME_ID -> R.string.common_none
                    LookQuickControlState.RANDOM_FRAME_ID -> R.string.common_random
                    else -> null
                },
                name = frame.label,
                previewVersion = if (frame.isFrame) version("${s.settings.frameText}|${s.frameRevision}|${s.settings.frameColor.takeIf { frame.paper != null }}") else null
            )
        }

    private fun frameColors(s: OptiboothUiState): List<RemoteStyleOption> =
        listOf(RemoteStyleOption(OWN_COLORS, selected = s.settings.frameColor == null, labelRes = R.string.color_original)) +
            CollageColor.entries.map { RemoteStyleOption(id = it.name, selected = it == s.settings.frameColor, labelRes = it.labelRes) }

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
