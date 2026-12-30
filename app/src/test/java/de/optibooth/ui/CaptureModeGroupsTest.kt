package de.optibooth.ui

import de.optibooth.R
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.Occasion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureModeGroupsTest {

    @Test
    fun whatFitsTheEventComesBeforeTheRest() {
        for (occasion in Occasion.entries) {
            val groups = captureModeGroups(occasion, CaptureMode.SINGLE)
            assertEquals(listOf(R.string.shutter_group_single, R.string.shutter_group_motifs, R.string.shutter_group_collages), groups.map { it.first })
            assertEquals(occasion.motifs, groups[1].second)
            val all = groups.flatMap { it.second }
            assertEquals("$occasion: a template twice", all.size, all.toSet().size)
        }
    }

    @Test
    fun theChosenTemplateIsAlwaysThere() {
        assertTrue(captureModeGroups(Occasion.WEDDING, CaptureMode.SHAPE_TREE).any { CaptureMode.SHAPE_TREE in it.second })
    }
}
