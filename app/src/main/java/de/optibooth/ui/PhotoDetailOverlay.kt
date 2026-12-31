package de.optibooth.ui

import androidx.compose.runtime.SideEffect
import de.optibooth.ui.components.reportsTouches
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.LocalActivity
import android.os.Build
import android.content.pm.ActivityInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.ui.graphics.FilterQuality
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Image
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoDetailOverlay(
    files: List<File>,
    versions: Map<String, Long> = emptyMap(),
    selectedFile: File,
    qrBitmap: Bitmap?,
    wifiQr: Bitmap? = null,
    wifiSsid: String? = null,
    /** No network: an explanation takes the place of the QR code. */
    isOffline: Boolean = false,
    onAllowNetwork: (() -> Unit)? = null,
    /** Narrow screens keep the QR code in a sheet; a photo just taken shows it at once. */
    openQrRightAway: Boolean = false,
    actionLabel: String,
    onSelectPhoto: (File?) -> Unit,
    onDelete: ((File) -> Unit)? = null,
    /** An unedited shot: photos made of it lose more than the picture when it is deleted. */
    isOriginal: Boolean = false,
    onShare: ((File) -> Unit)? = null,
    onOpenCollageEditor: ((File) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val initialIndex = remember(files, selectedFile) {
        files.indexOfFirst { it.absolutePath == selectedFile.absolutePath }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { files.size.coerceAtLeast(1) })
    val scope = rememberCoroutineScope()

    var showControls by remember { mutableStateOf(true) }
    var showQrSheet by remember { mutableStateOf(openQrRightAway) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableFloatStateOf(1f) }

    // On a wide screen the code stands beside the photo, there is no sheet to close.
    var isSheetOnShow by remember { mutableStateOf(false) }
    BackHandler {
        when {
            showDeleteConfirm -> showDeleteConfirm = false
            isSheetOnShow -> showQrSheet = false
            else -> onDismiss()
        }
    }

    // Read the latest list/selection inside the long-lived collector; capturing the parameters
    // directly would freeze them at first composition and desync pager page and VM selection.
    val latestFiles by rememberUpdatedState(files)
    val latestSelected by rememberUpdatedState(selectedFile)
    val latestOnSelect by rememberUpdatedState(onSelectPhoto)

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            currentZoom = 1f
            val fileAtPage = latestFiles.getOrNull(page)
            if (fileAtPage != null && fileAtPage.absolutePath != latestSelected.absolutePath) {
                latestOnSelect(fileAtPage)
            }
        }
    }

    // External selection changes (e.g. next photo after a delete) move the pager, but never
    // while the user is dragging.
    LaunchedEffect(initialIndex, files.size) {
        if (files.isNotEmpty() && !pagerState.isScrollInProgress && pagerState.currentPage != initialIndex) {
            pagerState.scrollToPage(initialIndex)
        }
    }

    val currentFile = files.getOrNull(pagerState.currentPage) ?: selectedFile
    // The QR is generated for the VM selection; only show it when it belongs to the visible photo.
    val qrBitmap = qrBitmap.takeIf { currentFile.absolutePath == selectedFile.absolutePath }
    var pendingDelete by remember { mutableStateOf<File?>(null) }
    val datePattern = stringResource(R.string.detail_date_pattern)
    val detailDateFormatter = remember(datePattern) {
        DateTimeFormatter.ofPattern(datePattern).withZone(ZoneId.systemDefault())
    }
    var formattedDate by remember(currentFile.absolutePath) { mutableStateOf("") }
    val io = LocalDispatchers.current.io
    LaunchedEffect(currentFile.absolutePath, detailDateFormatter) {
        formattedDate = withContext(io) {
            detailDateFormatter.format(Instant.ofEpochMilli(currentFile.lastModified()))
        }
    }

    HdrScreenEffect()

    // Clips can be shared and deleted; the collage editor works on stills only.
    val isClip = de.optibooth.io.MediaFiles.isVideo(currentFile)
    val actions = detailActions(
        actionLabel = actionLabel,
        onShare = onShare?.let { share -> { share(currentFile) } },
        onOpenCollage = if (isClip) null else onOpenCollageEditor?.let { open -> { open(currentFile) } },
        isClip = isClip,
        onDelete = onDelete?.let {
            {
                pendingDelete = currentFile
                showDeleteConfirm = true
            }
        },
        onDone = onDismiss
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val isWideLandscape = maxWidth >= 780.dp
        val isNarrow = maxWidth < 600.dp
        val showSidePanel = isWideLandscape && showControls && currentZoom <= 1.05f

        Row(modifier = Modifier.fillMaxSize()) {
            // Left / Main Photo Viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                HorizontalPager(
                    state = pagerState,
                    key = { page -> files.getOrNull(page)?.absolutePath ?: page },
                    userScrollEnabled = currentZoom <= 1.03f && !showDeleteConfirm,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val pageFile = files.getOrNull(page) ?: selectedFile

                    ZoomablePhotoPage(
                        file = pageFile,
                        version = versions[pageFile.absolutePath] ?: 0L,
                        isActivePage = page == pagerState.currentPage,
                        onScaleChanged = { newScale ->
                            if (page == pagerState.currentPage) {
                                currentZoom = newScale
                            }
                        },
                        onSingleTap = { showControls = !showControls }
                    )
                }

                // Top HUD bar
                androidx.compose.animation.AnimatedVisibility(
                    visible = showControls,
                    enter = fadeIn(BoothMotion.quick()),
                    exit = fadeOut(BoothMotion.quick()),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .safeDrawingPadding()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconPill(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                label = actionLabel,
                                contentDescription = actionLabel,
                                tint = Color.White,
                                highlighted = false,
                                onClick = onDismiss
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = GlassBg,
                                modifier = Modifier.border(1.dp, glassBorderBrush(), RoundedCornerShape(20.dp))
                            ) {
                                Text(
                                    text = stringResource(R.string.detail_page_counter, pagerState.currentPage + 1, files.size.coerceAtLeast(1)),
                                    color = AccentChampagne,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                            if (currentZoom > 1.05f) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = GlassBg,
                                    modifier = Modifier.border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(20.dp))
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.1f×", currentZoom),
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        if (!isWideLandscape && (qrBitmap != null || isOffline)) {
                            GlassIconPill(
                                icon = if (isOffline) Icons.Rounded.WifiOff else Icons.Rounded.QrCode2,
                                label = stringResource(R.string.detail_qr_code),
                                contentDescription = stringResource(R.string.cd_detail_show_qr),
                                tint = AccentChampagne,
                                highlighted = showQrSheet,
                                onClick = { showQrSheet = true }
                            )
                        }
                    }
                }

                // Prev / Next Arrow Buttons
                if (showControls && currentZoom <= 1.05f && files.size > 1) {
                    if (pagerState.currentPage > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 16.dp)
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(GlassBg)
                                .border(1.dp, glassBorderBrush(), CircleShape)
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = stringResource(R.string.cd_detail_previous_photo),
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    if (pagerState.currentPage < files.lastIndex) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 16.dp)
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(GlassBg)
                                .border(1.dp, glassBorderBrush(), CircleShape)
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = stringResource(R.string.cd_detail_next_photo),
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                // Compact Bottom Action Bar (hidden when side panel is visible)
                androidx.compose.animation.AnimatedVisibility(
                    visible = showControls && !showSidePanel,
                    enter = fadeIn(BoothMotion.quick()),
                    exit = fadeOut(BoothMotion.quick()),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xD90E1014))
                            .safeDrawingPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            if (!isNarrow) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Column {
                                Text(
                                    text = formattedDate,
                                    color = Color.White,
                                    fontSize = if (isNarrow) 12.sp else 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        DetailActionBar(actions, isNarrow = isNarrow)
                    }
                }
            }

            // Landscape Editorial Share Sidebar (never covers the photo!)
            AnimatedVisibility(visible = showSidePanel) {
                Surface(
                    color = SurfaceCard,
                    modifier = Modifier
                        .width(276.dp)
                        .fillMaxHeight()
                        .border(1.dp, glassBorderBrush(), RoundedCornerShape(0.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .padding(20.dp)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formattedDate,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            if (qrBitmap != null || isOffline) {
                                Spacer(modifier = Modifier.height(18.dp))
                                QrShareCard(qrBitmap = qrBitmap, qrSizeDp = 176, isOffline = isOffline, onAllowNetwork = onAllowNetwork, wifiQr = wifiQr, wifiSsid = wifiSsid, photoKey = currentFile.absolutePath)
                            }
                        }

                        DetailActionColumn(actions)
                    }
                }
            }
        }

        val showsSheet = !isWideLandscape && showQrSheet && (qrBitmap != null || isOffline)
        SideEffect { isSheetOnShow = showsSheet }
        if (showsSheet) {
            val qrSheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
            ModalBottomSheet(
                onDismissRequest = { showQrSheet = false },
                sheetState = qrSheetState,
                containerColor = SurfaceCard,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .reportsTouches()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.detail_qr_sheet_title),
                        color = AccentChampagne,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    QrShareCard(qrBitmap = qrBitmap, qrSizeDp = 240, isOffline = isOffline, onAllowNetwork = onAllowNetwork, wifiQr = wifiQr, wifiSsid = wifiSsid, photoKey = currentFile.absolutePath)
                }
            }
        }

        // Delete Confirmation Dialog
        if (showDeleteConfirm && onDelete != null) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = SurfaceCard,
                titleContentColor = Color.White,
                textContentColor = TextSecondary,
                title = { Text(stringResource(R.string.detail_delete_confirm_title)) },
                text = { Text(stringResource(if (isOriginal) R.string.detail_delete_original_body else R.string.detail_delete_confirm_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteConfirm = false
                            pendingDelete?.let(onDelete)
                            pendingDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusRed, contentColor = Color.White)
                    ) {
                        Text(stringResource(R.string.common_delete), fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showDeleteConfirm = false }) {
                        Text(stringResource(R.string.common_cancel), color = Color.White)
                    }
                }
            )
        }
    }
}

