package xyz.xenondevs.nova.world.item.behavior

import xyz.xenondevs.nova.world.vehicle.cart.MinecartType
import xyz.xenondevs.nova.world.vehicle.cart.Carts
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart
import net.minecraft.world.level.gameevent.GameEvent
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockInteract
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction
import xyz.xenondevs.nova.world.item.behavior.ItemBehavior

/**
 * An item that puts a minecart on a rail, as vanilla's `MinecartItem` does: the click must land on a rail, a sloped
 * one lifts the cart by half a block, and the real minecart is made by the game itself
 * (`AbstractMinecart.createMinecart`).
 *
 * The cart remembers the item that placed it ([MinecartDrops]): breaking it gives that item back, middle click picks it.
 *
 * @property type the custom minecart type this item places, or null for a plain vanilla minecart
 */
class MinecartItem @JvmOverloads constructor(val type: MinecartType? = null) : ItemBehavior {

    /** Called by the registry with the id of the item this behaviour belongs to. */
    internal fun registerItem(id: net.kyori.adventure.key.Key) {
        MinecartDrops.registerItem(id)
    }

    override fun useOnBlock(itemStack: ItemStack, block: Block, ctx: Context<BlockInteract>): InteractionResult {
        val player = ctx[BlockInteract.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val craftPlayer = player as? CraftPlayer ?: return InteractionResult.Fail
        val rail = block.blockData as? Rail ?: return InteractionResult.Pass

        // MinecartItem.useOn: a sloped rail lifts the cart by half a block
        val slope = when (rail.shape) {
            Rail.Shape.ASCENDING_EAST, Rail.Shape.ASCENDING_WEST,
            Rail.Shape.ASCENDING_NORTH, Rail.Shape.ASCENDING_SOUTH -> 0.5
            else -> 0.0
        }
        val level = (block.world as CraftWorld).handle
        val cart = AbstractMinecart.createMinecart(
            level, block.x + 0.5, block.y + 0.0625 + slope, block.z + 0.5, EntityTypes.MINECART,
            EntitySpawnReason.SPAWN_ITEM_USE, CraftItemStack.asNMSCopy(itemStack), craftPlayer.handle
        ) ?: return InteractionResult.Fail

        // the cart remembers which item placed it ([MinecartDrops]) and, for a custom type, what it is drawn as ([Carts])
        MinecartDrops.remember(cart.bukkitEntity, itemStack)
        type?.let { t ->
            Carts.mark(cart.bukkitEntity, t)
            val bukkitCart = cart.bukkitEntity as? org.bukkit.entity.Minecart
            if (bukkitCart != null) {
                t.maxSpeed?.let { bukkitCart.maxSpeed = it }
                t.slowWhenEmpty?.let { bukkitCart.isSlowWhenEmpty = it }
            }
        }
        level.addFreshEntity(cart)
        level.gameEvent(craftPlayer.handle, GameEvent.ENTITY_PLACE, net.minecraft.world.phys.Vec3.atCenterOf(net.minecraft.core.BlockPos(block.x, block.y, block.z)))
        craftPlayer.swingMainHand()

        return if (player.gameMode == GameMode.CREATIVE) InteractionResult.Success()
        else InteractionResult.Success(action = ItemAction.Consume())
    }
}
