@file:OptIn(UnstableProviderApi::class)

package xyz.xenondevs.nova.registry

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryBuilder
import io.papermc.paper.registry.RegistryBuilderFactory
import io.papermc.paper.registry.RegistryElement
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import io.papermc.paper.registry.data.RegistryBuilderProvider
import net.kyori.adventure.key.Key
import org.bukkit.Keyed
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.UnstableProviderApi
import xyz.xenondevs.commons.provider.provider

/**
 * Holds an element of a registry, either by referencing a registered element through a [RegistryEntry],
 * or by holding an [InlinedRegistryElement] that is not registered.
 */
sealed interface RegistryElementHolder<out T : Keyed> : Provider<T> {
    
    /**
     * Holds an element of a Paper registry.
     */
    sealed interface Paper<out T : Keyed> : RegistryElementHolder<T> {
        
        /**
         * The registry key of the registry that the held element belongs to.
         */
        val registry: RegistryKey<@UnsafeVariance T>
        
    }
    
    /**
     * Holds an element of a Nova registry.
     */
    sealed interface Nova<out T : NovaRegistryElement<T>> : RegistryElementHolder<T> {
        
        /**
         * The registry that the held element belongs to.
         */
        val registry: NovaRegistry<T>
        
    }
    
}

/**
 * A [RegistryElementHolder] that holds an element that is not registered (an inlined element).
 */
sealed interface InlinedRegistryElement<out T : Keyed> : RegistryElementHolder<T> {
    
    /**
     * An inlined element of a Paper registry.
     */
    sealed interface Paper<out T> : InlinedRegistryElement<T>, RegistryElementHolder.Paper<T>
        where T : Keyed, T : RegistryElement.Inlineable<@UnsafeVariance T, *, *> {
        
        /**
         * Configures the [RegistryBuilderFactory] that the held element is built from.
         */
        val builder: RegistryBuilderFactory<@UnsafeVariance T, *>.() -> Unit
        
    }
    
    companion object {
        
        /**
         * Creates a [InlinedRegistryElement.Paper] of an inlined element of [registry] that is built via [builder].
         */
        fun <T, B : RegistryBuilder<T>> paper(
            registry: RegistryKey<T>,
            builder: B.() -> Unit
        ): Paper<T> where T : Keyed, T : RegistryElement.Inlineable<T, *, B> =
            PaperInlinedRegistryElementImpl(registry) { empty().apply(builder) }
        
    }
    
}

private class PaperInlinedRegistryElementImpl<T, B : RegistryBuilder<T>> private constructor(
    override val registry: RegistryKey<T>,
    private val typedBuilder: RegistryBuilderFactory<T, out B>.() -> Unit,
    override val delegate: Provider<T>
) : InlinedRegistryElement.Paper<T>, Provider<T> by delegate
    where T : Keyed, T : RegistryElement.Inlineable<T, *, B> {
    
    @Suppress("UNCHECKED_CAST")
    override val builder: RegistryBuilderFactory<T, *>.() -> Unit
        get() = typedBuilder as RegistryBuilderFactory<T, *>.() -> Unit
    
    constructor(registry: RegistryKey<T>, builder: RegistryBuilderFactory<T, out B>.() -> Unit) : this(
        registry,
        builder,
        provider { RegistryBuilderProvider.instance().create(registry) { builder(it) } }
    )
    
    override fun toString(): String = "${registry.key().asString()}/inlined"
    
}

/**
 * Represents a key-value pair in a registry.
 *
 * Two registry entries are considered equal `==` iff their registries and keys match.
 */
sealed interface RegistryEntry<out T : Keyed> : RegistryElementHolder<T> {
    
    /**
     * The key of the registry entry.
     */
    val key: Key
    
    /**
     * Represents a key-value pair in a Paper registry.
     */
    sealed interface Paper<out T : Keyed> : RegistryEntry<T>, RegistryElementHolder.Paper<T>
    
    /**
     * Represents a key-value pair in a Nova registry.
     */
    sealed interface Nova<out T : NovaRegistryElement<T>> : RegistryEntry<T>, RegistryElementHolder.Nova<T>
    
