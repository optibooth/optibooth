package de.optibooth.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.optibooth.R
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "HH:mm" for today's photos, otherwise with the day – a multi-day event stays unambiguous. */
private fun galleryTimeLabel(epochMs: Long, dayPattern: String): String {
    val instant = Instant.ofEpochMilli(epochMs)
    val zone = ZoneId.systemDefault()
    val sameDay = instant.atZone(zone).toLocalDate() == java.time.LocalDate.now(zone)
    return DateTimeFormatter.ofPattern(if (sameDay) "HH:mm" else dayPattern).withZone(zone).format(instant)
}

@Composable
internal fun GalleryOverlay(
    files: List<File>,
    showsOriginals: Boolean = false,
    onShowOriginals: (Boolean) -> Unit = {},
    selectedFile: File?,
    selectedQr: Bitmap?,
    isOffline: Boolean = false,
    /** Not null: phones cannot reach the booth until Android was asked. */
    onAllowNetwork: (() -> Unit)? = null,
    /** The photo on screen was just taken, see [GalleryUiState.fromReview]. */
    fromReview: Boolean = false,
    wifiQr: Bitmap? = null,
    wifiSsid: String? = null,
    onImportPhoto: () -> Unit,
    onSelectPhoto: (File?) -> Unit,
    onDeletePhoto: (File) -> Unit,
    onSharePhoto: (File) -> Unit,
    versions: Map<String, Long> = emptyMap(),
    onOpenCollageEditor: (File?) -> Unit,
    onClose: () -> Unit
) {
    if (selectedFile != null) {
        PhotoDetailOverlay(
            files = files,
            versions = versions,
            selectedFile = selectedFile,
            qrBitmap = selectedQr,
            isOffline = isOffline,
            onAllowNetwork = onAllowNetwork,
            openQrRightAway = fromReview,
            wifiQr = wifiQr,
            wifiSsid = wifiSsid,
            actionLabel = stringResource(if (fromReview) R.string.common_done else R.string.common_back),
            onSelectPhoto = onSelectPhoto,
            onDelete = onDeletePhoto,
            isOriginal = showsOriginals,
            onShare = onSharePhoto,
            onOpenCollageEditor = { file -> onOpenCollageEditor(file) },
            onDismiss = { if (fromReview) onClose() else onSelectPhoto(null) }
        )
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .safeDrawingPadding()
    ) {
        val isCompact = maxWidth < 600.dp
        val outerPad = if (isCompact) 14.dp else 24.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPad)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (!isCompact) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = AccentChampagne,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = stringResource(R.string.common_gallery_count, files.size),
                        color = Color.White,
                        fontSize = if (isCompact) 19.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassIconPill(
                        icon = Icons.Rounded.AutoAwesomeMosaic,
                        label = stringResource(if (isCompact) R.string.gallery_collage_short else R.string.common_collage_studio),
                        contentDescription = stringResource(R.string.cd_gallery_open_collage_studio),
                        tint = AccentChampagne,
                        highlighted = true,
                        onClick = { onOpenCollageEditor(null) }
                    )
                    GlassIconPill(
                        icon = Icons.Rounded.AddPhotoAlternate,
                        label = if (isCompact) null else stringResource(R.string.common_import_image),
                        contentDescription = stringResource(R.string.common_import_image),
                        tint = AccentChampagne,
                        highlighted = false,
                        onClick = onImportPhoto
                    )
                    GlassIconPill(
                        icon = Icons.Rounded.Close,
                        label = null,
                        contentDescription = stringResource(R.string.common_close),
                        tint = Color.White,
                        highlighted = false,
                        onClick = onClose
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            OptionSegments(
                options = listOf(false, true),
                selected = showsOriginals,
                optionLabel = { stringResource(if (it) R.string.gallery_set_originals else R.string.gallery_set_photos) },
                onSelect = onShowOriginals,
                maxWidth = 360.dp
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (files.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = AccentChampagne.copy(alpha = 0.45f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.gallery_empty_title),
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.gallery_empty_body),
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onImportPhoto,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.common_import_image), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (isCompact) 152.dp else 220.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 12.dp),
                    contentPadding = PaddingValues(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(files, key = { it.absolutePath }) { file ->
                        GalleryThumbItem(
                            file = file,
                            version = versions[file.absolutePath] ?: 0L,
                            onClick = { onSelectPhoto(file) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryThumbItem(
    file: File,
    version: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalPlatformContext.current
    var timeLabel by remember(file.absolutePath) { mutableStateOf("") }
    val io = LocalDispatchers.current.io
    val dayPattern = stringResource(R.string.gallery_day_time_pattern)
    LaunchedEffect(file.absolutePath, dayPattern) {
        timeLabel = withContext(io) {
            galleryTimeLabel(file.lastModified(), dayPattern)
        }
    }
    val imageRequest = remember(file.absolutePath, version) {
        ImageRequest.Builder(context)
            .data(file)
            .size(420)
            .memoryCacheKeyExtra("version", version.toString()) // else the request equals the last one and nothing is loaded
            .crossfade(220)
            .build()
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.5f)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .border(1.dp, glassBorderBrush(), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = imageRequest,
            contentDescription = null, // the time below says which photo it is
            contentScale = ContentScale.Crop,
            loading = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentChampagne, modifier = Modifier.size(24.dp))
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        if (de.optibooth.io.MediaFiles.isVideo(file)) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Rounded.AllInclusive,
                    contentDescription = stringResource(R.string.detail_boomerang_badge),
                    tint = Color.White,
                    modifier = Modifier.padding(5.dp).size(16.dp)
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = 0.62f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        ) {
            Text(
                text = timeLabel,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}
