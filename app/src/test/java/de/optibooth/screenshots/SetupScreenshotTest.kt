package de.optibooth.screenshots

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.camera.CameraErrorReason
import de.optibooth.camera.CameraState
import de.optibooth.core.DispatcherProvider
import de.optibooth.settings.EventDate
import de.optibooth.settings.OptiboothSettings
import de.optibooth.ui.BoothTheme
import de.optibooth.ui.LocalDispatchers
import de.optibooth.ui.OptiboothUiState
import de.optibooth.ui.SetupStep
import de.optibooth.ui.SetupUiState
import de.optibooth.ui.setup.SetupOverlay
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The first thing a new operator sees, on a phone (smallest room) and on a tablet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetupScreenshotTest {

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

    /** The sample photo is there before the picture is taken. */
    private object AtOnce : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val mainImmediate: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private fun snap(name: String, step: SetupStep) {
        val state = OptiboothUiState(
            setup = SetupUiState(isOpen = true, step = step),
            cameraState = CameraState.Error("camera permission required", CameraErrorReason.CAMERA_PERMISSION),
            settings = OptiboothSettings(setupPending = true)
        )
        compose.setContent {
            CompositionLocalProvider(LocalDispatchers provides AtOnce) {
                BoothTheme { SetupOverlay(state, MutableStateFlow(null), onAction = {}) }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "en-rUS-w392dp-h850dp-xhdpi")
    fun cameraOnPhone() = snap("setup_camera_phone", SetupStep.CAMERA)

    @Test
    @Config(qualifiers = "de-rDE-w392dp-h850dp-xhdpi")
    fun eventOnPhone() = snap("setup_event_phone", SetupStep.EVENT)

    @Test
    @Config(qualifiers = "de-rDE-w392dp-h850dp-xhdpi")
    fun guestsOnPhone() = snap("setup_guests_phone", SetupStep.GUESTS)

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h1280dp-xhdpi")
    fun eventOnTablet() = snap("setup_event_tablet", SetupStep.EVENT)
}
