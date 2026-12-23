package de.optibooth.core

import androidx.annotation.StringRes

/**
 * Failure whose cause the operator gets to read. [message] is English and meant for logs; the UI
 * shows [textRes] in the device language.
 */
open class LocalizedException(
    @param:StringRes val textRes: Int,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)
