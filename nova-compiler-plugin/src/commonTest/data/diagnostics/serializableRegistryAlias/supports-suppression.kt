import kotlinx.serialization.Serializable
import org.bukkit.Sound
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.RegistryEntry

@Serializable
class LocalSuppression(
    @Suppress("NOVA_SERIALIZABLE_REGISTRY_ALIAS")
    val entry: RegistryEntry.Paper<ItemType>,
)

@Suppress("NOVA_SERIALIZABLE_REGISTRY_ALIAS")
@Serializable
class ClassSuppression(
    val sound: RegistryElementHolder.Paper<Sound>,
)
