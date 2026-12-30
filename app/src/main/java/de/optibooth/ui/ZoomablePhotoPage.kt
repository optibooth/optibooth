package de.optibooth.ui

import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import de.optibooth.R
import java.io.File

@Composable
internal fun ZoomablePhotoPage(
    file: File,
    version: Long = 0L,
    isActivePage: Boolean,
    onScaleChanged: (Float) -> Unit,
    onSingleTap: () -> Unit
) {
    if (de.optibooth.io.MediaFiles.isVideo(file)) {
        LoopingVideoPage(file = file, version = version, playing = isActivePage, onSingleTap = onSingleTap)
        return
    }
    val fileKey = file.absolutePath
    var scale by remember(fileKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(fileKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(fileKey) { mutableFloatStateOf(0f) }
    var animateTransform by remember(fileKey) { mutableStateOf(false) }
    var boxW by remember { mutableFloatStateOf(1f) }
    var boxH by remember { mutableFloatStateOf(1f) }
    var imageWidth by remember(fileKey) { mutableFloatStateOf(0f) }
    var imageHeight by remember(fileKey) { mutableFloatStateOf(0f) }

    val renderedScale by animateFloatAsState(
        targetValue = scale,
        animationSpec = if (animateTransform) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "zoomScale"
    )
    val renderedOffsetX by animateFloatAsState(
        targetValue = offsetX,
        animationSpec = if (animateTransform) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "zoomX"
    )
    val renderedOffsetY by animateFloatAsState(
        targetValue = offsetY,
        animationSpec = if (animateTransform) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "zoomY"
    )

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            animateTransform = false
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        }
    }

    fun clampOffsets(targetScale: Float, x: Float, y: Float): Pair<Float, Float> {
        val imgW = if (imageWidth > 0f) imageWidth else boxW
        val imgH = if (imageHeight > 0f) imageHeight else boxH
        val fitScale = minOf(boxW / imgW, boxH / imgH)
        val fittedW = imgW * fitScale
        val fittedH = imgH * fitScale
        val maxX = ((fittedW * targetScale - boxW) / 2f).coerceAtLeast(0f)
        val maxY = ((fittedH * targetScale - boxH) / 2f).coerceAtLeast(0f)
        return x.coerceIn(-maxX, maxX) to y.coerceIn(-maxY, maxY)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                boxW = coords.size.width.toFloat().coerceAtLeast(1f)
                boxH = coords.size.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(fileKey) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        animateTransform = true
                        if (scale > 1.2f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val targetScale = 2.6f
                            val dx = (boxW / 2f - tapOffset.x) * (targetScale - 1f) * 0.6f
                            val dy = (boxH / 2f - tapOffset.y) * (targetScale - 1f) * 0.6f
                            val (cx, cy) = clampOffsets(targetScale, dx, dy)
                            scale = targetScale
                            offsetX = cx
                            offsetY = cy
                        }
                        onScaleChanged(scale)
                    }
                )
            }
            .pointerInput(fileKey) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || (pointerCount >= 1 && scale > 1.03f)) {
                            animateTransform = false
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid != Offset.Unspecified &&
                                centroid.x.isFinite() &&
                                centroid.y.isFinite() &&
                                zoomChange.isFinite() &&
                                zoomChange > 0f &&
                                panChange.x.isFinite() &&
                                panChange.y.isFinite()
                            ) {
                                val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                if (newScale <= 1.02f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    val actualZoom = if (scale > 0f) newScale / scale else 1f
                                    val cxOffset = centroid.x - boxW / 2f
                                    val cyOffset = centroid.y - boxH / 2f
                                    val nextX = (offsetX - cxOffset) * actualZoom + cxOffset + panChange.x
                                    val nextY = (offsetY - cyOffset) * actualZoom + cyOffset + panChange.y
                                    if (nextX.isFinite() && nextY.isFinite()) {
                                        val (cx, cy) = clampOffsets(newScale, nextX, nextY)
                                        scale = newScale
                                        offsetX = cx
                                        offsetY = cy
                                    }
                                }
                                onScaleChanged(scale)
                            }
                            if (pointerCount >= 2 || scale > 1.03f) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val context = LocalPlatformContext.current
        val request = remember(file.absolutePath, version) {
            ImageRequest.Builder(context)
                .data(file)
                .size(2048)
                .memoryCacheKeyExtra("version", version.toString()) // else the request equals the last one and nothing is loaded
                .build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = stringResource(R.string.cd_detail_captured_photo),
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                val intrinsic = state.painter.intrinsicSize
                if (intrinsic.width.isFinite() && intrinsic.width > 0f &&
                    intrinsic.height.isFinite() && intrinsic.height > 0f
                ) {
                    imageWidth = intrinsic.width
                    imageHeight = intrinsic.height
                }
            },
            loading = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentChampagne, modifier = Modifier.size(36.dp))
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = if (animateTransform) renderedScale else scale
                    scaleY = if (animateTransform) renderedScale else scale
                    translationX = if (animateTransform) renderedOffsetX else offsetX
                    translationY = if (animateTransform) renderedOffsetY else offsetY
                }
        )
    }
}

/** Boomerang clip in the detail view: muted endless loop, plays only on the visible page. */
@Composable
private fun LoopingVideoPage(file: File, version: Long, playing: Boolean, onSingleTap: () -> Unit) {
    val label = androidx.compose.ui.res.stringResource(de.optibooth.R.string.detail_boomerang_badge)
    // VideoView pins itself to the top-left at its native size; size it to the clip's aspect instead.
    val io = LocalDispatchers.current.io
    val aspect by androidx.compose.runtime.produceState(initialValue = 0f, file.absolutePath, version) {
        value = kotlinx.coroutines.withContext(io) {
            runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(file.absolutePath)
                    val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull() ?: 0f
                    val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull() ?: 0f
                    if (w > 0f && h > 0f) w / h else 0f
                } finally {
                    r.release()
                }
            }.getOrDefault(0f)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(file.absolutePath) { detectTapGestures(onTap = { onSingleTap() }) },
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                android.widget.VideoView(ctx).apply {
                    contentDescription = label
                    // Silent: the music of the party goes on.
                    setAudioFocusRequest(android.media.AudioManager.AUDIOFOCUS_NONE)
                    setOnErrorListener { _, _, _ -> true } // else a system dialog in front of the guests
                    setOnPreparedListener { mp ->
                        mp.isLooping = true
                        mp.setVolume(0f, 0f)
                        if (tag == true) start()
                    }
                }
            },
            update = { view ->
                val key = file.absolutePath + "@" + version
                if (view.getTag(de.optibooth.R.id.video_source) != key) {
                    view.setTag(de.optibooth.R.id.video_source, key)
                    view.setVideoPath(file.absolutePath)
                }
                view.tag = playing
                if (playing) view.start() else if (view.isPlaying) view.pause()
            },
            onRelease = { it.stopPlayback() },
            modifier = if (aspect > 0f) Modifier.fillMaxSize().wrapContentSize().aspectRatio(aspect) else Modifier
        )
    }
}
