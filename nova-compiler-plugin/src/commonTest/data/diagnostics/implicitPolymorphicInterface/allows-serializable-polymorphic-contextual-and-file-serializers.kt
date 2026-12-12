@file:UseSerializers(FileKeySerializer::class)
@file:UseContextualSerialization(ContextualInterface::class)

import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Polymorphic
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.UseContextualSerialization
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import net.kyori.adventure.key.Key
import org.bukkit.Sound

interface PlainInterface
interface ContextualInterface

@Polymorphic
interface ExplicitPolymorphicInterface

@Serializable
sealed interface SealedInterface {
    @Serializable
    data class Impl(val x: Int) : SealedInterface
}

object PlainInterfaceSerializer : KSerializer<PlainInterface> {
    override val descriptor = PrimitiveSerialDescriptor("Plain", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: PlainInterface) = Unit
    override fun deserialize(decoder: Decoder): PlainInterface = error("")
}

object FileKeySerializer : KSerializer<Key> {
    override val descriptor = PrimitiveSerialDescriptor("Key", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Key) = Unit
    override fun deserialize(decoder: Decoder): Key = error("")
}

object PhantomWrapperSerializer : KSerializer<PhantomWrapper<*>> {
    override val descriptor = PrimitiveSerialDescriptor("Phantom", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: PhantomWrapper<*>) = Unit
    override fun deserialize(decoder: Decoder): PhantomWrapper<*> = error("")
}

@Serializable(with = PhantomWrapperSerializer::class)
class PhantomWrapper<T>

@Serializable(with = PlainInterfaceSerializer::class)
interface SelfSerializableInterface

@Serializable
class GoodConfig(
    val sealed: SealedInterface,
    val selfSerializable: SelfSerializableInterface,
    val explicitPolyDecl: ExplicitPolymorphicInterface,
    @Polymorphic
    val explicitPolyProp: PlainInterface,
    val explicitPolyType: List<@Polymorphic PlainInterface>,
    @Contextual
    val contextualProp: Sound,
    val contextualType: List<@Contextual Sound>,
    @Serializable(with = PlainInterfaceSerializer::class)
    val customProp: PlainInterface,
    val customType: @Serializable(with = PlainInterfaceSerializer::class) PlainInterface,
    val fileSerializer: Key,
    val fileContextual: ContextualInterface,
    val collections: Map<String, Set<List<Int>>>,
    val phantomWrapper: PhantomWrapper<PlainInterface>,
    @Transient
    val transientProp: PlainInterface? = null,
) {
    val computed: PlainInterface?
        get() = null
}

class NotSerializable(
    val plain: PlainInterface,
    val sound: Sound,
)
