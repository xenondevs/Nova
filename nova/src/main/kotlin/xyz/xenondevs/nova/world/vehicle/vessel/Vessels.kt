package xyz.xenondevs.nova.world.vehicle.vessel

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import com.destroystokyo.paper.event.server.ServerTickEndEvent
import com.mojang.math.Transformation
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.world.vehicle.vessel.VesselType
import io.netty.buffer.Unpooled
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import net.kyori.adventure.key.Key
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Brightness
import net.minecraft.util.Mth
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.vehicle.boat.AbstractBoat
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.entity.Boat
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import org.bukkit.persistence.PersistentDataType
import org.joml.Matrix4f
import org.joml.Vector3f
import java.util.UUID

/**
 * Draws every boat of a host type ([VesselType.hostOf]) with displays: the body and the two paddles, each an item
 * model of [VesselGeometry], posed every tick the way `AbstractBoatRenderer` poses the vanilla model. The vanilla
 * entity stays the boat in every respect; its texture is transparent ([VesselPackTask]), so what a player sees is
 * the displays, plus the vanilla shadow and water mask. A boat marked with a [VesselType] is drawn with that type's
 * texture, a genuine one with its vanilla texture.
 *
 * ## Following the boat on the client
 *
 * The displays exist only on the clients (packets, one set per viewer, as for the engine's blocks), and every
 * client is told that they **ride** something that the client itself moves with the boat:
 *
 *  - an empty boat: the boat. A boat places its passengers by their index in its list (`AbstractBoat
 *    .getPassengerAttachmentPoint`); with three passengers the first sits 0.2 forward and the others 0.6 back, which
 *    the transformation takes back out.
 *  - a boat with passengers: its first passenger, which the boat places on its seat. The displays then never take a
 *    seat themselves, so the real passengers sit where they sit in vanilla. The rider's own attachment point
 *    (`getPassengerRidingPosition`) and its seat are taken back out of the transformation.
 *
 * A client moves a ridden entity in the same step as its vehicle, so the displays never lag behind the boat: not for
 * the other players, who see the boat interpolated from the server's updates, and not for the player rowing it,
 * whose own client moves it.
 *
 * ## Turning
 *
 * The heading is in the transformation, interpolated over one tick. For a player watching someone else's boat the
 * client turns the boat with `LinearInterpolationHandler` (three steps toward every rotation the server sends); the
 * same steps are run here on the rotation the server last sent (`ServerEntity.lastSentYRot`), so the displays turn
 * with the boat tick by tick. The player rowing turns their own boat; the displays follow the heading their client
 * reports, as the server knows it.
 *
 * ## What else the renderer reads
 *
 * Paddles ([AbstractBoat.getRowingTime], the same accumulator the client runs), the hurt wobble, the bubble-column
 * tilt (simulated as `AbstractBoat.tickBubbleColumn` does on the client), the light at the boat's eyes (the displays
 * carry it as their brightness, as they sit elsewhere), glowing and its team colour, and the boat's view distance.
 *
 * Main thread only.
 */
internal object Vessels : Listener {

    private val MARK = NamespacedKey("nova", "vessel")
    private const val PIECES = 3
    private const val DEG = (Math.PI / 180.0).toFloat()
    private const val RESEND_PERIOD = 100

    /** Marks [boat] (before it enters the world) as a boat of [type]. */
    fun mark(boat: Entity, type: VesselType) {
        boat.persistentDataContainer.set(MARK, PersistentDataType.STRING, type.id.asString())
    }

    /** The type [boat] was marked with, if it is still registered. */
    fun typeOf(boat: Entity): VesselType? =
        boat.persistentDataContainer.get(MARK, PersistentDataType.STRING)?.let { Key.key(it) }?.let(VesselRegistry::get)

    // -- data ids -----------------------------------------------------------------------------------------------

    /** The display's synced data, by the game's own accessors. */
    private object Data {
        @Suppress("UNCHECKED_CAST")
        private fun <T : Any> field(owner: Class<*>, name: String): EntityDataAccessor<T> =
            owner.getDeclaredField(name).apply { isAccessible = true }.get(null) as EntityDataAccessor<T>

