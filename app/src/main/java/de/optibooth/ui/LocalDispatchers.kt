package de.optibooth.ui

import androidx.compose.runtime.staticCompositionLocalOf
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.DispatcherProvider

/**
 * Injected [DispatcherProvider] for composables that do small file reads (dates, clip metadata),
 * so they follow the same dispatchers as the rest of the app (and tests) instead of hard-coding
 * `Dispatchers.IO`. Provided by `MainActivity`; previews and screenshots get the default.
 */
val LocalDispatchers = staticCompositionLocalOf<DispatcherProvider> { DefaultDispatcherProvider }
