package de.optibooth.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.optibooth.R
import de.optibooth.settings.CollageChoice
import de.optibooth.ui.components.reportsTouches
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.collections.immutable.ImmutableSet

private fun dayOf(epochMs: Long): LocalDate = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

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
    /** Marked photos, null while a tap opens a photo, see [GalleryUiState.marked]. */
    marked: ImmutableSet<File>? = null,
    markedShare: MarkedShare? = null,
    /** Sharing over the network is switched on. */
    canShowQr: Boolean = false,
    deleteRequest: DeleteRequest? = null,
    onAction: (OptiboothAction) -> Unit,
    versions: Map<String, Long> = emptyMap(),
    onOpenCollageEditor: (File?) -> Unit,
    onClose: () -> Unit
) {
    if (deleteRequest != null) {
        DeletePhotosDialog(
            request = deleteRequest,
            onConfirm = { withShots -> onAction(OptiboothAction.DeletePhotos(deleteRequest.files, withShots)) },
            onDismiss = { onAction(OptiboothAction.CancelDelete) }
        )
    }
    if (markedShare != null) {
        MarkedQrDialog(markedShare, onAllowNetwork, wifiQr, wifiSsid, onDismiss = { onAction(OptiboothAction.CloseQr) })
    }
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
            onDelete = { onAction(OptiboothAction.AskToDelete(listOf(it))) },
            onShare = { onAction(OptiboothAction.SharePhotos(listOf(it))) },
            onOpenCollageEditor = { file -> onOpenCollageEditor(file) },
            onDismiss = { if (fromReview) onClose() else onSelectPhoto(null) }
        )
        return
    }

    BackHandler(enabled = marked != null) { onAction(OptiboothAction.MarkPhotos(false)) }
    val days = remember(files, versions) { files.groupBy { dayOf(versions[it.absolutePath] ?: 0L) } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .safeDrawingPadding()
    ) {
        val isCompact = maxWidth < 600.dp
        val showsLabels = maxWidth >= 960.dp
        val outerPad = if (isCompact) 14.dp else 24.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPad)
        ) {
            if (marked != null) {
                MarkedBar(files = files, marked = marked, isCompact = isCompact, showsLabels = showsLabels, onAction = onAction) {
                    if (!isCompact) MarkedActions(marked, showsLabels, canShowQr, onAction)
                }
            } else {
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
            }

            Spacer(modifier = Modifier.height(14.dp))
            if (isCompact && marked != null) Row(
                // Too narrow for one bar: the actions take the place of the switch, which rests meanwhile.
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MarkedActions(marked, showsLabels, canShowQr, onAction)
            } else Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OptionSegments(
                        options = listOf(false, true),
                        selected = showsOriginals,
                        optionLabel = { stringResource(if (it) R.string.gallery_set_originals else R.string.gallery_set_photos) },
                        onSelect = onShowOriginals,
                        maxWidth = 360.dp,
                        optionEnabled = { marked == null || it == showsOriginals }
                    )
                }
                if (files.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    GlassIconPill(
                        icon = Icons.Rounded.Checklist,
                        label = if (isCompact) null else stringResource(R.string.gallery_mark),
                        contentDescription = stringResource(R.string.cd_gallery_mark),
                        tint = if (marked != null) AccentChampagne else Color.White,
                        highlighted = marked != null,
                        checked = marked != null,
                        onClick = { onAction(OptiboothAction.MarkPhotos(marked == null)) }
                    )
                }
            }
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
                    days.forEach { (day, ofDay) ->
                        item(key = day.toString(), span = { GridItemSpan(maxLineSpan) }, contentType = "day") {
                            DayHeader(
                                day = day,
                                isMarked = marked?.containsAll(ofDay),
                                onToggle = { onAction(OptiboothAction.ToggleMarked(ofDay)) }
                            )
                        }
                        items(ofDay, key = { it.absolutePath }, contentType = { "photo" }) { file ->
                            GalleryThumbItem(
                                file = file,
                                version = versions[file.absolutePath] ?: 0L,
                                isMarked = marked?.contains(file),
                                onClick = { if (marked != null) onAction(OptiboothAction.ToggleMarked(listOf(file))) else onSelectPhoto(file) },
                                onLongClick = { onAction(OptiboothAction.ToggleMarked(listOf(file))) }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Replaces the title while photos are marked: how many, and what to do with them. */
@Composable
private fun MarkedBar(
    files: List<File>,
    marked: ImmutableSet<File>,
    isCompact: Boolean,
    showsLabels: Boolean,
    onAction: (OptiboothAction) -> Unit,
    actions: @Composable () -> Unit
) {
    val allMarked = files.isNotEmpty() && marked.size == files.size
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassIconPill(
            icon = Icons.Rounded.Close,
            label = null,
            contentDescription = stringResource(R.string.cd_gallery_mark_end),
            tint = Color.White,
            highlighted = false,
            onClick = { onAction(OptiboothAction.MarkPhotos(false)) }
        )
        val count = pluralStringResource(R.plurals.gallery_marked, marked.size, marked.size)
        Text(
            text = count,
            color = Color.White,
            fontSize = if (isCompact) 19.sp else 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f).semantics {
                contentDescription = count
                liveRegion = LiveRegionMode.Polite
            }
        )
        GlassIconPill(
            icon = if (allMarked) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
            label = if (showsLabels) stringResource(if (allMarked) R.string.gallery_mark_none else R.string.gallery_mark_all) else null,
            contentDescription = stringResource(if (allMarked) R.string.gallery_mark_none else R.string.gallery_mark_all),
            tint = Color.White,
            highlighted = false,
            onClick = { onAction(OptiboothAction.ToggleMarked(files)) }
        )
        actions()
    }
}

/** What to do with the marked photos. Delete stays in its place whatever is marked: nothing may slide under the finger. */
@Composable
private fun MarkedActions(marked: ImmutableSet<File>, showsLabels: Boolean, canShowQr: Boolean, onAction: (OptiboothAction) -> Unit) {
    if (marked.isEmpty()) return
    val list = marked.toList()

    @Composable
    fun action(icon: ImageVector, @StringRes label: Int, @StringRes description: Int = label, tint: Color = AccentChampagne, onClick: () -> OptiboothAction) = GlassIconPill(
        icon = icon,
        label = if (showsLabels) stringResource(label) else null,
        contentDescription = stringResource(description),
        tint = tint,
        highlighted = false,
        onClick = { onAction(onClick()) }
    )
    if (list.size <= CollageChoice.MAX_PHOTOS && list.none { de.optibooth.io.MediaFiles.isVideo(it) }) {
        action(Icons.Rounded.AutoAwesomeMosaic, R.string.gallery_collage_short, R.string.cd_gallery_collage_of_marked) { OptiboothAction.CollageOf(list) }
    }
    if (canShowQr) action(Icons.Rounded.QrCode2, R.string.detail_qr_code, R.string.cd_gallery_qr_of_marked) { OptiboothAction.ShowQrOf(list) }
    action(Icons.Rounded.Share, R.string.common_share) { OptiboothAction.SharePhotos(list) }
    action(Icons.Rounded.DeleteOutline, R.string.common_delete, tint = StatusRed) { OptiboothAction.AskToDelete(list) }
}

@Composable
private fun MarkedQrDialog(share: MarkedShare, onAllowNetwork: (() -> Unit)?, wifiQr: Bitmap?, wifiSsid: String?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = AccentChampagne,
        title = {
            Text(
                pluralStringResource(R.plurals.gallery_qr_title, share.count, share.count),
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).reportsTouches(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                QrShareCard(qrBitmap = share.qr, qrSizeDp = 240, isOffline = share.qr == null, onAllowNetwork = onAllowNetwork, wifiQr = wifiQr, wifiSsid = wifiSsid)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close), color = AccentChampagne) } }
    )
}

