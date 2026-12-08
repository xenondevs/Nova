package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import io.papermc.paper.event.packet.PlayerChunkLoadEvent
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Who sees which display: exactly the players the server has sent the chunk to.
 *
 * The engine's displays are plain client entities (see
 * [xyz.xenondevs.nova.world.block.host.display.DisplayPackets]), so the client keeps them only if it is told. A chunk
 * that is sent to a player brings every display of that chunk with it, a chunk the server drops takes them
 * away, and a player who changes world or leaves is forgotten (the client discards a world's entities
 * itself, so the next visit must send them again).
 */
internal object ViewerListener : Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    fun chunkSent(event: PlayerChunkLoadEvent) = DisplayManager.show(event.player, event.chunk.x, event.chunk.z)

    @EventHandler(priority = EventPriority.MONITOR)
    fun chunkDropped(event: PlayerChunkUnloadEvent) = DisplayManager.hide(event.player, event.chunk.x, event.chunk.z)

    @EventHandler(priority = EventPriority.MONITOR)
    fun changedWorld(event: PlayerChangedWorldEvent) = DisplayManager.forget(event.player.uniqueId, event.from.uid)

    @EventHandler(priority = EventPriority.MONITOR)
    fun quit(event: PlayerQuitEvent) = DisplayManager.forget(event.player.uniqueId, null)
}
