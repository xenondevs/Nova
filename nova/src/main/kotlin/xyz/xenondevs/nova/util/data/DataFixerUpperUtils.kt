package xyz.xenondevs.nova.util.data

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.DynamicOps
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.TagKey
import xyz.xenondevs.nova.registry.NovaRegistry
import xyz.xenondevs.nova.registry.NovaRegistryElement
import xyz.xenondevs.nova.util.toIdentifier
import xyz.xenondevs.nova.util.toKey
import java.io.File
import java.nio.file.Path
import kotlin.io.path.reader
import com.mojang.datafixers.util.Pair as MojangPair

fun <T : Any> Codec<T>.decodeJsonFile(dynamicOps: DynamicOps<JsonElement>, file: File) =
    decodeJsonFile(dynamicOps, file.toPath())

fun <T : Any> Codec<T>.decodeJsonFile(dynamicOps: DynamicOps<JsonElement>, file: Path) =
    file.reader().use { decode(dynamicOps, file.reader().use(JsonParser::parseReader)) }

inline fun <reified T : S, S : Any> Codec<S>.subType(): Codec<T> =
    this.comapFlatMap({ (it as? T).asDataResult("Expected subtype ${T::class.simpleName} but got ${it::class.simpleName}") }, { it })

fun <R : Any> DataResult<R>.resultOrNull(): R? = result().orElse(null)

fun <R : Any> DataResult<Holder<R>>.resultValueOrNull() = result().orElse(null)?.value()

fun <F : Any, S : Any> DataResult<MojangPair<F, S>>.resultFirstOrNull() = result().orElse(null)?.first

fun <F : Any, S : Any> DataResult<MojangPair<Holder<F>, S>>.resultFirstValueOrNull() = result().orElse(null)?.first?.value()

fun <R : Any> DataResult<R>.getOrThrow(message: String): R {
    return if (result().isPresent) result().get()
    else throw IllegalStateException(message, IllegalArgumentException(error().get().toString()))
}

fun <R : Any> DataResult<R>.getOrThrow(): R {
    return if (result().isPresent) result().get()
    else throw IllegalArgumentException(error().get().toString())
}

fun <R : Any> DataResult<Holder<R>>.getValueOrThrow(message: String): R {
    return if (result().isPresent) result().get().value()
    else throw IllegalStateException(message, IllegalArgumentException(error().get().toString()))
}

fun <R : Any> DataResult<Holder<R>>.getValueOrThrow(): R {
    return if (result().isPresent) result().get().value()
    else throw IllegalArgumentException(error().get().toString())
}

fun <F : Any, S : Any> DataResult<MojangPair<F, S>>.getFirstOrThrow(message: String): F {
    return if (result().isPresent) result().get().first
    else throw IllegalStateException(message, IllegalArgumentException(error().get().toString()))
}

fun <F : Any, S : Any> DataResult<MojangPair<F, S>>.getFirstOrThrow(): F {
    return if (result().isPresent) result().get().first
    else throw IllegalArgumentException(error().get().toString())
}

fun <F : Any, S : Any> DataResult<MojangPair<Holder<F>, S>>.getFirstValueOrThrow(message: String): F {
    return if (result().isPresent) result().get().first.value()
    else throw IllegalStateException(message, IllegalArgumentException(error().get().toString()))
}

fun <F : Any, S : Any> DataResult<MojangPair<Holder<F>, S>>.getFirstValueOrThrow(): F {
    return if (result().isPresent) result().get().first.value()
    else throw IllegalArgumentException(error().get().toString())
}

fun <R : Any> Result<R>.asDataResult(): DataResult<R> {
    return if (isSuccess) DataResult.success(getOrThrow())
    else DataResult.error { toString() }
}

fun <R : Any> R?.asDataResult(error: String): DataResult<R> =
    if (this != null) DataResult.success(this) else DataResult.error { error }

fun <T : NovaRegistryElement<T>> NovaRegistry<T>.byNameCodec(): Codec<T> {
    return Identifier.CODEC.flatXmap(
        { runCatching { getValueOrThrow(it.toKey()) }.asDataResult() },
        { runCatching { it.key.toIdentifier() }.asDataResult() }
    )
}

class IdentifierOrTagKey<T : Any> internal constructor(internal val either: Either<Identifier, TagKey<T>>) {
    
    val location: Identifier
        get() = either.left().get()
    
    val tag: TagKey<T>
        get() = either.right().get()
    
    val isElement: Boolean
        get() = either.left().isPresent
    
    val isTag: Boolean
        get() = either.right().isPresent
    
    
    override fun toString(): String {
        return either.map({ it.toString() }, { it.location.toString() })
    }
    
    companion object {
        
        fun <T : Any> ofTag(tag: TagKey<T>): IdentifierOrTagKey<T> {
            return IdentifierOrTagKey(Either.right(tag))
        }
        
        fun <T : Any> ofLocation(location: Identifier): IdentifierOrTagKey<T> {
            return IdentifierOrTagKey(Either.left(location))
        }
        
        @JvmStatic
        fun <T : Any, R : Registry<T>> codec(registry: ResourceKey<R>): Codec<IdentifierOrTagKey<T>> {
            val tagKeyCodec = TagKey.hashedCodec(registry)
            return Codec.either(Identifier.CODEC, tagKeyCodec).xmap(
                { either -> IdentifierOrTagKey(either) },
                { tagKeyOrElementLocation -> tagKeyOrElementLocation.either }
            )
        }
        
    }
    
}