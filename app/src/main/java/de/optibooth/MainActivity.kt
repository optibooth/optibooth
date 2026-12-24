package de.optibooth

import android.Manifest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import de.optibooth.settings.RemoteTriggerAccess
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
import android.content.ClipData
import android.content.ClipboardManager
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
import de.optibooth.ui.attract.AttractModeHost
import de.optibooth.ui.automation.AutomationBanner
import de.optibooth.ui.automation.AutomationSignal
import de.optibooth.ui.powersave.PowerSaveState
import de.optibooth.ui.powersave.PowerSaverController
import de.optibooth.ui.powersave.PowerSaverHost
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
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
        if (granted) {
            viewModel.onCameraPermissionGranted()
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            // Permanently denied: explain in-app and let the operator decide to open settings.
            blockedPermission = BlockedPermission.CAMERA
        }
    }

    private enum class BlockedPermission { CAMERA, LOCAL_NETWORK }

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
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)) {
            blockedPermission = BlockedPermission.LOCAL_NETWORK
        }
    }

    private val exportProfileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(de.optibooth.settings.EventProfileArchive.MIME)
    ) { uri -> if (uri != null) viewModel.onProfileExportTarget(uri) }

    private val importProfileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.onProfileImportSource(uri) }

    private val requestWifiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionAnswered()
        if (granted) viewModel.onWifiPermissionGranted()
    }

    /** App-owned guest hotspot: NEARBY_WIFI_DEVICES (API 33+) or fine location (older). */
    private fun ensureWifiPermission() {
        val permission = de.optibooth.share.AppHotspotController.requiredPermission
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            viewModel.onWifiPermissionGranted()
        } else {
            requestPermission { requestWifiPermissionLauncher.launch(permission) }
        }
    }

    /**
     * The system no longer shows a dialog once the camera permission is permanently denied (asked
     * before, no rationale): a cold start then stays silent (the camera screen offers the grant
     * button), while an operator tap leads straight to the app settings.
     */
    private fun ensureCameraPermission(userInitiated: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences(PERMISSION_PREFS, Context.MODE_PRIVATE)
        val permanentlyDenied = prefs.getBoolean(KEY_CAMERA_ASKED, false) &&
            !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        when {
            !permanentlyDenied -> requestPermission {
                prefs.edit().putBoolean(KEY_CAMERA_ASKED, true).apply()
                requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            userInitiated -> blockedPermission = BlockedPermission.CAMERA
        }
    }

    private fun ensureLocalNetworkPermission() {
        if (Build.VERSION.SDK_INT < SDK_LOCAL_NETWORK_RUNTIME) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            requestPermission { requestLocalNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
        }
    }

    companion object {
        // Android 17 / API 37 introduced ACCESS_LOCAL_NETWORK as a runtime permission;
        // Build.VERSION_CODES has no stable constant for 37 yet.
        private const val SDK_LOCAL_NETWORK_RUNTIME = 37
        private const val PERMISSION_PREFS = "permissions"
        private const val KEY_CAMERA_ASKED = "camera_asked"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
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
                // No one watches the live view behind a blackout or an opaque photo slideshow.
                kotlinx.coroutines.flow.combine(powerSaver.state, attract.state, viewModel.uiState.map { it.settings.attractShowPhotos }) { ps, at, photos ->
                    ps == PowerSaveState.BLACKOUT || (at == PowerSaveState.BLACKOUT && photos && attract.isEnabled && !attract.isHeld)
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
            // Ask for local-network access only once something is actually served to phones.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState
                    .map {
                        it.settings.httpShareEnabled || it.settings.frameUploadWebEnabled ||
                            it.settings.remoteTriggerAccess != RemoteTriggerAccess.OFF
                    }
                    .distinctUntilChanged()
                    .collect { sharing -> if (sharing) ensureLocalNetworkPermission() }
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
                                    is OptiboothEvent.ShareToGemini -> handleGeminiShare(
                                        event.file,
                                        event.prompt,
                                        event.preferGeminiApp
                                    )
                                    OptiboothEvent.WakeScreen -> {
                                        powerSaver.wake()
                                        attract.wake()
                                    }
                                    is OptiboothEvent.RequestCameraPermission -> ensureCameraPermission(event.userInitiated)
                                    OptiboothEvent.PickCustomOverlay ->
                                        pickOverlayLauncher.launch(arrayOf("image/png", "image/svg+xml"))
                                    OptiboothEvent.PickGalleryPhoto ->
                                        pickGalleryPhotoLauncher.launch(arrayOf("image/*"))
                                    is OptiboothEvent.SharePhoto -> sharePhoto(event.file)
                                    OptiboothEvent.RequestWifiPermission -> ensureWifiPermission()
                                    is OptiboothEvent.ShareText -> shareText(event.subject.asString(this@MainActivity), event.text)
                                    is OptiboothEvent.CreateProfileDocument -> exportProfileLauncher.launch(event.suggestedName)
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
                            },
                            text = when (blocked) {
                                BlockedPermission.CAMERA -> stringResource(R.string.main_blocked_camera_text)
                                BlockedPermission.LOCAL_NETWORK -> stringResource(R.string.main_blocked_network_text)
                            },
                            onOpenSettings = {
                                blockedPermission = null
                                openAppSettings()
                            },
                            onDismiss = { blockedPermission = null }
                        )
                    }
                    // Host automation (scripts/pad-*.sh): show the indicator and hold the power saver
                    // off, so scripted taps never land in an idle blackout.
                    val automationLabel by remember { AutomationSignal.labels(applicationContext) }
                        .collectAsStateWithLifecycle(initialValue = null)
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
                                showPhotos = uiState.settings.attractShowPhotos,
                                title = uiState.settings.frameText,
                                interactionSignals = interactionSignals,
                                loadPhotos = { viewModel.recentPhotos() },
                                onStart = { viewModel.onAction(de.optibooth.ui.OptiboothAction.ShutterClick) }
                            ) {
                                OptiboothScreen(
                                    state = uiState,
                                    liveViewBitmapFlow = viewModel.liveViewBitmap,
                                    facesFlow = viewModel.faces,
                                    onAction = viewModel::onAction,
                                    onLoadFramePreview = { frameId, text -> viewModel.loadFramePreview(frameId, text) },
                                    onLoadTemplatePreview = { mode, mosaicCount, text -> viewModel.loadTemplatePreview(mode, mosaicCount, text) },
                                    onLoadFrameOverlay = { id, w, h -> viewModel.loadFrameOverlay(id, w, h) }
                                )
                            }
                        }
                        AutomationBanner(label = automationLabel)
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

    private fun sharePhoto(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val mime = de.optibooth.io.MediaFiles.mimeOf(file)
            ShareCompat.IntentBuilder(this)
                .setType(mime)
                .setStream(uri)
                .setChooserTitle(getString(R.string.main_share_photo_chooser))
                .createChooserIntent()
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .let(::startActivity)
        }.onFailure {
            de.optibooth.core.Log.w("MainActivity", "share_failed", it)
            Toast.makeText(this, R.string.main_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleGeminiShare(file: File, prompt: String, preferGeminiApp: Boolean) {
        if (prompt.isNotEmpty()) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText("Gemini Prompt", prompt).apply {
                if (Build.VERSION.SDK_INT >= 33) {
                    description.extras = android.os.PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                }
            }
            cm?.setPrimaryClip(clip)
        }
        runCatching {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val mimeType = if (file.extension.equals("webp", ignoreCase = true)) {
                "image/webp"
            } else {
                "image/jpeg"
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                if (prompt.isNotEmpty()) {
                    putExtra(Intent.EXTRA_TEXT, prompt)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooserTitle = getString(R.string.main_share_photo_chooser)
            val targetIntent = if (preferGeminiApp) {
                val geminiDirect = Intent(sendIntent).setPackage("com.google.android.apps.bard")
                if (geminiDirect.resolveActivity(packageManager) != null) {
                    geminiDirect
                } else {
                    Intent.createChooser(sendIntent, chooserTitle)
                }
            } else {
                Intent.createChooser(sendIntent, chooserTitle)
            }
            startActivity(targetIntent)
            // Android 13+ confirms clipboard writes itself; only older versions need a hint.
            if (prompt.isNotEmpty() && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(this, R.string.main_prompt_copied, Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            de.optibooth.core.Log.w("MainActivity", "share_failed", it)
            Toast.makeText(this, R.string.main_share_failed_long, Toast.LENGTH_LONG).show()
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
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") != true) return
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) viewModel.onSharedImage(uri)
            }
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
