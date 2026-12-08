package xyz.xenondevs.nova.world.item.behavior

import xyz.xenondevs.nova.world.fluid.FluidType
import xyz.xenondevs.nova.world.fluid.Fluids
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockInteract
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction

/**
 * An item that pours a custom fluid source (`BlockType.WATER` + fluid biome tint) where clicked,
 * playing the vanilla empty-bucket sound and converting the stack into an empty bucket in survival.
 * An empty vanilla bucket scoops the source back into this custom bucket (`Fluids.onBucketFill`).
 */
class FluidBucket(private val type: FluidType) : ItemBehavior {

    override fun useOnBlock(itemStack: ItemStack, block: Block, ctx: Context<BlockInteract>): InteractionResult {
        val player = ctx[BlockInteract.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val craftPlayer = player as? CraftPlayer ?: return InteractionResult.Fail
        val level = craftPlayer.handle.level()

        val target = if (Fluids.mayEnter(block, type)) block
        else block.getRelative(ctx[BlockInteract.CLICKED_BLOCK_FACE] ?: org.bukkit.block.BlockFace.UP)
        if (!Fluids.place(target, type)) return InteractionResult.Fail

        craftPlayer.swingMainHand()
        level.playSound(null, target.x + 0.5, target.y + 0.5, target.z + 0.5, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f)

        return if (player.gameMode == GameMode.CREATIVE) InteractionResult.Success()
        else InteractionResult.Success(action = ItemAction.ConvertStack(ItemType.BUCKET.createItemStack()))
    }
}
