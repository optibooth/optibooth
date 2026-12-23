package de.optibooth.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource

/**
 * User-visible text produced outside the Compose layer (controllers, ViewModel). Keeps string
 * resources resolvable at render time (locale/config changes) and the logic layer testable
 * on the JVM without Android resources.
 */
@Immutable
sealed interface UiText {
    /** Text that is already final, e.g. a message coming from a camera or a non-UI module. */
    data class Plain(val value: String) : UiText

    /** A string resource with optional format arguments (`%1$s`, `%1$d`, …); a [UiText] argument is resolved first. */
    data class Res(@StringRes val id: Int, val args: List<Any>) : UiText {
        constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())
    }
}

@Composable
fun UiText.asString(): String = when (this) {
    is UiText.Plain -> value
    is UiText.Res -> if (args.isEmpty()) stringResource(id) else stringResource(id, *args.map { if (it is UiText) it.asString() else it }.toTypedArray())
}

fun UiText.asString(context: Context): String = when (this) {
    is UiText.Plain -> value
    is UiText.Res -> if (args.isEmpty()) context.getString(id) else context.getString(id, *args.map { if (it is UiText) it.asString(context) else it }.toTypedArray())
}
