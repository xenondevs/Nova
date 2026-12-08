package xyz.xenondevs.nova.world.vehicle

import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket
import net.minecraft.world.entity.player.Inventory
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.util.serverPlayer
import xyz.xenondevs.nova.util.unwrap

/**
 * `ServerGamePacketListenerImpl.tryPickItem` with [stack] as the picked item: selects it when it is in the hotbar, swaps it
 * in from the inventory, or (creative) adds it.
 */
internal fun pickItem(player: Player, stack: ItemStack, targetSlot: Int) {
    val handle = player.serverPlayer
    val nms = CraftItemStack.asNMSCopy(stack)
    val inventory = handle.inventory
    val slot = inventory.findSlotMatchingItem(nms)
    if (slot != -1) {
        if (Inventory.isHotbarSlot(slot))
            inventory.setSelectedSlot(slot)
        else inventory.pickSlot(slot, targetSlot)
    } else if (handle.hasInfiniteMaterials()) {
        inventory.addAndPickItem(nms, targetSlot)
    } else return

    handle.connection.send(ClientboundSetHeldSlotPacket(inventory.selectedSlot))
    handle.inventoryMenu.broadcastChanges()
}