        val FLAGS = field<Byte>(net.minecraft.world.entity.Entity::class.java, "DATA_SHARED_FLAGS_ID")
        val START = field<Int>(Display::class.java, "DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID")
        val DURATION = field<Int>(Display::class.java, "DATA_TRANSFORMATION_INTERPOLATION_DURATION_ID")
        val TRANSLATION = field<org.joml.Vector3fc>(Display::class.java, "DATA_TRANSLATION_ID")
        val SCALE = field<org.joml.Vector3fc>(Display::class.java, "DATA_SCALE_ID")
        val LEFT = field<org.joml.Quaternionfc>(Display::class.java, "DATA_LEFT_ROTATION_ID")
        val RIGHT = field<org.joml.Quaternionfc>(Display::class.java, "DATA_RIGHT_ROTATION_ID")
        val BRIGHTNESS = field<Int>(Display::class.java, "DATA_BRIGHTNESS_OVERRIDE_ID")
        val VIEW_RANGE = field<Float>(Display::class.java, "DATA_VIEW_RANGE_ID")
        val GLOW_COLOR = field<Int>(Display::class.java, "DATA_GLOW_COLOR_OVERRIDE_ID")
        val ITEM = field<net.minecraft.world.item.ItemStack>(Display.ItemDisplay::class.java, "DATA_ITEM_STACK_ID")
        val BUBBLE_TIME = field<Int>(AbstractBoat::class.java, "DATA_ID_BUBBLE_TIME")

        /** `ServerEntity.lastSentYRot`: the heading the clients were last sent. */
        val LAST_SENT_Y_ROT: java.lang.reflect.Field? = runCatching {
            net.minecraft.server.level.ServerEntity::class.java.getDeclaredField("lastSentYRot").apply { isAccessible = true }
        }.getOrNull()
    }

    // -- state --------------------------------------------------------------------------------------------------

    private class Viewer(val id: UUID) {
        var spawned = false
        /** The entity the displays ride on this client, and the real passengers sent with them. */
        var vehicle = -1
        var riders: List<Int> = emptyList()
        /** The displays' own heading on this client (a multiple of 360/256, as sent). */
        var yaw = 0f
        var resend = false
        val sent = arrayOfNulls<Transformation>(PIECES)
        var brightness = Int.MIN_VALUE
        var flags: Byte = -1
        var glowColor = Int.MIN_VALUE
    }

    private class Vessel(val boat: Boat, val handle: AbstractBoat, val kind: VesselKind, val look: Key, val scale: Float = 1f) {
        val ids = IntArray(PIECES) { (boat.world as CraftWorld).handle.nextEntityId }
        val uuids = Array(PIECES) { UUID.randomUUID() }
        val items: List<net.minecraft.world.item.ItemStack> = VesselRegistry.Piece.entries.map { piece ->
            CraftItemStack.asNMSCopy(ItemType.PAPER.createItemStack().also {
                it.setData(DataComponentTypes.ITEM_MODEL, VesselRegistry.itemModel(look, kind, piece))
            })
        }
        val viewers = HashMap<UUID, Viewer>()
        var age = 0

        // the heading as other clients see it (LinearInterpolationHandler, 3 steps)
        var lastSent: Byte = Mth.packDegrees(handle.yRot)
        var clientYaw = Mth.unpackDegrees(lastSent)
        var target = clientYaw
        var steps = 0

        // AbstractBoat.tickBubbleColumn, client side
        var bubbleMultiplier = 0f
        var bubbleAngle = 0f
    }

    private val vessels = HashMap<Int, Vessel>()
    private val scratch = HashMap<UUID, Display.ItemDisplay>()
    private var started = false
    private var ticks = 0L

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    fun start() {
        if (started || VesselRegistry.isEmpty()) return
        started = true
        val nova = Bukkit.getPluginManager().getPlugin("Nova") ?: error("Nova plugin is not loaded")
        Bukkit.getPluginManager().registerEvents(this, nova)
        for (world in Bukkit.getWorlds()) for (entity in world.entities) added(entity)
        LOGGER.info("boats: ${VesselRegistry.all().size} custom type(s) ${VesselRegistry.all().map { it.id.asString() }}")
    }

    @DisableFun
    fun stop() {
        if (!started) return
        started = false
        HandlerList.unregisterAll(this)
        for (vessel in vessels.values) for (viewer in vessel.viewers.values) despawn(vessel, viewer)
        vessels.clear()
        scratch.clear()
    }

    // -- discovery ----------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    fun addedToWorld(event: EntityAddToWorldEvent) = added(event.entity)

