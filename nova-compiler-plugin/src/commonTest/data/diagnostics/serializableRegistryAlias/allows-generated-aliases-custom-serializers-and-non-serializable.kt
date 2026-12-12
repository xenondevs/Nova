import io.papermc.paper.registry.TypedKey
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.bukkit.Sound
import org.bukkit.block.BlockType
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.registry.alias.BlockTypeEntrySet
import xyz.xenondevs.nova.registry.alias.ItemTypeEntry
import xyz.xenondevs.nova.registry.alias.SoundHolder

object CustomEntrySerializer : KSerializer<RegistryEntry.Paper<ItemType>> {
    override val descriptor = PrimitiveSerialDescriptor("Custom", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: RegistryEntry.Paper<ItemType>) = Unit
    override fun deserialize(decoder: Decoder): RegistryEntry.Paper<ItemType> = error("")
}

object CustomListSerializer : KSerializer<List<RegistryEntry.Paper<ItemType>>> {
    override val descriptor = PrimitiveSerialDescriptor("CustomList", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: List<RegistryEntry.Paper<ItemType>>) = Unit
    override fun deserialize(decoder: Decoder): List<RegistryEntry.Paper<ItemType>> = error("")
}

object CustomConfigSerializer : KSerializer<CustomSerializedClass> {
    override val descriptor = PrimitiveSerialDescriptor("CustomConfig", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: CustomSerializedClass) = Unit
    override fun deserialize(decoder: Decoder): CustomSerializedClass = error("")
}

@Serializable
class ValidConfig(
    val entry: ItemTypeEntry,
    val sound: SoundHolder?,
    val blocks: List<BlockTypeEntrySet>,
    @Serializable(with = CustomEntrySerializer::class)
    val customProp: RegistryEntry.Paper<ItemType>,
    val customType: @Serializable(with = CustomEntrySerializer::class) RegistryEntry.Paper<ItemType>,
    @Serializable(with = CustomListSerializer::class)
    val customListProp: List<RegistryEntry.Paper<ItemType>>,
    val customListType: @Serializable(with = CustomListSerializer::class) List<RegistryEntry.Paper<ItemType>>,
    @Transient
    val transientEntry: RegistryEntry.Paper<ItemType>? = null,
) {
    val computed: RegistryElementHolder.Paper<Sound>?
        get() = null
    val delegated: TypedKey<BlockType>? by lazy { null }
}

@Serializable(with = CustomConfigSerializer::class)
class CustomSerializedClass(
    val entry: RegistryEntry.Paper<ItemType>,
)

class NotSerializable(
    val entry: RegistryEntry.Paper<ItemType>,
    val sound: RegistryElementHolder.Paper<Sound>,
)
