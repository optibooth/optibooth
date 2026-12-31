package de.optibooth.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Regression: a card at the lower edge of the settings opened below the screen, as if nothing had happened. */
class RevealedContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val scroll = ScrollState(0)
    private var open by mutableStateOf(false)

    /** A window of 300 dp; the opener (56 dp) starts at [above]. */
    private fun setList(above: Dp, content: Dp) {
        composeRule.setContent {
            Column(Modifier.size(300.dp).testTag("window").verticalScroll(scroll)) {
                Box(Modifier.height(above))
                Box(Modifier.fillMaxWidth().height(56.dp).testTag("opener").clickable { open = !open })
                RevealedContent(visible = open) { Box(Modifier.fillMaxWidth().height(content).testTag("content")) }
            }
        }
    }

    private fun tapOpener() {
        composeRule.onNodeWithTag("opener").performTouchInput { down(center); moveBy(Offset(1f, 1f)); up() }
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun contentAtTheLowerEdgeScrollsIntoView() {
        setList(above = 244.dp, content = 150.dp)
        tapOpener()
        assertTrue(
            "opened content ends at ${bounds("content").bottom}, below the window: RevealedContent must scroll along",
            bounds("content").bottom <= bounds("window").bottom + 1.dp
        )
        assertTrue("the tapped row scrolled out of the window", bounds("opener").top >= bounds("window").top)
    }

    @Test
    fun contentTallerThanTheWindowKeepsItsOpener() {
        setList(above = 244.dp, content = 900.dp)
        tapOpener()
        val top = bounds("opener").top - bounds("window").top
        assertTrue("the tapped row must stay at the top of the window, is at $top", top in 0.dp..40.dp)
    }

    @Test
    fun contentThatFitsMovesNothing() {
        setList(above = 0.dp, content = 100.dp)
        tapOpener()
        assertEquals("content was in view already, nothing may scroll", 0, scroll.value)
    }

    @Test
    fun contentOpenFromTheStartMovesNothing() {
        open = true
        setList(above = 244.dp, content = 150.dp)
        composeRule.waitForIdle()
        assertEquals("nobody tapped, nothing may scroll", 0, scroll.value)
    }
}