    @EventHandler(priority = EventPriority.MONITOR)
    fun removedFromWorld(event: EntityRemoveFromWorldEvent) {
        val vessel = vessels.remove(event.entity.entityId) ?: return
        for (viewer in vessel.viewers.values) despawn(vessel, viewer)
    }

    private fun added(entity: Entity) {
        if (entity !is Boat) return
        val kind = VesselType.kindOf(entity.type)
        if (kind == null)
            return
        if (!VesselRegistry.active(kind) || entity.entityId in vessels) return
        val handle = (entity as CraftEntity).handle as? AbstractBoat ?: return
        val type = typeOf(entity)?.takeIf { it.textureOf(kind) != null }
        vessels[entity.entityId] = Vessel(entity, handle, kind, type?.id ?: VesselRegistry.vanillaLook(kind), type?.displayScale ?: 1f)
    }

    /** A rider or the boat paired again with a client: that client's passenger lists are rewritten. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun tracked(event: PlayerTrackEntityEvent) {
        val handle = (event.entity as CraftEntity).handle
        val boat = handle as? AbstractBoat ?: handle.vehicle as? AbstractBoat ?: return
        vessels[boat.id]?.viewers?.get(event.player.uniqueId)?.resend = true
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun quit(event: PlayerQuitEvent) {
        for (vessel in vessels.values) vessel.viewers.remove(event.player.uniqueId)
    }

    // -- tick ---------------------------------------------------------------------------------------------------

    /** After the worlds ticked: the boats' own updates for this tick are already queued for the clients. */
    @EventHandler(priority = EventPriority.MONITOR)
    fun tickEnd(@Suppress("UNUSED_PARAMETER") event: ServerTickEndEvent) {
        ticks++
        if (vessels.isEmpty()) return
        val iterator = vessels.values.iterator()
        while (iterator.hasNext()) {
            val vessel = iterator.next()
            if (!vessel.boat.isValid) {
                iterator.remove()
                for (viewer in vessel.viewers.values) despawn(vessel, viewer)
                continue
            }
            try {
                tick(vessel)
            } catch (failure: Exception) {
                LOGGER.warn("boats: drawing ${vessel.boat.uniqueId} failed", failure)
            }
        }
    }

    private fun tick(vessel: Vessel) {
        vessel.age++
        simulate(vessel)
        val tracking = vessel.boat.trackedBy
        if (tracking.isEmpty() && vessel.viewers.isEmpty()) return

        // viewers that went away
        val gone = vessel.viewers.keys.filter { id -> tracking.none { it.uniqueId == id } }
        for (id in gone) despawn(vessel, vessel.viewers.remove(id)!!)
        if (tracking.isEmpty()) return

        val handle = vessel.handle
        val pose = VesselGeometry.Pose(
            hurtTime = handle.hurtTime.toFloat(),
            hurtDir = handle.hurtDir,
            damageTime = maxOf(handle.damage, 0f),
            bubbleAngle = vessel.bubbleAngle,
            underWater = handle.isUnderWater
        )
        val pieces = arrayOf(
            VesselGeometry.bodyTransform(pose),
            VesselGeometry.paddleTransform(vessel.kind, 0, handle.getRowingTime(0, 1f), pose),
            VesselGeometry.paddleTransform(vessel.kind, 1, handle.getRowingTime(1, 1f), pose)
        )
        val brightness = brightnessOf(handle)
        val flags: Byte = if (handle.isCurrentlyGlowing) 0x40 else 0
        val glowColor = handle.teamColor.takeIf { it != 0xFFFFFF } ?: -1
        val driver = handle.controllingPassenger as? ServerPlayer

        for (player in tracking) {
            val viewer = vessel.viewers.getOrPut(player.uniqueId) { Viewer(player.uniqueId) }
            val packets = ArrayList<Packet<in ClientGamePacketListener>>()
            val heading = if (driver != null && driver.uuid == player.uniqueId) handle.yRot else vessel.clientYaw
            draw(vessel, viewer, player, heading, pieces, brightness, flags, glowColor, packets)
            send(player, packets)
        }
    }

