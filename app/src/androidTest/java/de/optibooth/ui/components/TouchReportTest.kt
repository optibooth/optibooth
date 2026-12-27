package de.optibooth.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Someone who only looks around in a sheet is still there: the idle booth must not reset their choice. */
class TouchReportTest {

    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun touchesInASheetAreReportedAndStillWork() {
        var reports = 0
        var clicks = 0
        val scroll = ScrollState(0)
        composeRule.setContent {
            CompositionLocalProvider(LocalTouchReport provides { reports++ }) {
                ModalBottomSheet(onDismissRequest = {}) {
                    Column(Modifier.size(300.dp).reportsTouches().verticalScroll(scroll).testTag("content")) {
                        Text("Item", Modifier.testTag("item").clickable { clicks++ })
                        Box(Modifier.height(2000.dp))
                    }
                }
            }
        }
        composeRule.onNodeWithTag("item").performTouchInput {
            down(center)
            moveBy(Offset(1f, 1f))
            up()
        }
        composeRule.runOnIdle {
            assertEquals("the tap reaches the button", 1, clicks)
            assertEquals("and the idle timer", 1, reports)
        }
        composeRule.onNodeWithTag("content").performTouchInput { swipeUp() }
        composeRule.runOnIdle {
            assertEquals("scrolling counts too", 2, reports)
            assertTrue("the content still scrolls", scroll.value > 0)
        }
    }
}
