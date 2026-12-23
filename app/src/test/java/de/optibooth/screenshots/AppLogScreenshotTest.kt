package de.optibooth.screenshots

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.ui.BoothTheme
import de.optibooth.ui.components.AppLogDialog
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w1200dp-h768dp-land-xhdpi")
class AppLogScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun viewer() {
        val lines = persistentListOf(
            "12-23 23:32:05.101 I EventLog: APP_START version=1.4.0 android=16 device=HONOR",
            "12-23 23:32:07.340 I Optibooth: CAM_SESSION_READY model=ILCE-7M4 driver=sony/ILCE-7M4 support=TESTED liveView=true fw=6.01",
            "12-23 23:32:26.412 I Optibooth: FACES n=1 sharp=1 held=true",
            "12-23 23:32:32.364 W Optibooth: LIVE_VIEW_STALL ms=405 during=focus",
            "12-23 23:33:02.118 E Optibooth: CAM_SESSION_ERR: camera disconnected"
        )
        compose.setContent { BoothTheme { AppLogDialog(lines = lines, onAction = {}) } }
        compose.onRoot().captureRoboImage("src/test/screenshots/app_log.png")
        compose.onNodeWithText("Problems only").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/app_log_problems.png")
    }
}
