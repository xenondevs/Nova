package xyz.xenondevs.nova.world.item.behavior

import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.world.item.novaItem
import xyz.xenondevs.nova.world.vehicle.pickItem
import xyz.xenondevs.nova.world.vehicle.vessel.Vessels
import org.bukkit.entity.Boat
import org.bukkit.event.HandlerList
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.vehicle.VehicleDestroyEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * Gives a boat that was placed from a custom item that item back.
 *
 * A boat spawned by [BoatItem] is a vanilla boat of its host type, and vanilla drops the host type's own
 * item when it breaks (a pale oak boat, not the maple boat the player placed). [BoatItem] therefore records the
 * placing stack in the boat; when the boat is destroyed that stack is dropped instead. A creative player
 * breaking it drops nothing, as in vanilla.
 */
object BoatDrops : Listener {

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    private fun init() {
        registerEvents()
    }

    @DisableFun
    private fun disable() {
        HandlerList.unregisterAll(this)
    }

    private val KEY = NamespacedKey("nova", "boat_item")

    /** Called by [BoatItem] with the stack that placed the boat. */
    fun remember(boat: org.bukkit.entity.Entity, stack: ItemStack) {
        boat.persistentDataContainer.set(KEY, PersistentDataType.BYTE_ARRAY, stack.asOne().serializeAsBytes())
    }

    /** The stack that placed [boat], if a [BoatItem] did. */
    fun storedItem(boat: org.bukkit.entity.Entity): ItemStack? {
        val bytes = boat.persistentDataContainer.get(KEY, PersistentDataType.BYTE_ARRAY) ?: return null
        return runCatching { ItemStack.deserializeBytes(bytes) }.getOrNull()
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun destroyed(event: VehicleDestroyEvent) {
        val boat = event.vehicle
        val bytes = boat.persistentDataContainer.get(KEY, PersistentDataType.BYTE_ARRAY) ?: return
        val stack = runCatching { ItemStack.deserializeBytes(bytes) }.getOrNull() ?: return
        // vanilla would remove the boat and drop its own item; we do the same with the custom one
        event.isCancelled = true
        val attacker = event.attacker
        val creative = attacker is Player && attacker.gameMode == GameMode.CREATIVE
        val at = boat.location
        // a chest boat keeps its contents in the boat; vanilla spills them when it breaks, and so do we
        val contents = (boat as? org.bukkit.inventory.InventoryHolder)?.inventory?.contents?.filterNotNull().orEmpty()
        if (boat is org.bukkit.inventory.InventoryHolder) boat.inventory.clear()
        boat.remove()
        // AbstractBoat.destroy: the item only with the entityDrops game rule, and a chest's contents
        // (ContainerEntity.chestVehicleDestroyed) the same way
        val drops = (at.world as org.bukkit.craftbukkit.CraftWorld).handle.gameRules.get(net.minecraft.world.level.gamerules.GameRules.ENTITY_DROPS)
        if (!drops) return
        if (!creative) at.world.dropItemNaturally(at, stack)
        for (item in contents) at.world.dropItemNaturally(at, item)
    }

    /** Ensures custom chest boats and rafts show their localized/configured container title instead of the host's default name. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun inventoryOpen(event: InventoryOpenEvent) {
        val boat = event.inventory.holder as? Boat ?: return
        if (boat.customName() != null) return
        val type = Vessels.typeOf(boat)
        val title = type?.chestTitle ?: run {
            val stored = storedItem(boat)
            when {
                stored != null -> stored.getData(DataComponentTypes.CUSTOM_NAME)
                    ?: stored.novaItem?.let { Component.translatable("item.${it.key.namespace()}.${it.key.value()}") }
                type != null -> Component.translatable("item.${type.id.namespace()}.${type.id.value()}_chest_boat")
                else -> null
            }
        }
        if (title != null) event.titleOverride(title)
    }

    /**
     * Picking a custom boat (middle click) gives the custom item, like vanilla's `AbstractBoat.getPickResult` gives
     * the boat's own item: the server's answer, `ServerGamePacketListenerImpl.tryPickItem`, with the stack swapped.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun picked(event: io.papermc.paper.event.player.PlayerPickEntityEvent) {
        val bytes = event.entity.persistentDataContainer.get(KEY, PersistentDataType.BYTE_ARRAY) ?: return
        val stack = runCatching { ItemStack.deserializeBytes(bytes) }.getOrNull() ?: return
        event.isCancelled = true
        pickItem(event.player, stack, event.targetSlot)
    }
}
