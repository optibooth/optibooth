package de.optibooth.settings

import de.optibooth.kiosk.AdminPin
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * Lenient decoding of the persisted settings JSON. A single unreadable field (type change,
 * hand-edited backup, partial write) must not reset the whole booth: every field that still
 * decodes is kept, the others fall back to their defaults. Security state fails closed: an admin
 * PIN or kiosk flag that was set but can't be read keeps the booth locked.
 */
internal object SettingsCodec {

    class Decoded(
        val settings: OptiboothSettings,
        /** Persisted fields that could not be decoded and fell back (empty for a clean decode). */
        val droppedFields: Set<String>,
        /** The raw JSON was not fully readable; the caller keeps a backup copy of it. */
        val corrupt: Boolean
    )

    private const val PIN_FIELD = "adminPinHash"
    private const val KIOSK_FIELD = "kioskModeEnabled"

    fun encode(settings: OptiboothSettings): String = SettingsStore.json.encodeToString(settings)

    /** `resetGuestStyle` came with the same version (1.9) and is always written. */
    fun predatesFrameMix(raw: String): Boolean = "\"resetGuestStyle\"" !in raw

    fun predatesStyles(raw: String): Boolean = "\"collageStyle\"" !in raw

    fun decode(raw: String): Decoded = decodeStored(raw).let { Decoded(it.settings.withOfferedTemplates(), it.droppedFields, it.corrupt) }

    private fun decodeStored(raw: String): Decoded {
        val json = SettingsStore.json
        runCatching { json.decodeFromString<OptiboothSettings>(raw) }
            .getOrNull()
            ?.let { return Decoded(it, emptySet(), corrupt = false) }

        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return Decoded(failClosed(OptiboothSettings(), raw, unreadable = setOf(PIN_FIELD, KIOSK_FIELD)), setOf("*"), corrupt = true)

        val readable = obj.filter { (key, value) ->
            runCatching { json.decodeFromJsonElement<OptiboothSettings>(JsonObject(mapOf(key to value))) }.isSuccess
        }
        val recovered = runCatching { json.decodeFromJsonElement<OptiboothSettings>(JsonObject(readable)) }
            .getOrDefault(OptiboothSettings())
        val dropped = obj.keys - readable.keys
        return Decoded(failClosed(recovered, raw, dropped), dropped, corrupt = true)
    }

    /**
     * Security fields after a partial decode: never let corruption turn a locked booth into an
     * open one. A PIN that was set but can't be recovered becomes [AdminPin.UNREADABLE] (matches
     * nothing, the booth stays locked); a kiosk flag that can't be read stays on.
     */
    private fun failClosed(recovered: OptiboothSettings, raw: String, unreadable: Set<String>): OptiboothSettings {
        var result = recovered
        if (PIN_FIELD in unreadable && Regex("\"$PIN_FIELD\"\\s*:\\s*(?!null\\b)").containsMatchIn(raw)) {
            val scanned = Regex("\"$PIN_FIELD\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.get(1)
            result = result.copy(adminPinHash = scanned ?: AdminPin.UNREADABLE)
        }
        if (KIOSK_FIELD in unreadable && raw.contains("\"$KIOSK_FIELD\"")) {
            val off = Regex("\"$KIOSK_FIELD\"\\s*:\\s*\"?false\\b").containsMatchIn(raw)
            if (!off) result = result.copy(kioskModeEnabled = true)
        }
        return result
    }
}
