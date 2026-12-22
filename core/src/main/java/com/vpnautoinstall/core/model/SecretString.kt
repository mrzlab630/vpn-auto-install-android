package com.vpnautoinstall.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Redacts ordinary interpolation (including enclosing data classes). Serialize only inside the vault. */
@Serializable(with = SecretString.Serializer::class)
class SecretString(private val value: String) {
    fun reveal(): String = value
    fun isEmpty(): Boolean = value.isEmpty()
    override fun toString(): String = "••••••"
    override fun equals(other: Any?): Boolean = other is SecretString && value == other.value
    override fun hashCode(): Int = value.hashCode()

    object Serializer : KSerializer<SecretString> {
        override val descriptor = PrimitiveSerialDescriptor("SecretString", PrimitiveKind.STRING)
        override fun serialize(encoder: Encoder, value: SecretString) = encoder.encodeString(value.value)
        override fun deserialize(decoder: Decoder) = SecretString(decoder.decodeString())
    }
}
