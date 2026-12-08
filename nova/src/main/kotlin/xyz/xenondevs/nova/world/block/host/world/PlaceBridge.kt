package xyz.xenondevs.nova.world.block.host.world

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import org.bukkit.GameMode
import org.bukkit.block.BlockFace
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemType

/**
 * Asks the game itself to place a block.
 *
 * The click is replayed as a vanilla `ItemStack.useOn` with a detached stack of the
 * shape's host item. Everything vanilla does for that item happens natively and exactly:
 * the placed state (facing, half, hinge, shape, waterlogging), both halves of a door or
 * bed, "can this be placed here" and entity collision checks, protection plugins' events,
 * sound and statistics. The engine adds nothing to placement; it only records *which*
 * custom block the new host is (see [PlacementListener]).
 *
 * Only the consumed count is applied back to the real carrier item in the player's hand.
 */
internal object PlaceBridge {

    /** @return whether the game consumed the action (something was placed or changed) */
    fun place(event: PlayerInteractEvent, host: ItemType): Boolean {
        val player = event.player
        val hand = event.hand ?: return false
        val original = player.inventory.getItem(hand)
        if (original.isEmpty || !original.isSimilar(event.item)) return false
        val clicked = event.clickedBlock ?: return false
        val point = event.interactionPoint ?: return false // never guess a missing hit position

        val nmsStack = CraftItemStack.asNMSCopy(host.createItemStack(original.amount))
        val hit = BlockHitResult(
            Vec3(point.x, point.y, point.z),
            direction(event.blockFace),
            BlockPos(clicked.x, clicked.y, clicked.z),
            false
        )
        val context = UseOnContext(
            (clicked.world as CraftWorld).handle,
            (player as CraftPlayer).handle,
            if (hand == EquipmentSlot.HAND) InteractionHand.MAIN_HAND else InteractionHand.OFF_HAND,
            nmsStack,
            hit
        )

        val before = original.amount
        val result = nmsStack.useOn(context)
        val consumed = (before - nmsStack.count).coerceAtLeast(0)
        if (consumed > 0 && player.gameMode != GameMode.CREATIVE) {
            val current = player.inventory.getItem(hand)
            if (current.isSimilar(original) && current.amount == before) {
                current.amount = (before - consumed).coerceAtLeast(0)
                player.inventory.setItem(hand, current)
            }
        }
        return result.consumesAction()
    }

    private fun direction(face: BlockFace): Direction = when (face) {
        BlockFace.UP -> Direction.UP
        BlockFace.DOWN -> Direction.DOWN
        BlockFace.NORTH -> Direction.NORTH
        BlockFace.SOUTH -> Direction.SOUTH
        BlockFace.EAST -> Direction.EAST
        BlockFace.WEST -> Direction.WEST
        else -> Direction.UP
    }
}
