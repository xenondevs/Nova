package xyz.xenondevs.nova.world.item.behavior

import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.world.item.novaItem
import xyz.xenondevs.nova.world.vehicle.cart.Carts
import xyz.xenondevs.nova.world.vehicle.pickItem
import org.bukkit.event.HandlerList
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.vehicle.VehicleDestroyEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * Gives a minecart that was placed from a custom item that item back.
 *
 * A cart spawned by [MinecartItem] is a vanilla minecart, and vanilla drops its own minecart item when it breaks.
 * [MinecartItem] therefore records the placing stack in the cart; when the cart is destroyed that stack is dropped
 * instead, a creative player breaking it drops nothing, as in vanilla. Middle click gives the custom item too.
 */
object MinecartDrops : Listener {

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    private fun init() {
        registerEvents()
    }

    @DisableFun
    private fun disable() {
        HandlerList.unregisterAll(this)
    }

    private val KEY = NamespacedKey("nova", "minecart_item")

    internal fun registerItem(@Suppress("UNUSED_PARAMETER") id: net.kyori.adventure.key.Key) {
        // the cart carries its own item; nothing to index by id
    }

    /** Called by [MinecartItem] with the stack that placed the cart. */
    fun remember(cart: Entity, stack: ItemStack) {
        cart.persistentDataContainer.set(KEY, PersistentDataType.BYTE_ARRAY, stack.asOne().serializeAsBytes())
    }

    /** The stack that placed [cart], if a [MinecartItem] did. */
    fun storedItem(cart: Entity): ItemStack? {
        val bytes = cart.persistentDataContainer.get(KEY, PersistentDataType.BYTE_ARRAY) ?: return null
        return runCatching { ItemStack.deserializeBytes(bytes) }.getOrNull()
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun destroyed(event: VehicleDestroyEvent) {
        val cart = event.vehicle
        val stack = storedItem(cart) ?: return
        // vanilla would remove the cart and drop its own item; we do the same with the custom one
        event.isCancelled = true
        val attacker = event.attacker
        val creative = attacker is Player && attacker.gameMode == GameMode.CREATIVE
        val at = cart.location
        cart.remove()
        // AbstractMinecart.destroy: the item only with the entityDrops game rule
        val drops = (at.world as org.bukkit.craftbukkit.CraftWorld).handle.gameRules.get(net.minecraft.world.level.gamerules.GameRules.ENTITY_DROPS)
        if (drops && !creative) at.world.dropItemNaturally(at, stack)
    }

    /** Ensures custom storage minecarts show their configured or localized container title. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun inventoryOpen(event: InventoryOpenEvent) {
        val cart = event.inventory.holder as? org.bukkit.entity.minecart.StorageMinecart ?: return
        if (cart.customName() != null) return
        val title = Carts.typeOf(cart)?.chestTitle ?: run {
            val stored = storedItem(cart) ?: return
            stored.getData(DataComponentTypes.CUSTOM_NAME)
                ?: stored.novaItem?.let { Component.translatable("item.${it.key.namespace()}.${it.key.value()}") }
        }
        if (title != null) event.titleOverride(title)
    }

    /** Picking a custom minecart (middle click) gives the custom item, like `AbstractMinecart.getPickResult` gives its own. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun picked(event: io.papermc.paper.event.player.PlayerPickEntityEvent) {
        val stack = storedItem(event.entity) ?: return
        event.isCancelled = true
        pickItem(event.player, stack, event.targetSlot)
    }
}
