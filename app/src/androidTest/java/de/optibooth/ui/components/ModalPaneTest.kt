package de.optibooth.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Regression: [modalSurface] used to consume every pointer event, which cancelled the
 * children's tap and scroll detectors as soon as a finger moved by a pixel.
 */
class ModalPaneTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var clicks = 0
    private var dismissals = 0
    private val scrollState = ScrollState(0)

    private fun setModal() {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().testTag("scrim").modalScrim { dismissals++ })
                // plain Box (not M3 Surface, which blocks touches itself): modalSurface alone
                // must keep taps on empty areas away from the scrim
                Box(modifier = Modifier.align(Alignment.Center).size(300.dp).testTag("surface").modalSurface("Modal")) {
                    Column(modifier = Modifier.size(200.dp).verticalScroll(scrollState).testTag("content")) {
                        Text("Item", modifier = Modifier.testTag("item").clickable { clicks++ })
                        Box(modifier = Modifier.height(2000.dp))
                    }
                }
            }
        }
    }

    @Test
    fun tapWithFingerJitterReachesChild() {
        setModal()
        composeRule.onNodeWithTag("item").performTouchInput {
            down(center)
            moveBy(Offset(2f, 1f))
            moveBy(Offset(-1f, 1f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1, clicks)
        assertEquals(0, dismissals)
    }

    @Test
    fun swipeScrollsContent() {
        setModal()
        composeRule.onNodeWithTag("content").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertTrue("content did not scroll", scrollState.value > 0)
        assertEquals(0, dismissals)
    }

    @Test
    fun tapOnEmptySurfaceAreaDoesNotDismiss() {
        setModal()
        composeRule.onNodeWithTag("surface").performTouchInput { click(Offset(width - 8f, height - 8f)) }
        composeRule.waitForIdle()
        assertEquals(0, dismissals)
    }
}
