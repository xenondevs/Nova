package xyz.xenondevs.nova.world.block.behavior

import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockBreak
import xyz.xenondevs.nova.world.block.NovaBlockState
import xyz.xenondevs.nova.world.block.tileentity.TileEntity

/**
 * Delegates block drops and experience to [TileEntity.getBlockDrops] and [TileEntity.getExp].
 * Storage drops are handled separately via [TileEntity.getStorageDrops].
 * Should only be used for tile-entity blocks.
 *
 * @see BlockDrops
 */
object TileEntityDrops : BlockBehavior {
    
    override fun getDrops(block: Block, state: NovaBlockState, ctx: Context<BlockBreak>): List<ItemStack> {
        return ctx[BlockBreak.TILE_ENTITY_NOVA]?.getBlockDrops(ctx) ?: emptyList()
    }
    
    override fun getExp(block: Block, state: NovaBlockState, ctx: Context<BlockBreak>): Int {
        return ctx[BlockBreak.TILE_ENTITY_NOVA]?.getExp(ctx) ?: 0
    }
    
}