    /** The client-side state of the renderer that the server does not have. */
    private fun simulate(vessel: Vessel) {
        val handle = vessel.handle
        // the heading other clients see: LinearInterpolationHandler over 3 steps toward every rotation sent
        val serverEntity = runCatching { handle.`moonrise$getTrackedEntity`().serverEntity }.getOrNull()
        val sent = serverEntity?.let { Data.LAST_SENT_Y_ROT?.getByte(it) }
        if (sent == null) {
            vessel.clientYaw = handle.yRot
        } else {
            if (sent != vessel.lastSent) {
                vessel.lastSent = sent
                vessel.target = Mth.unpackDegrees(sent)
                vessel.steps = 3
            }
            if (vessel.steps > 0) {
                vessel.clientYaw = Mth.rotLerp(1.0 / vessel.steps, vessel.clientYaw.toDouble(), vessel.target.toDouble()).toFloat()
                vessel.steps--
            }
        }
        // AbstractBoat.tickBubbleColumn on the client
        vessel.bubbleMultiplier += if (handle.entityData.get(Data.BUBBLE_TIME) > 0) 0.05f else -0.1f
        vessel.bubbleMultiplier = vessel.bubbleMultiplier.coerceIn(0f, 1f)
        vessel.bubbleAngle = 10.0f * Math.sin(0.5 * vessel.age).toFloat() * vessel.bubbleMultiplier
    }

    /** `EntityRenderer.getPackedLightCoords`: the light at the boat's eyes. */
    private fun brightnessOf(handle: AbstractBoat): Int {
        val pos = net.minecraft.core.BlockPos.containing(handle.eyePosition)
        val level = handle.level()
        val block = if (handle.isOnFire) 15 else level.getBrightness(LightLayer.BLOCK, pos)
        return Brightness(block, level.getBrightness(LightLayer.SKY, pos)).pack()
    }

    private fun draw(
        vessel: Vessel,
        viewer: Viewer,
        player: Player,
        heading: Float,
        pieces: Array<Matrix4f>,
        brightness: Int,
        flags: Byte,
        glowColor: Int,
        packets: MutableList<Packet<in ClientGamePacketListener>>
    ) {
        val handle = vessel.handle
        val first = handle.firstPassenger
        val onRider = first != null && (first.uuid == player.uniqueId || first.bukkitEntity.isTrackedBy(player))
        val vehicle = if (onRider) first else handle
        val riders = vehicle.passengers.map { it.id }
        // the real passengers this client has, ahead of the displays in the list it is sent
        val known = vehicle.passengers.count { it.uuid == player.uniqueId || it.bukkitEntity.isTrackedBy(player) }

        // where each display stands relative to the boat on this client: boat - display
        val offsets = Array(PIECES) { i ->
            if (onRider) {
                val rider = first
                // the rider's seat, turned to the heading this client has
                val seat = handle.getPassengerRidingPosition(rider).subtract(handle.position())
                    .yRot(handle.yRot * DEG).yRot(-heading * DEG)
                    .subtract(rider.getVehicleAttachmentPoint(handle))
                val onTop = rider.getPassengerRidingPosition(scratch(vessel)).subtract(rider.position())
                seat.add(onTop).reverse()
            } else {
                boatSeat(vessel, known + i, heading).reverse()
            }
        }

        if (!viewer.spawned) {
            viewer.spawned = true
            viewer.yaw = Mth.unpackDegrees(Mth.packDegrees(heading))
            for (i in 0 until PIECES) {
                val at = handle.position().subtract(offsets[i])
                packets += ClientboundAddEntityPacket(
                    vessel.ids[i], vessel.uuids[i], at.x, at.y, at.z, 0f, viewer.yaw,
                    EntityTypes.ITEM_DISPLAY, 0, Vec3.ZERO, viewer.yaw.toDouble()
                )
                packets += ClientboundSetEntityDataPacket(
                    vessel.ids[i], listOf(
                        SynchedEntityData.DataValue.create(Data.ITEM, vessel.items[i]),
                        SynchedEntityData.DataValue.create(Data.DURATION, 1),
                        SynchedEntityData.DataValue.create(Data.VIEW_RANGE, viewRange(handle))
                    )
                )
            }
        }

        // the displays' own heading follows the boat in the smallest steps the packet carries
        // (1.4°): with the heading in the transformation, the two would drift apart while the
        // boat turns — the model visibly lagging the boat it rides — until the >60° correction
        // snapped them back; following every tick keeps the pair within one step, like the boat
        // keeps its passengers (clampRotation never reaches its 105°)
        val packed = Mth.packDegrees(heading)
        if (packed != Mth.packDegrees(viewer.yaw)) {
            viewer.yaw = Mth.unpackDegrees(packed)
            for (id in vessel.ids) packets += ClientboundMoveEntityPacket.Rot(id, packed, 0, false)
        }

        if (viewer.vehicle != vehicle.id || viewer.riders != riders || viewer.resend || ticks % RESEND_PERIOD == 0L) {
            viewer.vehicle = vehicle.id
            viewer.riders = riders
            viewer.resend = false
            packets += passengers(vehicle.id, (riders + vessel.ids.toList()).toIntArray())
        }

        for (i in 0 until PIECES) {
            val matrix = Matrix4f()
                .rotateY(viewer.yaw * DEG)
                .translate(offsets[i].x.toFloat(), offsets[i].y.toFloat(), offsets[i].z.toFloat())
                .rotateY(-heading * DEG)
                .scale(vessel.scale)
                .mul(pieces[i])
            val transformation = Transformation(matrix)
            val values = ArrayList<SynchedEntityData.DataValue<*>>(8)
            if (!same(viewer.sent[i], transformation)) {
                viewer.sent[i] = transformation
                values += SynchedEntityData.DataValue.create(Data.START, 0)
                values += SynchedEntityData.DataValue.create(Data.TRANSLATION, Vector3f(transformation.translation()))
                values += SynchedEntityData.DataValue.create(Data.LEFT, org.joml.Quaternionf(transformation.leftRotation()))
                values += SynchedEntityData.DataValue.create(Data.SCALE, Vector3f(transformation.scale()))
                values += SynchedEntityData.DataValue.create(Data.RIGHT, org.joml.Quaternionf(transformation.rightRotation()))
            }
            if (viewer.brightness != brightness) values += SynchedEntityData.DataValue.create(Data.BRIGHTNESS, brightness)
            if (viewer.flags != flags) values += SynchedEntityData.DataValue.create(Data.FLAGS, flags)
            if (viewer.glowColor != glowColor) values += SynchedEntityData.DataValue.create(Data.GLOW_COLOR, glowColor)
            if (values.isNotEmpty()) packets += ClientboundSetEntityDataPacket(vessel.ids[i], values)
        }
        viewer.brightness = brightness
        viewer.flags = flags
        viewer.glowColor = glowColor
    }