    companion object {
        
        /**
         * Returns a [RegistryEntry.Paper] for the given [key], lazily resolving from [registryAccess].
         *
         * * If this function is called during bootstrap and the key is not present in the registry,
         *   an erroneous [Paper] is returned that throws [NoSuchElementException] when trying to resolve it.
         *   Additionally, server startup will fail.
         * * If this function is called after bootstrap and the key is not present in the registry,
         *   a [NoSuchElementException] is thrown immediately.
         */
        fun <T : Keyed> paper(
            key: TypedKey<T>,
            registryAccess: RegistryAccess = RegistryAccess.registryAccess()
        ): Paper<T> {
            fun resolve(): T {
                return registryAccess.getRegistry(key.registryKey()).get(key)
                    ?: throw NoSuchElementException("No element under ${key.key().asString()} in registry ${key.registryKey().key().asString()}")
            }
            
            if (RegistryContext.isInBootstrapPhase) {
                val entry = PaperRegistryEntry(key, provider(::resolve))
                RegistryContext.trackUnresolvedEntry(key, registryAccess)
                return entry
            } else {
                return PaperRegistryEntry(key, provider(resolve()))
            }
        }
        
        /**
         * Returns a [RegistryEntry.Paper] for the given [value].
         * It is the callers responsibility to verify that the value is actually present in the registry.
         */
        fun <T : Keyed> paper(
            registry: RegistryKey<T>,
            value: T
        ): Paper<T> = PaperRegistryEntry(TypedKey.create(registry, value.key), provider(value))
        
        /**
         * Returns a provider of a [RegistryEntry.Paper] for the given [key], resolving from [registryAccess].
         * When the key is not present in the registry, the returned provider's value will be `null`.
         * Trying to resolve the returned provider before paper registries are available will result in an exception.
         */
        fun <T : Keyed> optionalPaper(
            key: TypedKey<T>,
            registryAccess: RegistryAccess = RegistryAccess.registryAccess()
        ): Provider<Paper<T>?> = provider {
            val value = registryAccess.getRegistry(key.registryKey()).get(key)
            if (value != null) PaperRegistryEntry(key, provider(value)) else null
        }
        
    }
    
}

/**
 * Flat-maps the value of this provider via [transform].
 * During [bootstrap phase][RegistryContext.isInBootstrapPhase], uses [Provider.flatMap], otherwise [Provider.immediateFlatMap].
 * This allows creating flat-mapped providers based off of [RegistryEntries][RegistryEntry] lazily during bootstrap phase,
 * where resolving their value is not possible, without paying for the extra overhead post-bootstrap, where [immediateFlatMap] can be used.
 *
 * The idea behind this is that for non-reloadable registries, [immediateFlatMap] basically just calls `transform(get())`, so no intemediate
 * flat-mapping provider needs to be created. For reloadable registries, the difference behind [flatMap] and [immediateFlatMap] should be negligible.
 */
fun <T, R> Provider<T>.bootstrapFlatMap(transform: (T) -> Provider<R>): Provider<R> =
    if (RegistryContext.isInBootstrapPhase) flatMap(transform) else immediateFlatMap(transform)

/**
 * Flattens the value of this provider.
 * During [bootstrap phase][RegistryContext.isInBootstrapPhase], uses [Provider.flatMap], otherwise [Provider.immediateFlatMap].
 * This allows creating flat-mapped providers based off of [RegistryEntries][RegistryEntry] lazily during bootstrap phase,
 * where resolving their value is not possible, without paying for the extra overhead post-bootstrap, where [immediateFlatMap] can be used.
 *
 * The idea behind this is that for non-reloadable registries, [immediateFlatMap] basically just calls `transform(get())`, so no intemediate
 * flat-mapping provider needs to be created. For reloadable registries, the difference behind [flatMap] and [immediateFlatMap] should be negligible.
 */
fun <T> Provider<Provider<T>>.bootstrapFlatten(): Provider<T> = bootstrapFlatMap { it }

private class PaperRegistryEntry<T : Keyed>(
    typedKey: TypedKey<T>,
    override val delegate: Provider<T>
) : RegistryEntry.Paper<T>, Provider<T> by delegate {
    
    override val key: Key = typedKey.key()
    override val registry: RegistryKey<T> = typedKey.registryKey()
    
    override fun equals(other: Any?): Boolean {
        return other === this ||
            (other is RegistryEntry.Paper<*>
                && other.registry == registry
                && other.key == key)
    }
    
    override fun hashCode(): Int {
        var result = registry.hashCode()
        result = 31 * result + key.hashCode()
        return result
    }
    
    override fun toString(): String = "${registry.key().asString()}/${key.asString()}"
    
}

internal class NovaRegistryEntry<T : NovaRegistryElement<T>>(
    override val registry: NovaRegistry<T>,
    override val key: Key,
    override val delegate: Provider<T>
) : RegistryEntry.Nova<T>, Provider<T> by delegate {
    
    override fun equals(other: Any?): Boolean {
        return other === this ||
            (other is RegistryEntry.Nova<*>
                && other.registry == registry
                && other.key == key)
    }
    
    override fun hashCode(): Int {
        var result = registry.hashCode()
        result = 31 * result + key.hashCode()
        return result
    }
    
    override fun toString(): String = "${registry.key.asString()}/${key.asString()}"
    
}