/** Lets the bright parts of Ultra HDR photos shine while one is on screen; other pictures look the same. */
@Composable
private fun HdrScreenEffect() {
    val window = LocalActivity.current?.window
    val hdrScreen = LocalConfiguration.current.isScreenHdr
    DisposableEffect(window, hdrScreen) {
        val useHdr = window != null && hdrScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        if (useHdr) window.colorMode = ActivityInfo.COLOR_MODE_HDR
        onDispose { if (useHdr) window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT }
    }
}

/**
 * Photo QR card. With a guest network configured it becomes a two-step card: ① join the Wi-Fi,
 * ② load the photo; each photo starts at step ①, guests switch with the step chips.
 */
@Composable
internal fun QrShareCard(
    qrBitmap: Bitmap?,
    qrSizeDp: Int,
    isOffline: Boolean,
    onAllowNetwork: (() -> Unit)?,
    wifiQr: Bitmap? = null,
    wifiSsid: String? = null,
    photoKey: String = "",
    /** The text stands next to the code instead of below it. */
    isWide: Boolean = false
) {
    if (isOffline) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = StatusRed, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(stringResource(R.string.detail_offline), color = Color.White, fontSize = 15.sp)
        }
        return
    }
    if (qrBitmap == null) return
    if (onAllowNetwork != null) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = StatusRed, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Text(stringResource(R.string.detail_network_blocked), color = Color.White, fontSize = 15.sp)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onAllowNetwork,
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
            ) { Text(stringResource(R.string.detail_network_allow), fontWeight = FontWeight.SemiBold) }
        }
        return
    }
    val hasWifi = wifiQr != null && wifiSsid != null
    var wifiStep by remember(photoKey, hasWifi) { mutableStateOf(hasWifi) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 8.dp
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(if (isWide) 12.dp else 14.dp)
        ) {
            if (hasWifi) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    QrStepChip(
                        number = 1,
                        icon = Icons.Rounded.Wifi,
                        label = stringResource(R.string.detail_qr_step_wifi),
                        selected = wifiStep,
                        onClick = { wifiStep = true }
                    )
                    QrStepChip(
                        number = 2,
                        icon = Icons.Rounded.Image,
                        label = stringResource(R.string.detail_qr_step_photo),
                        selected = !wifiStep,
                        onClick = { wifiStep = false }
                    )
                }
            }
            val picture: @Composable () -> Unit = {
                val shown = if (hasWifi && wifiStep) wifiQr else qrBitmap
                val qrImg = remember(shown) { shown.asImageBitmap() }
                AnimatedContent(targetState = qrImg, transitionSpec = { fadeIn(BoothMotion.quick()) togetherWith fadeOut(BoothMotion.quick()) }, label = "qrStep") { img ->
                    Image(
                        bitmap = img,
                        filterQuality = FilterQuality.None,
                        contentDescription = if (hasWifi && wifiStep) {
                            stringResource(R.string.cd_wifi_qr, wifiSsid.orEmpty())
                        } else {
                            stringResource(R.string.cd_detail_qr_download)
                        },
                        modifier = Modifier.size(qrSizeDp.dp)
                    )
                }
            }
            val texts: @Composable (Modifier) -> Unit = { width ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (hasWifi && wifiStep) Icons.Rounded.Wifi else Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasWifi && wifiStep) {
                            stringResource(R.string.detail_qr_wifi_caption, wifiSsid.orEmpty())
                        } else {
                            stringResource(R.string.detail_qr_share_and_load)
                        },
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hasWifi && wifiStep) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { wifiStep = false },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White),
                        modifier = width.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.detail_qr_next), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                    // Phones warn about a network without internet, and guests then leave it.
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(R.string.detail_qr_stay_connected), color = Color.DarkGray, fontSize = 12.sp, lineHeight = 15.sp, modifier = width)
                } else if (!hasWifi) {
                    // A phone on mobile data opens a page that never loads.
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = width) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Color.DarkGray, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.detail_qr_same_wifi), color = Color.DarkGray, fontSize = 12.sp, lineHeight = 15.sp)
                    }
                }
            }
            if (isWide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    picture()
                    Column(Modifier.weight(1f)) { texts(Modifier.fillMaxWidth()) }
                }
            } else {
                picture()
                Spacer(modifier = Modifier.height(6.dp))
                // Wider than the code: the note then takes two lines instead of five.
                texts(Modifier.widthIn(min = qrSizeDp.dp, max = maxOf(qrSizeDp, 230).dp))
            }
        }
    }
}

@Composable
private fun QrStepChip(number: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) Color.Black else Color(0xFFEDEDED)
    val fg = if (selected) Color.White else Color.Black
    Surface(
        shape = RoundedCornerShape(50),
        color = bg,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp)
        ) {
            Text("$number", color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
