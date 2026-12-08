package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import xyz.xenondevs.nova.world.block.host.world.Cells
import xyz.xenondevs.nova.world.block.host.world.CropTicker
import xyz.xenondevs.nova.world.block.host.world.GravityListener
import xyz.xenondevs.nova.world.block.host.world.Refresh
import net.kyori.adventure.key.Key
import org.bukkit.block.Block
import xyz.xenondevs.nova.world.block.blockType

/**
 * Runtime queries and edits of custom blocks.
 *
 * Main thread only.
 */
object CustomBlocks {

    /** Every registered block, host-backed and Nova-backed ([BlockShape.isNovaBlock]). */
    @JvmStatic
    fun all(): Collection<BlockSpec> = BlockRegistry.all() + BlockRegistry.allNova()

    /** The registered block with this id, or `null`. */
    @JvmStatic
    fun spec(id: Key): BlockSpec? = BlockRegistry[id] ?: BlockRegistry.nova(id)

    /** The custom block at [block], or `null` for air, plain vanilla blocks and unowned hosts. */
    @JvmStatic
    fun at(block: Block): BlockSpec? = BlockStore[block]?.spec ?: xyz.xenondevs.nova.world.block.host.nova.NovaCubes.specOf(block.blockData)

    /** Growth age of the crop at [block] (0 for everything else). */
    @JvmStatic
    fun ageAt(block: Block): Int = BlockStore[block]?.age ?: 0

    /** Number of ages of a crop spec, found in the pack build. */
    @JvmStatic
    fun stagesOf(spec: BlockSpec): Int = CropTicker.stagesOf(spec)

    /**
     * Places [spec] at [block] by letting the game place the host: the host state is [hostState]
     * (a vanilla block data string for one of [BlockShape.placed], e.g. `minecraft:warped_stairs[facing=east]`)
     * and the engine records the identity.
     *
     * For worldgen and commands; players place through their item.
     */
    @JvmStatic
    fun place(block: Block, spec: BlockSpec, hostState: org.bukkit.block.data.BlockData, age: Int = 0, physics: Boolean = false) {
        if (spec.isNovaBlock) {
            place(block, spec, physics)
            return
        }
        require(hostState.blockType in spec.hostPlaced) { "${hostState.blockType} is not a host of ${spec.id.asString()}" }
        block.setBlockData(hostState, physics)
        BlockStore.put(block, BlockStore.Entry(spec, age.coerceAtLeast(0)))
        // two-cell blocks (doors, tall plants, beds): the other half is placed with its own state
        val other = otherHalf(block, hostState, spec.shape)
        if (other != null) {
            other.first.setBlockData(other.second, physics)
            BlockStore.put(other.first, BlockStore.Entry(spec, 0))
            Refresh.around(other.first)
        }
        Refresh.around(block)
        Refresh.now(block)
        other?.let { Refresh.now(it.first) }
        GravityListener.check(block)
    }

    /**
     * Places a [Nova-backed cube][BlockShape.isNovaBlock] in its default state (a pillar standing upright, a facing
     * block facing north). For any other block use the overload with a host state.
     */
    @JvmStatic
    @JvmOverloads
    fun place(block: Block, spec: BlockSpec, physics: Boolean = false) {
        require(spec.isNovaBlock) { "${spec.id.asString()} is a ${spec.shape} block: place it with a host state" }
        val state = requireNotNull(xyz.xenondevs.nova.world.block.host.nova.NovaCubes.stateOf(spec)) { "${spec.id.asString()} has no Nova block yet" }
        block.setBlockData(state, physics)
    }

    private fun otherHalf(block: Block, data: org.bukkit.block.data.BlockData, shape: BlockShape): Pair<Block, org.bukkit.block.data.BlockData>? =
        when (shape.partner) {
            BlockShape.Partner.NONE -> null
            BlockShape.Partner.VERTICAL -> (data as? org.bukkit.block.data.Bisected)?.let { half ->
                val copy = data.clone() as org.bukkit.block.data.Bisected
                val lower = half.half == org.bukkit.block.data.Bisected.Half.BOTTOM
                copy.half = if (lower) org.bukkit.block.data.Bisected.Half.TOP else org.bukkit.block.data.Bisected.Half.BOTTOM
                block.getRelative(if (lower) org.bukkit.block.BlockFace.UP else org.bukkit.block.BlockFace.DOWN) to copy
            }
            BlockShape.Partner.BED -> (data as? org.bukkit.block.data.type.Bed)?.let { bed ->
                val copy = data.clone() as org.bukkit.block.data.type.Bed
                val foot = bed.part == org.bukkit.block.data.type.Bed.Part.FOOT
                copy.part = if (foot) org.bukkit.block.data.type.Bed.Part.HEAD else org.bukkit.block.data.type.Bed.Part.FOOT
                block.getRelative(if (foot) bed.facing else bed.facing.oppositeFace) to copy
            }
        }

    /**
     * Removes the custom block at [block] and its partner cell, dropping its items when [drop].
     * Returns false when there is no custom block at [block].
     */
    @JvmStatic
    @JvmOverloads
    fun remove(block: Block, drop: Boolean = false): Boolean {
        if (xyz.xenondevs.nova.world.block.host.nova.NovaCubes.specOf(block.blockData) != null) {
            // a Nova block is broken by Nova: its own drops, break effects and updates
            val ctx = xyz.xenondevs.nova.context.Context.intention(xyz.xenondevs.nova.context.intention.BlockBreak)
                .param(xyz.xenondevs.nova.context.intention.BlockBreak.BLOCK, block)
                .param(xyz.xenondevs.nova.context.intention.BlockBreak.BLOCK_DROPS, drop)
                .build()
            val at = Cells.center(block)
            xyz.xenondevs.nova.util.BlockUtils.breakBlock(ctx).forEach { block.world.dropItemNaturally(at, it) }
            return true
        }
        return Cells.destroy(block, drop)
    }

    /**
     * Redraws [block] from its live state. Needed only when something outside the engine
     * (a world edit, a custom generator) changed the world there.
     */
    @JvmStatic
    fun refresh(block: Block) = Refresh.now(block)

    /** Sets the growth age of a crop and redraws it. */
    @JvmStatic
    fun setAge(block: Block, age: Int): Boolean {
        val entry = BlockStore[block] ?: return false
        if (entry.spec.crop == null) return false
        BlockStore.put(block, BlockStore.Entry(entry.spec, age.coerceIn(0, CropTicker.stagesOf(entry.spec) - 1)))
        Refresh.now(block)
        return true
    }

    /** Number of display groups currently alive; for diagnostics. */
    @JvmStatic
    fun displayCount(): Int = DisplayManager.groupCount()

    /** Number of custom cells in loaded chunks; for diagnostics. */
    @JvmStatic
    fun cellCount(): Int = BlockStore.count()
}