/** [isMarked]: all photos of the day; null while nothing is being marked. */
@Composable
private fun DayHeader(day: LocalDate, isMarked: Boolean?, onToggle: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val text = remember(day, locale) {
        day.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy"), locale))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (isMarked != null) Modifier.toggleable(isMarked, role = Role.Checkbox) { onToggle() } else Modifier.semantics { heading() })
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (isMarked != null) MarkIcon(isMarked)
    }
}

@Composable
private fun MarkIcon(isMarked: Boolean, modifier: Modifier = Modifier) {
    Icon(
        imageVector = if (isMarked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = null, // the row or photo says whether it is marked
        tint = if (isMarked) AccentChampagne else Color.White,
        modifier = modifier.size(26.dp)
    )
}

/** Names what goes; the shots of collages stay unless the operator wants them gone, too. */
@Composable
private fun DeletePhotosDialog(request: DeleteRequest, onConfirm: (withShots: Boolean) -> Unit, onDismiss: () -> Unit) {
    var withShots by remember(request) { mutableStateOf(false) }
    val count = request.files.size
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        textContentColor = TextSecondary,
        icon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = StatusRed) },
        title = {
            Text(pluralStringResource(if (request.areOriginals) R.plurals.gallery_delete_originals_title else R.plurals.gallery_delete_title, count, count))
        },
        text = {
            Column {
                Text(stringResource(if (request.areOriginals) R.string.detail_delete_original_body else R.string.detail_delete_confirm_body))
                if (request.shotsLeft > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(withShots, role = Role.Checkbox) { withShots = it }
                            .heightIn(min = 48.dp)
                    ) {
                        Checkbox(checked = withShots, onCheckedChange = null, modifier = Modifier.padding(horizontal = 8.dp))
                        Text(pluralStringResource(R.plurals.gallery_delete_shots, request.shotsLeft, request.shotsLeft), color = Color.White)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(withShots) },
                colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
            ) { Text(stringResource(R.string.common_delete), fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = Color.White) }
        }
    )
}

@Composable
private fun GalleryThumbItem(
    file: File,
    version: Long,
    /** Null while nothing is being marked. */
    isMarked: Boolean?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalPlatformContext.current
    val timeLabel = remember(version) { Instant.ofEpochMilli(version).atZone(ZoneId.systemDefault()).format(TIME) }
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
            .then(
                if (isMarked == true) Modifier.border(3.dp, AccentChampagne, RoundedCornerShape(14.dp))
                else Modifier.border(1.dp, glassBorderBrush(), RoundedCornerShape(14.dp))
            )
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = stringResource(R.string.cd_gallery_mark),
                onLongClick = onLongClick
            )
            .semantics { if (isMarked != null) toggleableState = ToggleableState(isMarked) },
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
        if (isMarked != null) {
            if (isMarked) Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            MarkIcon(
                isMarked,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            )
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