    /**
     * `AbstractBoat.getPassengerAttachmentPoint` for a client whose boat carries more than one passenger, the one at
     * [index] being a display: the point it is placed at, relative to the boat.
     */
    private fun boatSeat(vessel: Vessel, index: Int, heading: Float): Vec3 {
        val height = vessel.handle.getDimensions(vessel.handle.pose).height()
        val ride = if (vessel.kind.raft) (height * 0.8888889f).toDouble() else (height / 3.0f).toDouble()
        val offset = if (index == 0) 0.2f else -0.6f
        return Vec3(0.0, ride, offset.toDouble()).yRot(-heading * DEG)
    }

    /** `Entity.shouldRenderAtSqrDistance`: the boat is drawn as far as its bounding box's size times 64. */
    private fun viewRange(handle: AbstractBoat): Float {
        val size = handle.boundingBox.size
        return (if (size.isNaN()) 1.0 else size).toFloat()
    }

    private fun same(a: Transformation?, b: Transformation): Boolean = a != null && a == b

    /** A detached item display standing in for ours wherever the game asks about a passenger. */
    private fun scratch(vessel: Vessel): Display.ItemDisplay {
        val level = vessel.handle.level()
        return scratch.getOrPut(vessel.boat.world.uid) {
            EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.LOAD)!!
        }
    }

    private fun passengers(vehicle: Int, passengers: IntArray): ClientboundSetPassengersPacket {
        val buffer = FriendlyByteBuf(Unpooled.buffer())
        buffer.writeVarInt(vehicle)
        buffer.writeVarIntArray(passengers)
        return try {
            ClientboundSetPassengersPacket.STREAM_CODEC.decode(buffer)
        } finally {
            buffer.release()
        }
    }

    private fun despawn(vessel: Vessel, viewer: Viewer) {
        if (!viewer.spawned) return
        viewer.spawned = false
        val player = Bukkit.getPlayer(viewer.id) ?: return
        send(player, listOf(ClientboundRemoveEntitiesPacket(*vessel.ids)))
    }

    private fun send(player: Player, packets: List<Packet<in ClientGamePacketListener>>) {
        if (packets.isEmpty()) return
        val packet: Packet<in ClientGamePacketListener> = if (packets.size == 1) packets[0] else ClientboundBundlePacket(packets)
        (player as? CraftPlayer)?.handle?.connection?.send(packet)
    }
}
