package de.optibooth.camera.driver.sony

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Date and time of the body: local time with UTC offset. It cannot be read, only set. */
internal object SonyClock {
    const val PROP_DATE_TIME = 0xD223
    private val FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'.0'xx", Locale.ROOT)

    fun text(now: ZonedDateTime): String = FORMAT.format(now)

    fun set(sony: SonyPtp, now: ZonedDateTime) {
        if (sony.props[PROP_DATE_TIME]?.writable == true) sony.setExtPropertyText(PROP_DATE_TIME, text(now))
    }
}
