package xyz.xenondevs.nova.serialization.cbf

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import io.papermc.paper.registry.set.RegistryKeySet
import io.papermc.paper.registry.tag.TagKey
import org.bukkit.Keyed
import xyz.xenondevs.cbf.Cbf
import xyz.xenondevs.cbf.serializer.BinarySerializer
import xyz.xenondevs.nova.registry.NovaRegistry
import xyz.xenondevs.nova.registry.NovaRegistryElement
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.registry.RegistryEntrySet
import kotlin.enums.enumEntries

/**
 * Registers [NovaRegistryElementBinarySerializer], [NovaRegistryEntryBinarySerializer] (also for [RegistryElementHolder.Nova])
 * and [NovaRegistryEntrySetBinarySerializer] for the given [registry] to [Cbf].
 */
inline fun <reified T : NovaRegistryElement<T>> Cbf.registerRegistrySerializers(registry: NovaRegistry<T>) {
    registerSerializer<T>(NovaRegistryElementBinarySerializer(registry))
    registerSerializer<RegistryEntry.Nova<T>>(NovaRegistryEntryBinarySerializer(registry))
    // all Nova registry element holders are registry entries
    @Suppress("UNCHECKED_CAST")
    registerSerializer<RegistryElementHolder.Nova<T>>(NovaRegistryEntryBinarySerializer(registry) as BinarySerializer<RegistryElementHolder.Nova<T>>)
    registerSerializer<RegistryEntrySet.Nova<T>>(NovaRegistryEntrySetBinarySerializer(registry))
}

/**
 * Registers [PaperRegistryElementBinarySerializer], [PaperRegistryEntryBinarySerializer], [PaperRegistryElementHolderBinarySerializer],
 * [PaperRegistryEntrySetBinarySerializer], [TypedKeyBinarySerializer], [TagKeyBinarySerializer] and [RegistryKeySetBinarySerializer]
 * for the given [registry] and [registryAccess] to [Cbf].
 */
inline fun <reified T : Keyed> Cbf.registerRegistrySerializers(
    registry: RegistryKey<T>,
    registryAccess: RegistryAccess = RegistryAccess.registryAccess()
) {
    registerSerializer<T>(PaperRegistryElementBinarySerializer(registry, registryAccess))
    registerRegistrySerializersCommon(registry, registryAccess)
}

/**
 * Registers [PaperRegistryElementBinarySerializer], [PaperRegistryEntryBinarySerializer], [PaperRegistryElementHolderBinarySerializer],
 * [PaperRegistryEntrySetBinarySerializer], [TypedKeyBinarySerializer], [TagKeyBinarySerializer] and [RegistryKeySetBinarySerializer]
 * for the given [registry] and [registryAccess] to [Cbf].
 */
@JvmName("registerRegistrySerializersEnum")
inline fun <reified T> Cbf.registerRegistrySerializers(
    registry: RegistryKey<T>,
    registryAccess: RegistryAccess = RegistryAccess.registryAccess()
) where T : Enum<T>, T : Keyed {
    val enumEntries = enumEntries<T>().associateBy { it.name }
    registerSerializer<T>(PaperRegistryElementBinarySerializer(registry, registryAccess, enumEntries))
    registerRegistrySerializersCommon(registry, registryAccess)
}

inline fun <reified T : Keyed> Cbf.registerRegistrySerializersCommon(registry: RegistryKey<T>, registryAccess: RegistryAccess) {
    registerSerializer<RegistryEntry.Paper<T>>(PaperRegistryEntryBinarySerializer(registry, registryAccess))
    registerSerializer<RegistryElementHolder.Paper<T>>(PaperRegistryElementHolderBinarySerializer(registry, registryAccess))
    registerSerializer<RegistryEntrySet.Paper<T>>(PaperRegistryEntrySetBinarySerializer(registry, registryAccess))
    registerSerializer<TypedKey<T>>(TypedKeyBinarySerializer(registry))
    registerSerializer<TagKey<T>>(TagKeyBinarySerializer(registry))
    registerSerializer<RegistryKeySet<T>>(RegistryKeySetBinarySerializer(registry, registryAccess))
}