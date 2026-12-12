package xyz.xenondevs.nova.serialization.kotlinx

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import org.bukkit.Keyed
import org.bukkit.MusicInstrument
import org.bukkit.Sound
import org.bukkit.inventory.meta.trim.TrimMaterial
import org.bukkit.inventory.meta.trim.TrimPattern
import xyz.xenondevs.nova.registry.InlinedRegistryElement
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.registry.alias.SoundHolder

/**
 * Open base class for specialized [RegistryElementHolder.Paper] serializers of Paper registries.
 *
 * [RegistryEntries][RegistryEntry.Paper] are serialized as a string of `namespace:value`.
 * [InlinedRegistryElements][InlinedRegistryElement.Paper] are serialized as an object in a registry-specific format,
 * mirroring the format used by vanilla (e.g. `{"sound_id": "namespace:value", "range": 16.0}` for sound events).
 * Registries that do not support inlined elements only accept references.
 *
 * Deserialization only supports JSON.
 */
open class PaperRegistryElementHolderSerializer<T : Keyed>(
    /**
     * The registry this serializer is for.
     */
    val registryKey: RegistryKey<T>,
    /**
     * The registry access to retrieve the registry from.
     */
    val registryAccess: RegistryAccess = RegistryAccess.registryAccess()
) : JsonMultiFormatSerializer<RegistryElementHolder.Paper<T>>(
    "xyz.xenondevs.nova.PaperRegistryElementHolderSerializer.${registryKey.key().asString()}"
) {
    
    private val entrySerializer = PaperRegistryEntrySerializer(registryKey, registryAccess)
    private val inlinedSerializer = inlinedElementSerializer(registryKey)
    
    final override fun selectSerializer(value: RegistryElementHolder.Paper<T>): SerializationStrategy<*> = when (value) {
        is RegistryEntry.Paper -> entrySerializer
        is InlinedRegistryElement.Paper -> inlinedSerializer
            ?: throw SerializationException("Registry ${registryKey.key().asString()} does not support inlined elements")
    }
    
    final override fun selectDeserializer(element: JsonElement): DeserializationStrategy<RegistryElementHolder.Paper<T>> = when (element) {
        is JsonPrimitive if element.isString -> entrySerializer
        is JsonObject -> inlinedSerializer
            ?: throw SerializationException("Expected a string (registry ${registryKey.key().asString()} does not support inlined elements)")
        
        else -> throw SerializationException("Expected a string or an object for a registry element holder, but got $element")
    }
    
}

@Suppress("UNCHECKED_CAST")
private fun <T : Keyed> inlinedElementSerializer(registryKey: RegistryKey<T>): KSerializer<out RegistryElementHolder.Paper<T>>? = when (registryKey) {
    RegistryKey.SOUND_EVENT -> InlinedSoundSerializer
    RegistryKey.INSTRUMENT -> InlinedInstrumentSerializer
    RegistryKey.TRIM_PATTERN -> InlinedTrimPatternSerializer
    RegistryKey.TRIM_MATERIAL -> InlinedTrimMaterialSerializer
    else -> null
} as KSerializer<out RegistryElementHolder.Paper<T>>?

private object ComponentAsJsonSerializer : KSerializer<Component> {
    
    override val descriptor = SerialDescriptor("xyz.xenondevs.nova.Component", JsonElement.serializer().descriptor)
    
    override fun serialize(encoder: Encoder, value: Component) {
        encoder as? JsonEncoder
            ?: throw SerializationException("Components can only be serialized to JSON")
        encoder.encodeJsonElement(encoder.json.parseToJsonElement(GsonComponentSerializer.gson().serialize(value)))
    }
    
    override fun deserialize(decoder: Decoder): Component {
        decoder as? JsonDecoder
            ?: throw SerializationException("Components can only be deserialized from JSON")
        return GsonComponentSerializer.gson().deserialize(decoder.decodeJsonElement().toString())
    }
    
}

/**
 * Mirrors the format of vanilla's direct (inlined) sound event codec.
 */
@Serializable
private class InlinedSoundData(
    @SerialName("sound_id")
    @Serializable(with = KeySerializer::class)
    val location: Key,
    val range: Float? = null
)

private object InlinedSoundSerializer : KSerializer<InlinedRegistryElement.Paper<Sound>> {
    
    override val descriptor = SerialDescriptor("xyz.xenondevs.nova.InlinedSound", InlinedSoundData.serializer().descriptor)
    
    override fun serialize(encoder: Encoder, value: InlinedRegistryElement.Paper<Sound>) {
        val sound = value.get()
        encoder.encodeSerializableValue(InlinedSoundData.serializer(), InlinedSoundData(sound.location(), sound.fixedRange))
    }
    
