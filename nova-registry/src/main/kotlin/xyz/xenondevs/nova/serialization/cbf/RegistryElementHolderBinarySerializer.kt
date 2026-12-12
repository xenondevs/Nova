package xyz.xenondevs.nova.serialization.cbf

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import net.kyori.adventure.key.Key
import org.bukkit.Keyed
import org.bukkit.Sound
import xyz.xenondevs.cbf.io.ByteReader
import xyz.xenondevs.cbf.io.ByteWriter
import xyz.xenondevs.cbf.serializer.BinarySerializer
import xyz.xenondevs.cbf.serializer.UnversionedBinarySerializer
import xyz.xenondevs.nova.registry.InlinedRegistryElement
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry

private const val TYPE_REFERENCE: UByte = 0u
private const val TYPE_INLINED: UByte = 1u

/**
 * A binary serializer for [RegistryElementHolder.Paper] of Paper registries.
 * [RegistryEntries][RegistryEntry.Paper] are serialized by their key, [InlinedRegistryElements][InlinedRegistryElement.Paper]
 * in a registry-specific format.
 */
class PaperRegistryElementHolderBinarySerializer<T : Keyed>(
    private val registryKey: RegistryKey<T>,
    private val registryAccess: RegistryAccess
) : UnversionedBinarySerializer<RegistryElementHolder.Paper<T>>() {
    
    private val inlinedSerializer = inlinedElementBinarySerializer(registryKey)
    
    override fun readUnversioned(reader: ByteReader): RegistryElementHolder.Paper<T> {
        return when (val type = reader.readUnsignedByte()) {
            TYPE_REFERENCE -> {
                val key = Key.key(reader.readString())
                RegistryEntry.paper(TypedKey.create(registryKey, key), registryAccess)
            }
            
            TYPE_INLINED -> {
                val serializer = inlinedSerializer
                    ?: throw IllegalArgumentException("Registry ${registryKey.key().asString()} does not support inlined elements")
                serializer.read(reader)!!
            }
            
            else -> throw IllegalArgumentException("Unknown registry element holder type: $type")
        }
    }
    
    override fun writeUnversioned(obj: RegistryElementHolder.Paper<T>, writer: ByteWriter) {
        when (obj) {
            is RegistryEntry.Paper -> {
                writer.writeUnsignedByte(TYPE_REFERENCE)
                writer.writeString(obj.key.asString())
            }
            
            is InlinedRegistryElement.Paper -> {
                val serializer = inlinedSerializer
                    ?: throw IllegalArgumentException("Registry ${registryKey.key().asString()} does not support inlined elements")
                writer.writeUnsignedByte(TYPE_INLINED)
                serializer.write(obj, writer)
            }
        }
    }
    
    override fun copyNonNull(obj: RegistryElementHolder.Paper<T>): RegistryElementHolder.Paper<T> {
        return obj
    }
    
}

@Suppress("UNCHECKED_CAST")
private fun <T : Keyed> inlinedElementBinarySerializer(registryKey: RegistryKey<T>): BinarySerializer<RegistryElementHolder.Paper<T>>? = when (registryKey) {
    RegistryKey.SOUND_EVENT -> InlinedSoundBinarySerializer
    else -> null
} as BinarySerializer<RegistryElementHolder.Paper<T>>?

private object InlinedSoundBinarySerializer : UnversionedBinarySerializer<InlinedRegistryElement.Paper<Sound>>() {
    
    override fun readUnversioned(reader: ByteReader): InlinedRegistryElement.Paper<Sound> {
        val location = Key.key(reader.readString())
        val fixedRange = if (reader.readBoolean()) reader.readFloat() else null
        return InlinedRegistryElement.paper(RegistryKey.SOUND_EVENT) {
            location(location).fixedRange(fixedRange)
        }
    }
    
    override fun writeUnversioned(obj: InlinedRegistryElement.Paper<Sound>, writer: ByteWriter) {
        val sound = obj.get()
        writer.writeString(sound.location().asString())
        val fixedRange = sound.fixedRange
        writer.writeBoolean(fixedRange != null)
        if (fixedRange != null)
            writer.writeFloat(fixedRange)
    }
    
    override fun copyNonNull(obj: InlinedRegistryElement.Paper<Sound>): InlinedRegistryElement.Paper<Sound> {
        return obj
    }
    
}
