package de.optibooth.settings

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Skips scenes this version does not know: a profile from a newer one must stay readable. */
internal object AttractScenesSerializer : KSerializer<Set<AttractScene>> {
    private val names = SetSerializer(String.serializer())
    override val descriptor = names.descriptor

    override fun serialize(encoder: Encoder, value: Set<AttractScene>) = names.serialize(encoder, value.mapTo(linkedSetOf()) { it.name })

    override fun deserialize(decoder: Decoder): Set<AttractScene> =
        names.deserialize(decoder).mapNotNullTo(linkedSetOf()) { name -> AttractScene.entries.firstOrNull { it.name == name } }
}