    override fun deserialize(decoder: Decoder): InlinedRegistryElement.Paper<Sound> {
        val data = decoder.decodeSerializableValue(InlinedSoundData.serializer())
        return InlinedRegistryElement.paper(RegistryKey.SOUND_EVENT) {
            location(data.location).fixedRange(data.range)
        }
    }
    
}

/**
 * Mirrors the format of vanilla's direct (inlined) instrument codec.
 */
@Serializable
private class InlinedInstrumentData(
    @SerialName("sound_event")
    val soundEvent: SoundHolder,
    @SerialName("use_duration")
    val useDuration: Float,
    val range: Float,
    @SerialName("durability_damage")
    val durabilityDamage: Int = 0,
    @Serializable(with = ComponentAsJsonSerializer::class)
    val description: Component
)

private object InlinedInstrumentSerializer : KSerializer<InlinedRegistryElement.Paper<MusicInstrument>> {
    
    override val descriptor = SerialDescriptor("xyz.xenondevs.nova.InlinedInstrument", InlinedInstrumentData.serializer().descriptor)
    
    override fun serialize(encoder: Encoder, value: InlinedRegistryElement.Paper<MusicInstrument>) {
        throw UnsupportedOperationException("Serializing inlined MusicInstrument is not supported because Paper API does not expose durabilityDamage")
    }
    
    override fun deserialize(decoder: Decoder): InlinedRegistryElement.Paper<MusicInstrument> {
        val data = decoder.decodeSerializableValue(InlinedInstrumentData.serializer())
        return InlinedRegistryElement.paper(RegistryKey.INSTRUMENT) {
            duration(data.useDuration)
            range(data.range)
            durabilityDamage(data.durabilityDamage)
            description(data.description)
            when (val sound = data.soundEvent) {
                is RegistryEntry.Paper -> soundEvent(TypedKey.create(RegistryKey.SOUND_EVENT, sound.key))
                is InlinedRegistryElement.Paper -> soundEvent { sound.builder(it) }
            }
        }
    }
    
}

/**
 * Mirrors the format of vanilla's direct (inlined) trim pattern codec.
 */
@Serializable
private class InlinedTrimPatternData(
    @SerialName("asset_id")
    @Serializable(with = KeySerializer::class)
    val assetId: Key,
    @Serializable(with = ComponentAsJsonSerializer::class)
    val description: Component,
    val decal: Boolean = false
)

private object InlinedTrimPatternSerializer : KSerializer<InlinedRegistryElement.Paper<TrimPattern>> {
    
    override val descriptor = SerialDescriptor("xyz.xenondevs.nova.InlinedTrimPattern", InlinedTrimPatternData.serializer().descriptor)
    
    override fun serialize(encoder: Encoder, value: InlinedRegistryElement.Paper<TrimPattern>) {
        throw UnsupportedOperationException("Serializing inlined TrimPattern is not supported because Paper API does not expose assetId and decal")
    }
    
    override fun deserialize(decoder: Decoder): InlinedRegistryElement.Paper<TrimPattern> {
        val data = decoder.decodeSerializableValue(InlinedTrimPatternData.serializer())
        return InlinedRegistryElement.paper(RegistryKey.TRIM_PATTERN) {
            assetId(data.assetId)
            description(data.description)
            decal(data.decal)
        }
    }
    
}

/**
 * Mirrors the format of vanilla's direct (inlined) trim material codec.
 */
@Serializable
private class InlinedTrimMaterialData(
    @SerialName("palette_id")
    @Serializable(with = KeySerializer::class)
    val paletteId: Key,
    @Serializable(with = ComponentAsJsonSerializer::class)
    val description: Component
)

private object InlinedTrimMaterialSerializer : KSerializer<InlinedRegistryElement.Paper<TrimMaterial>> {
    
    override val descriptor = SerialDescriptor("xyz.xenondevs.nova.InlinedTrimMaterial", InlinedTrimMaterialData.serializer().descriptor)
    
    override fun serialize(encoder: Encoder, value: InlinedRegistryElement.Paper<TrimMaterial>) {
        throw UnsupportedOperationException("Serializing inlined TrimMaterial is not supported because Paper API does not expose paletteId")
    }
    
    override fun deserialize(decoder: Decoder): InlinedRegistryElement.Paper<TrimMaterial> {
        val data = decoder.decodeSerializableValue(InlinedTrimMaterialData.serializer())
        return InlinedRegistryElement.paper(RegistryKey.TRIM_MATERIAL) {
            paletteId(data.paletteId)
            description(data.description)
        }
    }
    
}
