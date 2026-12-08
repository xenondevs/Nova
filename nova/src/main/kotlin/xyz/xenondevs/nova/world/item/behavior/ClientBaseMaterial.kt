package xyz.xenondevs.nova.world.item.behavior

import io.papermc.paper.registry.TypedKey
import net.kyori.adventure.key.Key
import org.bukkit.Registry
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType

/**
 * Client-side carrier item type of a Nova item.
 *
 * Server-side every Nova item is a shulker shell (`PacketItems`
 * infrastructure), and without this behavior the client sees one too: Nova's
 * default client item type is `SHULKER_SHELL` unless a behavior demands
 * otherwise. The custom model still renders on top when the pack is applied,
 * but without the pack -- or anywhere the model cannot resolve -- the item is
 * a shulker shell instead of the block it stands for, and server and client
 * never show the same thing.
 *
 * With this behavior the client receives the configured base [ItemType] (the
 * family's vanilla host for block items) carrying the same components,
 * including the `item_model` override. Pack applied, the item looks exactly
 * like the custom block; pack missing, it falls back to the genuine base
 * block instead of a shulker shell. Either way server and client are 1:1
 * interchangeable by construction: one type, chosen here, on both ends
 * of the packet pipeline.
 *
 * The item type is freely swappable per item -- that is the whole point. Pick
 * whatever the item should degrade to, and both sides follow.
 */
class ClientBaseMaterial private constructor(private val itemKey: Key) : ItemBehavior {

    constructor(itemKey: TypedKey<ItemType>) : this(itemKey.key())

    constructor(itemType: ItemType) : this(itemType.key)

    private val resolvedItemType: ItemType by lazy {
        Registry.ITEM.get(itemKey) ?: error("Unknown base item type: ${itemKey.asString()}")
    }

    override fun modifyClientSideItemType(player: Player?, server: ItemStack, client: ItemType): ItemType =
        resolvedItemType
}
