package de.optibooth.ui

import de.optibooth.R
import de.optibooth.settings.CaptureMode
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CaptureModeGroupsTest {

    private fun titles(month: Int, day: Int) = captureModeGroups(LocalDate.of(2027, month, day)).map { it.first }

    @Test
    fun christmasTemplatesLeadOnlyInTheirSeason() {
        listOf(11 to 1, 12 to 24, 1 to 6).forEach { (m, d) -> assertEquals("$d.$m.", 1, titles(m, d).indexOf(R.string.shutter_group_christmas)) }
        listOf(1 to 7, 6 to 15, 10 to 31).forEach { (m, d) -> assertEquals("$d.$m.", R.string.shutter_group_christmas, titles(m, d).last()) }
    }

    @Test
    fun everyTemplateIsOfferedOnceAllYear() {
        listOf(LocalDate.of(2027, 12, 1), LocalDate.of(2027, 6, 1)).forEach { day ->
            assertEquals(CaptureMode.entries.toSet(), captureModeGroups(day).flatMap { it.second }.also { assertEquals(it.size, it.toSet().size) }.toSet())
        }
    }
}
