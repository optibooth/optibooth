package de.optibooth.settings

import java.time.LocalDate
import java.util.Locale

/** Date for the year in titles. Screenshot tests pin it, or their pictures would be wrong every January. */
internal object EventDate {
    @Volatile
    var today: () -> LocalDate = LocalDate::now
}

/**
 * Event texts that are data, not UI: they are stored in settings and profiles and printed on
 * photos, so they are created once in the device language (no Context at hand there).
 */
internal enum class EventTexts(
    val party: Event,
    val christmas: Event,
    val newYear: Event,
    val wedding: Event,
    val birthday: Event
) {
    ENGLISH(
        party = Event("Party", "Our party"),
        christmas = Event("Christmas", "Merry Christmas"),
        newYear = Event("New Year's Eve", "Happy New Year"),
        wedding = Event("Wedding", "Our wedding"),
        birthday = Event("Birthday", "Happy Birthday")
    ),
    GERMAN(
        party = Event("Feier", "Unsere Feier"),
        christmas = Event("Weihnachten", "Frohe Weihnachten"),
        newYear = Event("Silvester", "Frohes neues Jahr"),
        wedding = Event("Hochzeit", "Unsere Hochzeit"),
        birthday = Event("Geburtstag", "Alles Gute zum Geburtstag")
    );

    /** [name] of the profile, [greeting] on the photos. */
    class Event(val name: String, val greeting: String) {
        fun title(year: Int): String = "$greeting $year"
    }

    fun of(occasion: Occasion): Event = when (occasion) {
        Occasion.PARTY -> party
        Occasion.CHRISTMAS -> christmas
        Occasion.NEW_YEAR -> newYear
        Occasion.WEDDING -> wedding
        Occasion.BIRTHDAY -> birthday
    }

    companion object {
        fun of(locale: Locale): EventTexts = if (locale.language == Locale.GERMAN.language) GERMAN else ENGLISH

        private val TITLE = Regex("(.+) (\\d{4})")

        /** [title] with the current year if it is one the app made in an earlier year, in either language; else unchanged. */
        fun renewed(title: String, today: LocalDate = EventDate.today()): String {
            val (greeting, year) = TITLE.matchEntire(title)?.destructured ?: return title
            for (texts in entries) {
                val current = when (greeting) {
                    texts.party.greeting, texts.christmas.greeting, texts.wedding.greeting -> today.year
                    texts.newYear.greeting -> BuiltInProfiles.comingYear(today)
                    else -> continue
                }
                return if (year.toInt() < current) "$greeting $current" else title
            }
            return title
        }
    }
}
