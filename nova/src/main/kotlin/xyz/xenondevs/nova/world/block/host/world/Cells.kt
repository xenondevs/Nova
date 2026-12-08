package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Registry
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockType
import org.bukkit.block.data.Bisected
import org.bukkit.block.data.Waterlogged
import org.bukkit.block.data.type.Bed
import org.bukkit.inventory.ItemStack
import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.world.block.blockType
import java.util.UUID

/**
 * Operations on custom cells shared by every listener.
 *
 * The one rule of this object: a custom block leaves the world through [destroy] or
 * by a vanilla break that the listeners turn into a [destroy]. Nothing ever lets the
 * vanilla loot of the *host* reach the ground, because the host is only a carrier.
 */
internal object Cells {

    /** The other cell of a two-cell block, read from the host's live state. */
    fun partnerOf(block: Block, shape: BlockShape): Block? {
        val data = block.blockData
        return when (shape.partner) {
            BlockShape.Partner.NONE -> null
            BlockShape.Partner.VERTICAL -> (data as? Bisected)?.let {
                if (it.half == Bisected.Half.BOTTOM) block.getRelative(BlockFace.UP) else block.getRelative(BlockFace.DOWN)
            }
            BlockShape.Partner.BED -> (data as? Bed)?.let {
                if (it.part == Bed.Part.FOOT) block.getRelative(it.facing) else block.getRelative(it.facing.oppositeFace)
            }
        }?.takeIf { it.blockType == block.blockType }
    }

    /** Items a destroyed custom block gives back. */
    fun dropsOf(block: Block, silkTouch: Boolean = false): List<ItemStack> {
        val entry = BlockStore[block] ?: return emptyList()
        val spec = entry.spec
        if (silkTouch && spec.silkTouchDropsSelf) return listOf(spec.createItemStack())
        if (spec.drops != null) return spec.drops.invoke(entry.age).map { it.clone() }
        // a flower pot that holds a plant gives the plant back too, exactly like vanilla
        val btKey = block.blockType.key
        if (spec.shape == BlockShape.FLOWER_POT && btKey.value().startsWith("potted_")) {
            val plant = Registry.ITEM.get(Key.key(btKey.namespace(), btKey.value().removePrefix("potted_")))
            val extra = plant?.let { listOf(it.createItemStack()) } ?: emptyList()
            return listOf(spec.createItemStack()) + extra
        }
        return listOf(spec.createItemStack())
    }

    /**
     * Removes a custom block, with its partner cell, without physics (nothing next to it is
     * told it vanished mid-removal) and drops its items if [drop].
     * A container's items are wiped with it when nothing drops, unless [keepContents]: an explosion always spills a
     * chest's items, whatever the roll for the block's own drop said. Returns false if [block] holds no custom block.
     */
    fun destroy(block: Block, drop: Boolean, keepContents: Boolean = false): Boolean {
        val entry = BlockStore[block] ?: return false
        val cells = ArrayList<Block>(2)
        cells += block
        Cells.partnerOf(block, entry.spec.shape)?.takeIf { BlockStore[it]?.spec === entry.spec }?.let { cells += it }

        val items = if (drop) dropsOf(block) else emptyList()
        // a waterlogged host leaves its water behind, exactly like a vanilla break
        val leftovers = cells.map { cell ->
            if ((cell.blockData as? Waterlogged)?.isWaterlogged == true) BlockType.WATER else BlockType.AIR
        }
        val particles = xyz.xenondevs.nova.world.block.host.particle.BlockParticles.stackOf(block)
        for (cell in cells) {
            BlockStore.remove(cell)
            DisplayManager.release(cell)
        }
        // both halves of a two-cell block go out together, each with its own burst
        for (cell in cells) {
            val stack = if (cell === block) particles else xyz.xenondevs.nova.world.block.host.particle.BlockParticles.stackOf(cell)
            stack?.let { xyz.xenondevs.nova.world.block.host.particle.BlockParticles.breakBurst(cell, it, null) }
        }
        // `blockInventory`: one cell's own items (the `inventory` of a placed chest is the whole double chest)
        if (!drop && !keepContents) cells.forEach { (it.getState(false) as? org.bukkit.block.Container)?.let { c -> (c as? org.bukkit.block.Chest)?.blockInventory ?: c.inventory }?.clear() }
        cells.forEachIndexed { i, cell -> cell.setBlockData(leftovers[i].createBlockData(), false) }
        val at = block.location.add(0.5, 0.5, 0.5)
        items.forEach { block.world.dropItemNaturally(at, it) }
        herald(cells)
        for (cell in cells) Refresh.around(cell)
        return true
    }

    /**
     * Tells the neighbours of freshly emptied cells that something vanished. A physics-free
     * `setBlockData` keeps vanilla from reacting while the cells are cleared one by one; this
     * then announces the change once (a stone placeholder and back is the one change vanilla
     * always propagates), so fluids flow in and supported blocks fall.
     */
    private fun herald(cells: List<Block>) {
        val emptied = cells.filter { it.isEmpty }
        for (cell in emptied) cell.setBlockData(BlockType.STONE.createBlockData(), false)
        for (cell in emptied) cell.setBlockData(BlockType.AIR.createBlockData(), true)
    }

    fun center(block: Block): Location = block.location.add(0.5, 0.5, 0.5)

    fun block(world: UUID, packed: Long): Block? {
        val w = Bukkit.getWorld(world) ?: return null
        val x = (packed shr 38).toInt()
        val z = ((packed shr 12) and 0x3FFFFFF).toInt().let { if (it >= (1 shl 25)) it - (1 shl 26) else it }
        val y = (packed and 0xFFF).toInt().let { if (it >= 2048) it - 4096 else it }
        if (!w.isChunkLoaded(x shr 4, z shr 4)) return null
        return w.getBlockAt(x, y, z)
    }
}
