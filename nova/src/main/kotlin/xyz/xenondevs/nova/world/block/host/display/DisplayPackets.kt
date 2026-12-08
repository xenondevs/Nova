package xyz.xenondevs.nova.world.block.host.display

import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.phys.Vec3
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Display.Brightness
import org.bukkit.entity.ItemDisplay
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.UUID

/**
 * One drawn piece: the client-side entity id plus what the client was last told about it.
 *
 * The fields on the right of [item] exist only to decide whether a redraw has to send anything.
 */
internal class DisplayEntity(val id: Int, val uuid: UUID, val x: Double, val y: Double, val z: Double) {
    var item: Key? = null
    var xRot = 0
    var yRot = 0
    var scale = 1f
    var brightness = -1

    /** The entity-data the client holds for this display; resent whole to a viewer that arrives later. */
    var data: List<SynchedEntityData.DataValue<*>> = emptyList()
}

/**
 * Display packets, sent **synchronously** by the engine itself.
 *
 * Nova's own packet entities were used before 0.8.3 and they cannot give the guarantee this engine is built
 * on: their manager runs on its own thread and wakes every 50 ms, so a spawn or a despawn queued in the middle
 * of a tick reaches the client up to a tick later, and a despawn and the spawn that replaces it can land in
 * different wake-ups. The client then saw the host (drawn invisible by the pack) with no display for a moment
 * when a block was placed, and a fence that joined its neighbour vanished for a moment and came back.
 *
 * Here a change is a packet sent at the moment of the call, and every change to one cell travels in **one
 * bundle**, which the client applies in a single frame. The packets go out before the tick's block-update
 * broadcast does, so the display is already there when the client learns about the new block.
 *
 * Main thread only.
 */
internal object DisplayPackets {

    /** Entity data ids below this belong to `Entity`; the display's own start at 8. */
    private const val FIRST_DISPLAY_DATA_ID = 8

    /**
     * The client draws a display only within `viewRange * 64 * entityViewScale` blocks
     * (`Display.shouldRenderAtSqrDistance`), 64 at the default of 1.0 and less with a lowered entity distance.
     * Blocks are terrain: they are drawn as far as chunks are, so the range is set far beyond any render distance.
     * Which displays a player *has* is decided by the chunks they see ([xyz.xenondevs.nova.world.block.host.world.ViewerListener]).
     */
    const val VIEW_RANGE = 16f

    private val scratch = HashMap<UUID, ItemDisplay>()

    fun nextId(world: World): Int = (world as org.bukkit.craftbukkit.CraftWorld).handle.nextEntityId

    /**
     * The entity data of a display showing [stack], read back from a detached `ItemDisplay` so that the
     * accessors and the serialisers are exactly the game's own.
     */
    fun data(world: World, stack: ItemStack, left: Quaternionf, scale: Float, brightness: Brightness?): List<SynchedEntityData.DataValue<*>> {
        val display = scratch.getOrPut(world.uid) { world.createEntity(Location(world, 0.0, 0.0, 0.0), ItemDisplay::class.java) }
        display.setItemStack(stack)
        display.transformation = Transformation(Vector3f(), left, Vector3f(scale), Quaternionf())
        display.brightness = brightness
        display.viewRange = VIEW_RANGE
        val handle = (display as CraftEntity).handle
        return handle.entityData.packAll().orEmpty().filter { it.id() >= FIRST_DISPLAY_DATA_ID }
    }

    fun add(display: DisplayEntity): List<Packet<in ClientGamePacketListener>> = listOf(
        ClientboundAddEntityPacket(
            display.id, display.uuid, display.x, display.y, display.z, 0f, 0f,
            EntityTypes.ITEM_DISPLAY, 0, Vec3.ZERO, 0.0
        ),
        ClientboundSetEntityDataPacket(display.id, display.data)
    )

    fun update(display: DisplayEntity): Packet<in ClientGamePacketListener> =
        ClientboundSetEntityDataPacket(display.id, display.data)

    fun remove(ids: IntArray): Packet<in ClientGamePacketListener> = ClientboundRemoveEntitiesPacket(*ids)

    /** Sends [packets] to [viewers] as one bundle; viewers that went away are skipped. */
    fun send(viewers: Collection<UUID>, packets: List<Packet<in ClientGamePacketListener>>) {
        if (packets.isEmpty() || viewers.isEmpty()) return
        val packet: Packet<in ClientGamePacketListener> =
            if (packets.size == 1) packets[0] else ClientboundBundlePacket(packets)
        for (id in viewers) {
            val player = Bukkit.getPlayer(id) as? CraftPlayer ?: continue
            player.handle.connection.send(packet)
        }
    }

    fun sendTo(player: org.bukkit.entity.Player, packets: List<Packet<in ClientGamePacketListener>>) {
        if (packets.isEmpty()) return
        val packet: Packet<in ClientGamePacketListener> =
            if (packets.size == 1) packets[0] else ClientboundBundlePacket(packets)
        (player as? CraftPlayer)?.handle?.connection?.send(packet)
    }

    fun forgetWorld(world: UUID) {
        scratch.remove(world)
    }

    fun clear() = scratch.clear()
}
