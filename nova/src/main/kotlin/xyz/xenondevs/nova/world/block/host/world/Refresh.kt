package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER

import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import org.bukkit.block.Block
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.nova.util.runTaskTimer
import java.util.UUID

/**
 * Batches redraws.
 *
 * Most vanilla state changes happen *after* the event that announced them (a physics event
 * fires before the neighbour update runs; a door's `open` flips after the interact event),
 * so a cell is redrawn one tick later from its live state, once, however many events asked.
 * A per-tick budget keeps an explosion or a big paste from spending a whole tick on displays.
 */
internal object Refresh {

    private data class CellKey(val world: UUID, val packed: Long)

    private val pending = LinkedHashSet<CellKey>()
    private var task: BukkitTask? = null
    private const val BUDGET = 512

    fun queue(block: Block) {
        pending += CellKey(block.world.uid, BlockStore.pack(block.x, block.y, block.z))
    }

    /** The cell and its 26 neighbours: connections, stair corners and door halves all live there. */
    fun around(block: Block) {
        for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
            val x = block.x + dx
            val z = block.z + dz
            if (!block.world.isChunkLoaded(x shr 4, z shr 4)) continue
            pending += CellKey(block.world.uid, BlockStore.pack(x, block.y + dy, z))
        }
    }

    /**
     * The cell and the six it touches. Connections (fences, panes, walls, bars, chains), stair corners, door
     * halves, shelf rows and chest sides depend on face neighbours only, so a vanilla block that appears or
     * disappears next to a custom block is enough reason to look at the custom one again.
     */
    fun adjacent(block: Block) {
        val world = block.world
        val key = world.uid
        pending += CellKey(key, BlockStore.pack(block.x, block.y, block.z))
        for (face in FACES) {
            val x = block.x + face.modX
            val z = block.z + face.modZ
            if (!world.isChunkLoaded(x shr 4, z shr 4)) continue
            pending += CellKey(key, BlockStore.pack(x, block.y + face.modY, z))
        }
    }

    private val FACES = arrayOf(
        org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.NORTH,
        org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST
    )

    /** Draws now, for the cases where the state is already final (a placement just finished). */
    fun now(block: Block) {
        pending.remove(CellKey(block.world.uid, BlockStore.pack(block.x, block.y, block.z)))
        DisplayManager.draw(block)
    }

    fun flush() {
        if (pending.isEmpty()) return
        val iterator = pending.iterator()
        var spent = 0
        while (iterator.hasNext() && spent++ < BUDGET) {
            val key = iterator.next()
            iterator.remove()
            val block = Cells.block(key.world, key.packed) ?: continue
            try {
                DisplayManager.draw(block)
            } catch (failure: Exception) {
                LOGGER.warn("redraw of ${block.x},${block.y},${block.z} failed", failure)
            }
        }
    }

    fun start() {
        task = runTaskTimer(1L, 1L, ::flush)
    }

    fun stop() {
        task?.cancel()
        task = null
        pending.clear()
    }
}
