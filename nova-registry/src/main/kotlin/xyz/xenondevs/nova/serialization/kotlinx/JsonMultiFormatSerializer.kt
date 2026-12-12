package xyz.xenondevs.nova.serialization.kotlinx

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement

/**
 * Base class for JSON serializers that dispatch to different [SerializationStrategy] / [DeserializationStrategy]
 * instances depending on the serialized value or incoming [JsonElement] shape.
 *
 * Unlike [kotlinx.serialization.json.JsonContentPolymorphicSerializer], this class allows selecting the
 * [SerializationStrategy] explicitly via [selectSerializer] instead of looking it up through
 * [kotlinx.serialization.modules.SerializersModule].
 *
 * Deserialization only supports JSON.
 */
abstract class JsonMultiFormatSerializer<T : Any>(
    serialName: String
) : KSerializer<T> {
    
    override val descriptor: SerialDescriptor = SerialDescriptor(serialName, JsonElement.serializer().descriptor)
    
    @Suppress("UNCHECKED_CAST")
    final override fun serialize(encoder: Encoder, value: T) {
        val serializer = selectSerializer(value) as SerializationStrategy<T>
        serializer.serialize(encoder, value)
    }
    
    final override fun deserialize(decoder: Decoder): T {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("This serializer can only be used with JSON")
        val element = input.decodeJsonElement()
        return input.json.decodeFromJsonElement(selectDeserializer(element), element)
    }
    
    /**
     * Selects the [SerializationStrategy] to serialize [value].
     */
    protected abstract fun selectSerializer(value: T): SerializationStrategy<*>
    
    /**
     * Selects the [DeserializationStrategy] to deserialize [element].
     */
    protected abstract fun selectDeserializer(element: JsonElement): DeserializationStrategy<T>
    
}
