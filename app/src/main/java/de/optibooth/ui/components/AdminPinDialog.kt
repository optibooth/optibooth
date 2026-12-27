package de.optibooth.ui.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import de.optibooth.R
import de.optibooth.kiosk.AdminPin
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.StatusRed
import de.optibooth.ui.SurfaceCard
import kotlinx.coroutines.delay

/** A new PIN is typed twice: it is never shown, and a slip would lock the operator out. */
@Composable
internal fun NewAdminPinDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var mismatches by remember { mutableIntStateOf(0) }
    val repeating = first != null
    AdminPinDialog(
        title = stringResource(if (repeating) R.string.settings_capture_pin_repeat else R.string.settings_capture_pin_new),
        confirmLabel = stringResource(if (repeating) R.string.common_save else R.string.common_next),
        wrongAttempts = if (repeating) 0 else mismatches,
        wrongText = stringResource(R.string.pin_mismatch),
        step = if (repeating) 1 else 0,
        onSubmit = { pin ->
            when (first) {
                null -> first = pin
                pin -> onSave(pin)
                else -> {
                    first = null
                    mismatches++
                }
            }
        },
        onDismiss = onDismiss
    )
}

/**
 * Numeric PIN entry. Used both to unlock the settings ([wrongAttempts] drives the error state,
 * [lockedUntilMs] the backoff countdown) and to define a new PIN.
 */
@Composable
internal fun AdminPinDialog(
    title: String,
    confirmLabel: String,
    wrongAttempts: Int = 0,
    wrongText: String = stringResource(R.string.pin_wrong),
    /** Changes with every new thing asked for; the field starts empty again. */
    step: Int = 0,
    /** Wall-clock end of the wrong-PIN lock; input is disabled until then. */
    lockedUntilMs: Long? = null,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pinState = rememberTextFieldState()
    val pin = pinState.text.toString()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(wrongAttempts, step) { if (wrongAttempts > 0 || step > 0) pinState.clearText() }
    var remainingSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lockedUntilMs) {
        while (true) {
            val left = ((lockedUntilMs ?: 0L) - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingSec = (left + 999) / 1000
            if (left <= 0L) break
            delay(left % 1000 + 1)
        }
    }
    val locked = remainingSec > 0
    val valid = !locked && AdminPin.isValidFormat(pin)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = Color.White,
        icon = {
            Icon(
                if (locked) Icons.Rounded.LockClock else Icons.Rounded.Lock,
                contentDescription = null,
                tint = if (locked) StatusRed else AccentChampagne
            )
        },
        title = { Text(title) },
        text = {
            OutlinedSecureTextField(
                state = pinState,
                inputTransformation = PinDigits,
                // Never reveal the last digit: guests stand next to the booth.
                textObfuscationMode = TextObfuscationMode.Hidden,
                enabled = !locked,
                isError = wrongAttempts > 0 || locked,
                supportingText = {
                    Text(
                        when {
                            locked -> stringResource(R.string.pin_locked, formatRemaining(remainingSec))
                            wrongAttempts > 0 -> wrongText
                            else -> stringResource(R.string.pin_digits_hint, AdminPin.MIN_LENGTH, AdminPin.MAX_LENGTH)
                        },
                        color = if (wrongAttempts > 0 || locked) StatusRed else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                onKeyboardAction = { if (valid) onSubmit(pin) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = AccentChampagne,
                    unfocusedBorderColor = GlassBorder
                ),
                modifier = Modifier.focusRequester(focus)
            )
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = AccentChampagne, contentColor = Color.Black)
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = Color.White) }
        }
    )
}

private val PinDigits = InputTransformation {
    val typed = asCharSequence().toString()
    val digits = typed.filter(Char::isDigit).take(AdminPin.MAX_LENGTH)
    if (digits != typed) replace(0, length, digits)
}

/** "0:45" / "12:05" */
private fun formatRemaining(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)
