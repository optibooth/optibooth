package de.optibooth

import de.optibooth.ui.OptiboothAction
import de.optibooth.ui.LocalFrameRevision
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.Offset
import de.optibooth.ui.components.EventTitle
import de.optibooth.ui.components.FramedLiveView
import de.optibooth.ui.components.LocalTouchReport
import de.optibooth.ui.components.textOnFrame
import de.optibooth.ui.launch.LaunchHandover
import de.optibooth.ui.launch.LaunchOpening
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import android.Manifest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import de.optibooth.core.PermissionAnswer
import de.optibooth.core.PermissionMemory
import kotlinx.coroutines.flow.first
import de.optibooth.share.RemoteIdleScreen
import de.optibooth.ui.components.BlockedPermissionDialog
import de.optibooth.kiosk.RemoteShutterKeys
import de.optibooth.kiosk.KioskAdminReceiver
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.content.ComponentName
import android.app.admin.DevicePolicyManager
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import de.optibooth.core.DispatcherProvider
import de.optibooth.ui.LocalDispatchers
import de.optibooth.ui.asString
import androidx.compose.runtime.CompositionLocalProvider
import javax.inject.Inject
import de.optibooth.ui.BoothTheme
import de.optibooth.ui.OptiboothEvent
import de.optibooth.ui.OptiboothScreen
import de.optibooth.ui.OptiboothViewModel
import de.optibooth.render.frame.TemplateFrames
import de.optibooth.ui.attract.AttractModeHost
import de.optibooth.ui.attract.AttractShow
import de.optibooth.ui.attract.AttractSources
import de.optibooth.ui.components.framesOnShow
import de.optibooth.ui.setup.samplePrints
import kotlinx.collections.immutable.toImmutableList
import de.optibooth.ui.automation.AutomationBanner
import de.optibooth.ui.automation.AutomationSignal
import de.optibooth.ui.powersave.PowerSaveState
import de.optibooth.ui.powersave.PowerSaverController
import de.optibooth.ui.powersave.PowerSaverHost
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: OptiboothViewModel by viewModels()

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private val powerSaver = PowerSaverController()
    /** Idle timer of the attract slideshow (same mechanics as the power saver, shorter window). */
    private val attract = PowerSaverController()
    /** The attract scene at hand shows the camera image, or the next one is about to. */
    private val attractNeedsLiveView = MutableStateFlow(true)
    private val interactionBus = MutableSharedFlow<Unit>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val interactionSignals = interactionBus.asSharedFlow()

    private val pickOverlayLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomOverlay(uri)
        }
    }

    private val pickGalleryPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importPhotoToGallery(uri)
        }
    }

    /**
     * One permission dialog at a time: Android answers a second request while one is open with
     * "denied", which would look like a permanent refusal.
     */
    private val waitingPermissionRequests = ArrayDeque<() -> Unit>()
    private var permissionDialogOpen = false
    private var networkAskedForPhones = false

    private fun requestPermission(launch: () -> Unit) {
        if (permissionDialogOpen) {
            waitingPermissionRequests += launch
        } else {
            permissionDialogOpen = true
            launch()
        }
    }

    private fun onPermissionAnswered() {
        val next = waitingPermissionRequests.removeFirstOrNull()
        permissionDialogOpen = next != null
        next?.invoke()
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionAnswered()
        when (recordAnswer(Manifest.permission.CAMERA, granted)) {
            PermissionAnswer.GRANTED -> viewModel.onCameraPermissionGranted()
            // Explain in-app and let the operator decide to open settings.
            PermissionAnswer.BLOCKED -> blockedPermission = BlockedPermission.CAMERA
            PermissionAnswer.DISMISSED, PermissionAnswer.DENIED -> Unit
        }
    }

    private enum class BlockedPermission { CAMERA, LOCAL_NETWORK, HOTSPOT }

    private var blockedPermission by mutableStateOf<BlockedPermission?>(null)

    private fun openAppSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            )
        }
    }

    private val requestLocalNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionAnswered()
        reportNetworkAccess()
        if (recordAnswer(Manifest.permission.ACCESS_LOCAL_NETWORK, granted) == PermissionAnswer.BLOCKED) {
            blockedPermission = BlockedPermission.LOCAL_NETWORK
        }
    }

    private val exportProfileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(de.optibooth.settings.EventProfileArchive.MIME)
    ) { uri -> if (uri != null) viewModel.onProfileExportTarget(uri) }

    private val importProfileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.onProfileImportSource(uri) }

    private val pickPhotoFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.onPhotoFolderPicked(uri) }

    private val requestWifiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionAnswered()
        when (recordAnswer(Manifest.permission.NEARBY_WIFI_DEVICES, granted)) {
            PermissionAnswer.GRANTED -> viewModel.onWifiPermissionGranted()
            PermissionAnswer.BLOCKED -> blockedPermission = BlockedPermission.HOTSPOT
            PermissionAnswer.DISMISSED, PermissionAnswer.DENIED -> Unit
        }
    }

    /** For the hotspot of the app, which only exists on Android 13 and later. */
    private fun ensureWifiPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.NEARBY_WIFI_DEVICES
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            viewModel.onWifiPermissionGranted()
        } else {
            requestPermission { requestWifiPermissionLauncher.launch(permission) }
        }
    }

    private val permissionPrefs get() = getSharedPreferences(PERMISSION_PREFS, Context.MODE_PRIVATE)

    /** Up to version 1.9 only "asked" was stored for the camera; it counts as denied, a tap finds out. */
    private fun wasDenied(permission: String): Boolean = permissionPrefs.getBoolean(
        permission, permission == Manifest.permission.CAMERA && permissionPrefs.getBoolean(KEY_CAMERA_ASKED, false)
    )

    private fun recordAnswer(permission: String, granted: Boolean): PermissionAnswer {
        val answer = PermissionMemory.answer(granted, shouldShowRequestPermissionRationale(permission), wasDenied(permission))
        when (answer) {
            PermissionAnswer.GRANTED -> permissionPrefs.edit().putBoolean(permission, false).apply()
            PermissionAnswer.DENIED -> permissionPrefs.edit().putBoolean(permission, true).apply()
            PermissionAnswer.DISMISSED, PermissionAnswer.BLOCKED -> Unit
        }
        return answer
    }

    /**
     * A cold start stays silent once the camera is permanently denied (the camera screen offers the
     * grant button); after a tap of the operator the way to the app settings is shown.
     */
    private fun ensureCameraPermission(userInitiated: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return
        val rationale = shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        if (PermissionMemory.mayAsk(userInitiated, rationale, wasDenied(Manifest.permission.CAMERA))) {
            requestPermission { requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
        }
    }

    private fun mayServePhones(): Boolean = Build.VERSION.SDK_INT < SDK_LOCAL_NETWORK_RUNTIME ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Also after a change in the app settings. */
    private fun reportNetworkAccess() = viewModel.setNetworkAllowed(mayServePhones())

    private fun ensureLocalNetworkPermission() {
        if (Build.VERSION.SDK_INT >= SDK_LOCAL_NETWORK_RUNTIME && !mayServePhones()) {
            requestPermission { requestLocalNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
        }
    }

    companion object {
        // Android 17 / API 37 introduced ACCESS_LOCAL_NETWORK as a runtime permission;
        // Build.VERSION_CODES has no stable constant for 37 yet.
        private const val SDK_LOCAL_NETWORK_RUNTIME = 37
        private const val PERMISSION_PREFS = "permissions"
        private const val KEY_CAMERA_ASKED = "camera_asked"
        /** The cause is at the top; mail apps cut or refuse longer links. */
        private const val MAX_REPORT_CHARS = 4_000
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val launch = LaunchHandover()
        val isFreshStart = savedInstanceState == null
        installSplashScreen().apply {
            setKeepOnScreenCondition { !viewModel.hasStarted }
            setOnExitAnimationListener { screen ->
                // Some systems start without an icon: then the middle has to do.
                runCatching {
                    val icon = screen.iconView
                    if (icon.width > 0) {
                        val at = IntArray(2).also(icon::getLocationInWindow)
                        launch.iconCenter = Offset(at[0] + icon.width / 2f, at[1] + icon.height / 2f)
                    }
                }
                screen.remove()
                launch.isDone = true
            }
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableImmersiveFullscreen()
        allowLockTaskIfDeviceOwner()
        // Only the launch intent of a fresh start; after process death the platform redelivers
        // it and a shared image would be imported a second time.
        if (savedInstanceState == null) {
            intent?.let(::routeIntent)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // No one watches the live view behind a blackout or an attract scene that covers it.
                kotlinx.coroutines.flow.combine(powerSaver.state, attract.state, attractNeedsLiveView) { ps, at, needed ->
                    ps == PowerSaveState.BLACKOUT || (at == PowerSaveState.BLACKOUT && !needed && attract.isEnabled && !attract.isHeld)
                }.distinctUntilChanged().collect { viewModel.setLiveViewPaused(it) }
            }
        }
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(powerSaver.state, attract.state) { ps, at ->
                when {
                    ps == PowerSaveState.BLACKOUT -> RemoteIdleScreen.BLACKOUT
                    at == PowerSaveState.BLACKOUT -> RemoteIdleScreen.ATTRACT
                    else -> null
                }
            }.distinctUntilChanged().collect(viewModel::setIdleScreen)
        }
        lifecycleScope.launch {
            // Once per start, when phones need it for the first time.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.map { it.servesPhones }.distinctUntilChanged().first { it }
                if (!networkAskedForPhones) {
                    networkAskedForPhones = true
                    ensureLocalNetworkPermission()
                }
            }
        }
        lifecycleScope.launch {
            // startLockTask must be called while resumed.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.uiState
                    .map { it.settings.kioskModeEnabled }
                    .distinctUntilChanged()
                    .collect(::applyKioskMode)
            }
        }

        setContent {
            BoothTheme {
                CompositionLocalProvider(LocalDispatchers provides dispatchers) {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    LaunchedEffect(lifecycleOwner) {
                        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            viewModel.events.collect { event ->
                                when (event) {
                                    OptiboothEvent.WakeScreen -> {
                                        powerSaver.wake()
                                        attract.wake()
                                    }
                                    is OptiboothEvent.RequestCameraPermission -> ensureCameraPermission(event.userInitiated)
                                    OptiboothEvent.PickCustomOverlay ->
                                        pickOverlayLauncher.launch(arrayOf("image/png", "image/svg+xml"))
                                    OptiboothEvent.PickGalleryPhoto ->
                                        pickGalleryPhotoLauncher.launch(arrayOf("image/*"))
                                    is OptiboothEvent.SharePhotos -> sharePhotos(event.files)
                                    OptiboothEvent.RequestWifiPermission -> ensureWifiPermission()
                                    OptiboothEvent.RequestLocalNetworkPermission -> ensureLocalNetworkPermission()
                                    OptiboothEvent.OpenAppSettings -> openAppSettings()
                                    OptiboothEvent.OpenGuide -> openGuide()
                                    is OptiboothEvent.SendFeedback -> sendFeedback(event.camera, event.crash)
                                    is OptiboothEvent.ShareText -> shareText(event.subject.asString(this@MainActivity), event.text)
                                    is OptiboothEvent.CreateProfileDocument -> exportProfileLauncher.launch(event.suggestedName)
                                    OptiboothEvent.PickPhotoFolder ->
                                        pickPhotoFolderLauncher.launch(de.optibooth.storage.PhotoStorage.publicFolderUri())
                                    OptiboothEvent.OpenProfileDocument ->
                                        importProfileLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                                }
                            }
                        }
                    }

                    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                    blockedPermission?.let { blocked ->
                        BlockedPermissionDialog(
                            title = when (blocked) {
                                BlockedPermission.CAMERA -> stringResource(R.string.main_blocked_camera_title)
                                BlockedPermission.LOCAL_NETWORK -> stringResource(R.string.main_blocked_network_title)
                                BlockedPermission.HOTSPOT -> stringResource(R.string.main_blocked_hotspot_title)
                            },
                            text = when (blocked) {
                                BlockedPermission.CAMERA -> stringResource(R.string.main_blocked_camera_text)
                                BlockedPermission.LOCAL_NETWORK -> stringResource(R.string.main_blocked_network_text)
                                BlockedPermission.HOTSPOT -> stringResource(R.string.main_blocked_hotspot_text)
                            },
                            onOpenSettings = {
                                blockedPermission = null
                                viewModel.onAction(OptiboothAction.OpenAppSettings)
                            },
                            onDismiss = { blockedPermission = null }
                        )
                    }
                    // Host automation (scripts/pad-*.sh): show the indicator and hold the power saver
                    // off, so scripted taps never land in an idle blackout.
                    val automationLabel by remember { AutomationSignal.labels(applicationContext) }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val idleReturnMs = uiState.idleReturnMs.takeIf { automationLabel == null && blockedPermission == null }
                    // Changed settings count as activity: typing happens in the window of the keyboard.
                    LaunchedEffect(idleReturnMs, uiState.settings, uiState.gallery.selectedFile) {
                        if (idleReturnMs != null) {
                            interactionSignals.onStart { emit(Unit) }.collectLatest {
                                delay(idleReturnMs)
                                viewModel.onIdle()
                            }
                        }
                    }
                    val isBlackout = powerSaver.state.collectAsStateWithLifecycle().value == PowerSaveState.BLACKOUT
                    val isAttracting = attract.state.collectAsStateWithLifecycle().value == PowerSaveState.BLACKOUT
                    CompositionLocalProvider(
                        LocalTouchReport provides { interactionBus.tryEmit(Unit) },
                        LocalFrameRevision provides uiState.frameRevision
                    ) {
                        Box {
                            PowerSaverHost(
                                controller = powerSaver,
                                enabled = uiState.settings.powerSavingEnabled,
                                // The attract slideshow comes first; the blackout window starts once it runs.
                                idleSec = uiState.settings.powerSavingIdleSec +
                                    if (uiState.settings.attractModeEnabled) uiState.settings.attractIdleSec else 0,
                                keepAwake = uiState.keepsScreenAwake || automationLabel != null,
                                minBrightness = uiState.settings.powerSavingMinBrightness,
                                dimBrightnessEnabled = uiState.settings.powerSavingDimBrightnessEnabled,
                                interactionSignals = interactionSignals,
                                setWindowBrightness = ::setWindowBrightness
                            ) {
                                AttractModeHost(
                                    controller = attract,
                                    enabled = uiState.settings.attractModeEnabled,
                                    allowed = uiState.isAttractAllowed && blockedPermission == null && automationLabel == null,
                                    idleSec = uiState.settings.attractIdleSec,
                                    show = AttractShow(
                                        scenes = uiState.settings.attractScenes,
                                        mood = uiState.settings.attractMood,
                                        showPhotos = uiState.settings.attractShowPhotos,
                                        look = uiState.settings.photoLook,
                                        frames = framesOnShow(uiState.settings, uiState.availableFrames).toImmutableList(),
                                        hasLiveView = uiState.cameraTraits.hasLiveView
                                    ),
                                    sources = remember {
                                        AttractSources(
                                            photos = { viewModel.recentPhotos() },
                                            spotsOf = { viewModel.spotsOf(it) },
                                            samples = {
                                                samplePrints(viewModel.uiState.value.settings.frameText) { mode, look, title ->
                                                    viewModel.loadTemplatePrint(mode, look, title, TemplateFrames.NONE)
                                                }
                                            },
                                            liveView = viewModel.liveViewBitmap
                                        )
                                    },
                                    title = { size -> EventTitle(uiState.settings.frameText, uiState.profiles.activeId, size) },
                                    mirror = { style, clear ->
                                        FramedLiveView(
                                            liveViewBitmapFlow = viewModel.liveViewBitmap,
                                            isMirrored = uiState.isMirrored,
                                            photoLook = style.look,
                                            frameId = style.frameId,
                                            frameText = uiState.settings.textOnFrame(style.frameId),
                                            frameRevision = uiState.frameRevision,
                                            frames = viewModel.liveFrames,
                                            clear = clear
                                        )
                                    },
                                    interactionSignals = interactionSignals,
                                    onLiveViewNeeded = { attractNeedsLiveView.value = it },
                                    isHidden = isBlackout,
                                    onStart = { viewModel.onAction(de.optibooth.ui.OptiboothAction.ShutterClick) }
                                ) {
                                    OptiboothScreen(
                                        state = uiState,
                                        isResting = isBlackout || isAttracting,
                                        liveViewBitmapFlow = viewModel.liveViewBitmap,
                                        facesFlow = viewModel.faces,
                                        onAction = viewModel::onAction,
                                        onLoadFramePreview = { frameId, text -> viewModel.loadFramePreview(frameId, text) },
                                        onLoadTemplatePreview = { mode, look, title -> viewModel.loadTemplatePreview(mode, look, title) },
                                        liveFrames = viewModel.liveFrames,
                                        onLoadLiveTemplatePreview = viewModel::loadLiveTemplatePreview,
                                        onLoadTemplatePrint = viewModel::loadTemplatePrint,
                                        onLoadTemplateStage = viewModel::loadTemplateStage,
                                        onTemplatePicker = viewModel::setTemplatePickerOpen
                                    )
                                }
                            }
                            var isOpening by remember { mutableStateOf(isFreshStart) }
                            if (isOpening) {
                                val live = viewModel.liveViewBitmap.collectAsStateWithLifecycle()
                                val hasPicture by remember { derivedStateOf { live.value != null } }
                                LaunchOpening(launch, isReady = uiState.hasSomethingToShow(hasPicture), onOpened = { isOpening = false })
                            }
                            AutomationBanner(label = automationLabel)
                        }
                    }
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev == null) return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            interactionBus.tryEmit(Unit)
        }
        if (powerSaver.isBlackout) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                powerSaver.onInteraction()
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    // Key handling via onKeyDown/onKeyUp (ComponentActivity.dispatchKeyEvent is restricted API).
    // Keys a focused control consumes (e.g. Enter on a text field) never reach these callbacks.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        interactionBus.tryEmit(Unit)
        if (powerSaver.isBlackout) {
            powerSaver.onInteraction()
            return true
        }
        if (RemoteShutterKeys.isShutterKey(keyCode)) {
            val handled = if (event.repeatCount == 0) viewModel.onRemoteShutterKey() else remoteShutterActive()
            if (handled) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        // Swallow the matching Up too, so e.g. the volume doesn't change half-way.
        if (RemoteShutterKeys.isShutterKey(keyCode) && remoteShutterActive()) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun remoteShutterActive(): Boolean =
        viewModel.uiState.value.let { it.settings.remoteShutterKeysEnabled && it.isLiveViewInFront }

    /** With device-owner provisioning lock task is a real kiosk; otherwise it's screen pinning. */
    private fun allowLockTaskIfDeviceOwner() {
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isDeviceOwnerApp(packageName)) return
        runCatching {
            dpm.setLockTaskPackages(ComponentName(this, KioskAdminReceiver::class.java), arrayOf(packageName))
        }
    }

    private fun applyKioskMode(enabled: Boolean) {
        val am = getSystemService(ActivityManager::class.java) ?: return
        val locked = am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        when {
            enabled && !locked -> runCatching { startLockTask() }
            !enabled && locked -> runCatching { stopLockTask() }
        }
    }

    private fun setWindowBrightness(value: Float) {
        val lp = window.attributes
        val target = if (value < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            value.coerceIn(0f, 1f)
        }
        if (lp.screenBrightness != target) {
            lp.screenBrightness = target
            window.attributes = lp
        }
    }

    /** Native share sheet (Nearby Share, messengers, print …) with a read grant for the photo. */
    private fun shareText(subject: String, text: String) {
        runCatching {
            ShareCompat.IntentBuilder(this)
                .setType("text/plain")
                .setSubject(subject)
                .setText(text)
                .createChooserIntent()
                .let(::startActivity)
        }.onFailure { Toast.makeText(this, R.string.main_share_failed, Toast.LENGTH_SHORT).show() }
    }

    /** A tablet may have no browser or mail app: then the address is shown. */
    private fun openGuide() = openOrShow(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.guide_url))), getString(R.string.guide_url))

    private fun sendFeedback(camera: String?, crash: String?) {
        val address = getString(R.string.feedback_address)
        val device = "${Build.MANUFACTURER} ${Build.MODEL}"
        val body = getString(R.string.feedback_body, BuildConfig.VERSION_NAME, device, Build.VERSION.RELEASE, camera ?: "–") +
            crash?.let { "\n\n" + it.take(MAX_REPORT_CHARS) }.orEmpty()
        val query = "subject=${Uri.encode(getString(R.string.feedback_subject, BuildConfig.VERSION_NAME))}&body=${Uri.encode(body)}"
        openOrShow(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$address?$query")), address)
    }

    private fun openOrShow(intent: Intent, address: String) {
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, getString(R.string.main_open_failed, address), Toast.LENGTH_LONG).show() }
    }

    private fun sharePhotos(files: List<File>) {
        runCatching {
            // Several kinds: the common part, "image/*" or "*/*", decides which apps are offered.
            val mimes = files.map { de.optibooth.io.MediaFiles.mimeOf(it) }.distinct()
            val families = mimes.map { it.substringBefore('/') }.distinct()
            val mime = mimes.singleOrNull() ?: "${families.singleOrNull() ?: "*"}/*"
            val share = ShareCompat.IntentBuilder(this).setType(mime)
            files.forEach { share.addStream(FileProvider.getUriForFile(this, "${packageName}.fileprovider", it)) }
            share
                .setChooserTitle(getString(R.string.main_share_photo_chooser))
                .createChooserIntent()
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .let(::startActivity)
        }.onFailure {
            de.optibooth.core.Log.w("MainActivity", "share_failed", it)
            Toast.makeText(this, R.string.main_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeIntent(intent)
    }

    /** Platform intents → typed ViewModel calls (the ViewModel never sees Intent/UsbManager). */
    private fun routeIntent(intent: Intent) {
        when (intent.action) {
            android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED -> viewModel.onUsbDeviceAttached()
        }
    }

    override fun onStart() {
        super.onStart()
        // The USB-PTP session frequently stalls while backgrounded (permission suspended,
        // kernel-side transfer aborted, device enter/exit of sleep). Nudge the camera stack
        // whenever the Activity returns to the foreground so the user never has to tap
        // "Neu verbinden" manually after an app switch or screen-off cycle.
        viewModel.onAppForeground()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackground()
    }

    override fun onResume() {
        super.onResume()
        reportNetworkAccess()
        enableImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    private fun enableImmersiveFullscreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
