package de.optibooth.settings

import java.util.Locale

/**
 * Event texts that are data, not UI: they are stored in settings and profiles and printed on
 * photos, so they are created once in the device language (no Context at hand there).
 */
internal enum class EventTexts(val christmasName: String, private val greeting: String) {
    ENGLISH("Christmas", "Merry Christmas"),
    GERMAN("Weihnachten", "Frohe Weihnachten");

    fun christmasTitle(year: Int): String = "$greeting $year"

    companion object {
        fun of(locale: Locale): EventTexts = if (locale.language == Locale.GERMAN.language) GERMAN else ENGLISH
    }
}
