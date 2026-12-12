import kotlinx.serialization.Serializable
import net.kyori.adventure.key.Key
import org.bukkit.Sound
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.registry.RegistryEntry

interface CustomInterface

@Serializable
class BadConfig(
    val custom: <!NOVA_IMPLICIT_POLYMORPHIC_INTERFACE!>CustomInterface<!>,
    val nullableItem: <!NOVA_IMPLICIT_POLYMORPHIC_INTERFACE!>ItemType?<!>,
    val key: <!NOVA_IMPLICIT_POLYMORPHIC_INTERFACE!>Key<!>,
    val sounds: <!NOVA_IMPLICIT_POLYMORPHIC_INTERFACE!>List<Sound><!>,
    val map: <!NOVA_IMPLICIT_POLYMORPHIC_INTERFACE!>Map<String, CustomInterface><!>,
    // Registry wrappers with generated aliases should only report NOVA_SERIALIZABLE_REGISTRY_ALIAS
    val entry: <!NOVA_SERIALIZABLE_REGISTRY_ALIAS!>RegistryEntry.Paper<ItemType><!>,
)
