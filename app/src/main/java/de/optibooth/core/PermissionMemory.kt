package de.optibooth.core

enum class PermissionAnswer { GRANTED, DISMISSED, DENIED, BLOCKED }

/**
 * Android does not tell a dialog that was closed without an answer from a permanent refusal: both
 * times there is no permission and no rationale. The difference is whether it was refused before.
 */
object PermissionMemory {
    /** @param deniedBefore a refusal was seen earlier; [rationale]: shouldShowRequestPermissionRationale after the answer. */
    fun answer(granted: Boolean, rationale: Boolean, deniedBefore: Boolean): PermissionAnswer = when {
        granted -> PermissionAnswer.GRANTED
        rationale -> PermissionAnswer.DENIED
        deniedBefore -> PermissionAnswer.BLOCKED
        else -> PermissionAnswer.DISMISSED
    }

    /** Unasked, only while Android would show its dialog; a tap may always try, the operator may have reset the permission. */
    fun mayAsk(userInitiated: Boolean, rationale: Boolean, deniedBefore: Boolean): Boolean =
        userInitiated || rationale || !deniedBefore
}
