package xyz.xenondevs.nova.world.block.host.world

import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import org.bukkit.block.Block
import org.bukkit.craftbukkit.CraftWorld
import xyz.xenondevs.nova.config.OptimizeConfig
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.PacketListener
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockUpdatePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSectionBlocksUpdatePacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener
import xyz.xenondevs.nova.network.event.unregisterPacketListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets a freshly placed block's displays warm up before the host block shows.
 *
 * A client-side display draws **nothing** until its own first tick: `Display.renderState` is created in
 * `Display.tick()`, not when the entity is added. The pack makes every host block invisible, and a full-cube host
 * still hides the faces of its neighbours, so for up to a client tick after a placement the player looked straight
 * through the ground at the ores under it: a host without a drawing yet. Sending the displays first cannot help,
 * the *entity* is there but not yet drawn.
 *
 * So the block-update packet of such a cell is held back for `placement.reveal_hold_ticks` server ticks (the old block stays on the
 * client in the meantime, which is only a little latency) and then sent again with the live state. Only freshly drawn
 * cells are held, never chunk loads. The way back, a break, is [xyz.xenondevs.nova.world.block.host.display.DisplayManager.release].
 *
 * Packet events arrive on the network threads, so the state here is concurrent.
 */
internal object Reveal : PacketListener {

    private val holdTicks: Long get() = OptimizeConfig.revealHoldTicks.get().coerceIn(0, 20).toLong()

    private data class Cell(val world: UUID, val x: Int, val y: Int, val z: Int)

    private val held = ConcurrentHashMap<Cell, Long>()
    private var clock = 0L
    private var registered = false

    fun start() {
        if (registered) return
        registered = true
        with(this) { registerPacketListener() }
    }

    fun stop() {
        if (registered) with(this) { unregisterPacketListener() }
        registered = false
        held.clear()
    }

    /** Holds the host update of [block]'s cell until its displays are on screen. */
    fun hold(block: Block) {
        // Only a host that hides a face of its neighbours (a full cube, but also the bottom of a slab, the back of
        // a stair, a closed trapdoor, a carpet...) can open the x-ray hole this exists for. A block-entity-bearing
        // host must never be delayed: the vanilla placement sends the sign editor / the shelf's entity data in the
        // very same tick as the block update, and a held update delivers the editor to a client that has no sign
        // yet (the editor then silently does not open) and the entity data to a client that has no block.
        if (!xyz.xenondevs.nova.world.block.host.display.DisplayManager.hidesNeighbours(block)) return
        if (block.getState(false) is org.bukkit.block.TileState) return
        val ticks = holdTicks
        if (ticks <= 0L) return
        held[Cell(block.world.uid, block.x, block.y, block.z)] = clock + ticks
    }

    /** Once per tick: sends the live state of cells whose hold is over. */
    fun tick() {
        clock++
        if (held.isEmpty()) return
        for ([cell, until] in held.entries.toList()) {
            if (until > clock) continue
            held.remove(cell, until)
            val world = org.bukkit.Bukkit.getWorld(cell.world) ?: continue
            val [unused, x, y, z] = cell
            val level = (world as CraftWorld).handle
            val chunk = level.chunkSource.getChunkNow(x shr 4, z shr 4) ?: continue
            val pos = BlockPos(x, y, z)
            val packet = ClientboundBlockUpdatePacket(pos, chunk.getBlockState(pos))
            for (player in world.getPlayersSeeingChunk(x shr 4, z shr 4)) {
                (player as org.bukkit.craftbukkit.entity.CraftPlayer).handle.connection.send(packet)
            }
        }
    }

    private fun isHeld(world: UUID, x: Int, y: Int, z: Int): Boolean =
        held.containsKey(Cell(world, x, y, z))

    @PacketHandler
    private fun blockUpdate(event: ClientboundBlockUpdatePacketEvent) {
        if (held.isEmpty()) return
        val pos = event.pos
        if (isHeld(event.player.world.uid, pos.x, pos.y, pos.z)) event.isCancelled = true
    }

    @PacketHandler
    private fun sectionUpdate(event: ClientboundSectionBlocksUpdatePacketEvent) {
        if (held.isEmpty()) return
        val world = event.player.world.uid
        val section = event.sectionPos
        val positions = event.positions
        val states = event.states
        val keep = positions.indices.filter { i ->
            val p = positions[i]
            !isHeld(world, section.relativeToBlockX(p), section.relativeToBlockY(p), section.relativeToBlockZ(p))
        }
        if (keep.size == positions.size) return
        if (keep.isEmpty()) {
            event.isCancelled = true
            return
        }
        event.positions = ShortArray(keep.size) { positions[keep[it]] }
        event.states = Array(keep.size) { states[keep[it]] }
    }
}
