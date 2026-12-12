import io.papermc.paper.registry.TypedKey
import io.papermc.paper.registry.set.RegistryKeySet
import io.papermc.paper.registry.tag.TagKey
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import org.bukkit.Sound
import org.bukkit.block.BlockType
import org.bukkit.entity.Cat
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.registry.RegistryEntrySet
import xyz.xenondevs.nova.serialization.kotlinx.ItemTypeEntrySerializer
import xyz.xenondevs.nova.serialization.kotlinx.SoundHolderSerializer

@Serializable
class Config(
    val entry: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryEntry.Paper<ItemType><!>,
    val holder: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryElementHolder.Paper<Sound>?<!>,
    val entrySet: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryEntrySet.Paper<BlockType><!>,
    val keySet: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryKeySet<ItemType><!>,
    val tagKey: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>TagKey<BlockType><!>,
    val typedKey: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>TypedKey<Cat.Type><!>,
    val contextualSound: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>@Contextual RegistryElementHolder.Paper<Sound><!>,
    @Serializable(with = ItemTypeEntrySerializer::class)
    val explicitPropSerializer: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryEntry.Paper<ItemType><!>,
    val explicitTypeSerializer: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>@Serializable(with = SoundHolderSerializer::class) RegistryElementHolder.Paper<Sound><!>,
    val nestedList: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>List<@Contextual RegistryEntry.Paper<ItemType>><!>,
    val nestedMap: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS, NOVA_SERIALIZABLE_REGISTRY_ALIAS!>Map<TypedKey<ItemType>, RegistryEntrySet.Paper<BlockType>><!>,
)
