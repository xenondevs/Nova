package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import net.minecraft.world.level.block.Block as NmsBlock
import net.minecraft.world.level.chunk.LevelChunk
import org.bukkit.Chunk
import org.bukkit.craftbukkit.CraftWorld
import xyz.xenondevs.nova.util.nmsBlock
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.event.world.WorldSaveEvent
import java.util.ArrayDeque
import java.util.UUID

/**
 * Chunk lifecycle: the store is read when a chunk loads and written when it unloads, the
 * displays of a chunk exist exactly as long as the chunk is loaded.
 *
 * Loading a chunk draws two kinds of cells: the custom ones recorded in the store, and every
 * genuine vanilla host block (each needs a mirror, because the pack hides all hosts). Finding
 * the second kind must not cost a full scan of 98 304 blocks per chunk, so it asks each
 * chunk section's palette first (`maybeHas`) and only walks sections that may hold a host.
 * Scans run at a fixed budget per tick, so a burst of chunk loads cannot stall the server.
 */
internal object ChunkListener : Listener {

    /** [full]: draw every host cell; otherwise only those that have no display (the periodic safety net). */
    private data class Scan(val world: UUID, val x: Int, val z: Int, val full: Boolean = true)

    private val scans = ArrayDeque<Scan>()
    private const val SCANS_PER_TICK = 4

    private val hostBlocks: Set<NmsBlock> by lazy {
        // only hosts the pack hides need a mirror drawn; a visible host (a chest) draws itself
        BlockRegistry.hiddenHostMaterials().mapTo(HashSet()) { it.nmsBlock }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun load(event: ChunkLoadEvent) {
        BlockStore.load(event.chunk)
        scans += Scan(event.world.uid, event.chunk.x, event.chunk.z)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun unload(event: ChunkUnloadEvent) {
        DisplayManager.clearChunk(event.chunk)
        BlockStore.unload(event.chunk)
    }

    @EventHandler
    fun save(event: WorldSaveEvent) = BlockStore.flush(event.world)

    /** Called every tick by the runtime. */
    fun tick() {
        var budget = SCANS_PER_TICK
        while (budget-- > 0) {
            val scan = scans.poll() ?: return
            val world = org.bukkit.Bukkit.getWorld(scan.world) ?: continue
            if (!world.isChunkLoaded(scan.x, scan.z)) continue
            try {
                draw(world.getChunkAt(scan.x, scan.z), scan.full)
            } catch (failure: Exception) {
                LOGGER.warn("drawing chunk ${scan.x},${scan.z} failed", failure)
            }
        }
    }

    /** Also used at enable time for chunks that were loaded before the engine started. */
    fun enqueueLoaded() {
        for (world in org.bukkit.Bukkit.getWorlds()) for (chunk in world.loadedChunks) {
            BlockStore.load(chunk)
            scans += Scan(world.uid, chunk.x, chunk.z)
        }
    }

    /**
     * A host placed with no event at all (a paste with physics off, a plugin's raw `setType`) has no display
     * and nothing would ever announce it. Every few seconds the chunks around each player are looked at again
     * for host cells that are not drawn; a drawn cell is never touched here ([DisplayManager.reconcile] owns it).
     */
    fun rescanAroundPlayers() {
        if (scans.isNotEmpty()) return
        for (player in org.bukkit.Bukkit.getOnlinePlayers()) {
            val world = player.world
            val cx = player.location.blockX shr 4
            val cz = player.location.blockZ shr 4
            val radius = minOf(RESCAN_RADIUS, player.sendViewDistance)
            for (dx in -radius..radius) for (dz in -radius..radius) {
                if (world.isChunkLoaded(cx + dx, cz + dz)) scans += Scan(world.uid, cx + dx, cz + dz, full = false)
            }
        }
    }

    private const val RESCAN_RADIUS = 4

    private fun draw(chunk: Chunk, full: Boolean) {
        // a chunk scan draws cells that were already there: nothing to hold back for them ([Reveal])
        DisplayManager.scanning = true
        try {
            drawCells(chunk, full)
        } finally {
            DisplayManager.scanning = false
        }
    }

    private fun drawCells(chunk: Chunk, full: Boolean) {
        // 1. custom cells from the store
        for (cell in BlockStore.cellsOf(chunk)) {
            if (!full && DisplayManager.isDrawn(chunk.world, cell.x, cell.y, cell.z)) continue
            DisplayManager.draw(chunk.world.getBlockAt(cell.x, cell.y, cell.z))
        }

        // 2. genuine vanilla hosts: only sections whose palette may contain one
        val level = (chunk.world as CraftWorld).handle
        val nms: LevelChunk = level.getChunk(chunk.x, chunk.z)
        val sections = nms.sections
        val hosts = hostBlocks
        if (hosts.isEmpty()) return
        for (index in sections.indices) {
            val section = sections[index]
            if (section.hasOnlyAir() || !section.maybeHas { it.block in hosts }) continue
            val baseY = nms.getSectionYFromSectionIndex(index) shl 4
            for (y in 0..15) for (z in 0..15) for (x in 0..15) {
                if (section.getBlockState(x, y, z).block !in hosts) continue
                val bx = (chunk.x shl 4) + x
                val bz = (chunk.z shl 4) + z
                if (!full && DisplayManager.isDrawn(chunk.world, bx, baseY + y, bz)) continue
                DisplayManager.draw(chunk.world.getBlockAt(bx, baseY + y, bz))
            }
        }
    }

    fun clear() = scans.clear()
}
