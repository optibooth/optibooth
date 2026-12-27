package de.optibooth.ui

import de.optibooth.R
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import de.optibooth.camera.CameraState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

class OptiboothScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** Device language decides which translation is on screen. */
    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun disconnectedStateShowsOptiboothBranding() {
        val state = OptiboothUiState(cameraState = CameraState.Disconnected)
        composeRule.setContent {
            BoothTheme {
                OptiboothScreen(
                    state = state,
                    liveViewBitmapFlow = MutableStateFlow<Bitmap?>(null),
                    facesFlow = MutableStateFlow(emptyList()),
                    onAction = {},
                    onLoadFramePreview = { _, _ -> null },
                    onLoadTemplatePreview = { _, _, _ -> null }
                )
            }
        }
        composeRule.onNodeWithText(text(R.string.booth_brand_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.common_reconnect)).assertIsDisplayed()
    }

    @Test
    fun readyStateShowsShutterAndTopControls() {
        val state = OptiboothUiState(cameraState = CameraState.Ready("Sony A7"))
        composeRule.setContent {
            BoothTheme {
                OptiboothScreen(
                    state = state,
                    liveViewBitmapFlow = MutableStateFlow<Bitmap?>(null),
                    facesFlow = MutableStateFlow(emptyList()),
                    onAction = {},
                    onLoadFramePreview = { _, _ -> null },
                    onLoadTemplatePreview = { _, _, _ -> null }
                )
            }
        }
        composeRule.onNodeWithContentDescription(text(R.string.common_mirror)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.common_settings)).assertIsDisplayed()
    }
}
