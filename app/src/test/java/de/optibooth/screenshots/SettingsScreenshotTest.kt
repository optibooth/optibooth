package de.optibooth.screenshots

import kotlinx.collections.immutable.persistentSetOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.camera.ExposureControl
import de.optibooth.camera.driver.sony.SonyExposureLabels
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState
import de.optibooth.diagnostics.CrashReport
import de.optibooth.render.frame.FrameOption
import de.optibooth.settings.EventDate
import de.optibooth.settings.EventProfile
import de.optibooth.settings.EventProfilesState
import de.optibooth.settings.EventSettings
import de.optibooth.settings.GuestWifiMode
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.BoothTheme
import de.optibooth.ui.GuestWifiUiState
import de.optibooth.ui.SettingsOverlay
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.SystemStatus
import de.optibooth.ui.cameraPicker
import de.optibooth.ui.settings.AttractModeSection
import de.optibooth.ui.settings.EventProfilesSection
import de.optibooth.ui.settings.ExposureSection
import de.optibooth.ui.settings.GuestWifiSection
import de.optibooth.ui.settings.SystemStatusSection
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Screenshot tests of operator settings sections (Roborazzi on Robolectric). Record with
 * `./gradlew recordRoborazziDebug`, check with `verifyRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w800dp-h1280dp-xhdpi")
class SettingsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun pinDate() {
        EventDate.today = { LocalDate.of(2026, 12, 27) }
    }

    @After
    fun releaseDate() {
        EventDate.today = LocalDate::now
    }

    private fun snap(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            BoothTheme {
                Column(
                    modifier = Modifier.background(SurfaceCard).padding(16.dp).width(760.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) { content() }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Composable
    private fun chipColors() = FilterChipDefaults.filterChipColors(
        selectedContainerColor = AccentChampagne,
        selectedLabelColor = Color.Black,
        containerColor = SurfaceElevated,
        labelColor = Color.White
    )

    @Composable
    private fun fieldColors() = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = AccentChampagne
    )

    @Test
    fun eventTab() = snap("settings_event") {
        val settings = OptiboothSettings(frameText = "Merry Christmas 2026")
        val party = EventProfile(id = "p1", name = "Company party", settings = EventSettings(frameText = "Year-end party 2026"))
        EventProfilesSection(
            settings = settings,
            profiles = EventProfilesState(custom = listOf(party)),
            textFieldColors = fieldColors(),
            onAction = {}
        )
        AttractModeSection(settings = settings, onUpdate = {})
        SystemStatusSection(
            status = SystemStatus(freeBytes = 800L * 1024 * 1024, lastCrash = CrashReport(1_766_000_000_000, "java.lang.IllegalStateException: example", "")),
            savedCount = 128,
            onAction = {}
        )
    }

    /** The whole dialog on a landscape tablet, one picture per tab. */
    @Test
    @Config(qualifiers = "en-rUS-w1200dp-h768dp-land-xhdpi")
    fun allTabs() {
        compose.setContent {
            BoothTheme {
                SettingsOverlay(
                    settings = OptiboothSettings(frameText = "Merry Christmas 2026"),
                    cameraPicker = cameraPicker(emptyList(), emptySet(), null),
                    availableFrames = listOf(FrameOption("none", "No frame", null), FrameOption("random", "Random", null)),
                    serverIp = "192.168.1.20:8080",
                    frameUploadQr = null,
                    frameUploadUrl = null,
                    galleryQr = null,
                    galleryUrl = null,
                    remoteTriggerQr = null,
                    remoteTriggerUrl = null,
                    exposureSummary = null,
                    focusProblems = persistentSetOf(),
                    cameraHealth = de.optibooth.camera.CameraHealth.UNKNOWN,
                    canBurst = false,
                    savedCount = 128,
                    storageUsageBytes = 640L * 1024 * 1024,
                    ptpDiagnosticsText = null,
                    canShareDiagnostics = false,
                    onUpdate = {},
                    onRenewRemoteTriggerLink = {},
                    guestWifi = GuestWifiUiState(),
                    wallQr = null,
                    wallUrl = null,
                    onRenewFrameUploadLink = {},
                    onRevokeAllLinks = {},
                    onRenewWallLink = {},
                    onRetryHotspot = {},
                    profiles = EventProfilesState(),
                    exposureControls = null,
                    systemStatus = SystemStatus(freeBytes = 150L * 1024 * 1024 * 1024, lastCrash = null),
                    onAction = {},
                    onPickCustomOverlay = {},
                    onDeleteCustomOverlay = {},
                    onForceReconnect = {},
                    onOpenPtpDiagnostics = {},
                    onClosePtpDiagnostics = {},
                    onOpenSupportedDevices = {},
                    onDeleteAllPhotos = {},
                    onLoadFramePreview = { _, _ -> null },
                    onAdjustFrame = {},
                    onSetAdminPin = {},
                    onClose = {}
                )
            }
        }
        listOf("Event", "Capture", "Frame", "Sharing", "Camera", "System").forEach { tab ->
            // Selectable: card titles may repeat the tab name.
            compose.onNode(hasText(tab) and isSelectable()).performSemanticsAction(SemanticsActions.OnClick) // no ripple in the picture
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("src/test/screenshots/settings_tab_${tab.lowercase()}.png")
        }
    }

    @Test
    fun guestWifiManual() = snap("settings_guest_wifi") {
        GuestWifiSection(
            settings = OptiboothSettings(guestWifiMode = GuestWifiMode.MANUAL, guestWifiSsid = "Optibooth", guestWifiPassword = "merry-xmas"),
            guestWifi = GuestWifiUiState(),
            textFieldColors = fieldColors(),
            onUpdate = {},
            onRetryHotspot = {}
        )
    }

    @Test
    fun exposure() = snap("settings_exposure") {
        ExposureSection(
            exposure = ExposureState(
                listOf(
                    ExposureControl(ExposureParam.MODE, 0x0001, listOf(1), writable = false, labels = SonyExposureLabels),
                    ExposureControl(ExposureParam.APERTURE, 400, listOf(280, 350, 400, 450, 560, 710, 800), writable = true, labels = SonyExposureLabels),
                    ExposureControl(ExposureParam.SHUTTER, (1L shl 16) or 125, listOf(60L, 80L, 100L, 125L, 160L, 200L).map { (1L shl 16) or it }, writable = true, labels = SonyExposureLabels),
                    ExposureControl(ExposureParam.ISO, 800, listOf(0xFFFFFFL, 100, 200, 400, 800, 1600, 3200), writable = true, labels = SonyExposureLabels),
                    ExposureControl(ExposureParam.EV, 0, listOf(-1000L, -667, -333, 0, 333, 667, 1000), writable = true, labels = SonyExposureLabels)
                )
            ),
            chipColors = chipColors(),
            onSet = { _, _ -> }
        )
    }
}
