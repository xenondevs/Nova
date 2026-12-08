package xyz.xenondevs.nova.world.vehicle.cart

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import com.destroystokyo.paper.event.server.ServerTickEndEvent
import com.mojang.math.Transformation
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.world.vehicle.cart.MinecartType
import io.netty.buffer.Unpooled
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import net.kyori.adventure.key.Key
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.util.Brightness
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior
import net.minecraft.world.entity.vehicle.minecart.OldMinecartBehavior
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.entity.Entity
import org.bukkit.entity.Minecart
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
 * Draws every minecart (all seven vanilla variants share one body model) with an item display: the body of
 * [CartGeometry], posed every tick the way `AbstractMinecartRenderer` poses the vanilla model. The vanilla entity
 * stays the minecart in every respect, rails and speed and riding and drops included; its texture is transparent
 * ([CartPackTask]), so what a player sees is the display, plus the shadow and the block a variant carries. A cart marked
 * with a [MinecartType] is drawn with that type's texture, every other one with vanilla's.
 *
 * ## Following the cart on the client
 *
 * As for the engine's boats ([xyz.xenondevs.nova.world.vehicle.vessel.Vessels]) the display exists only on the clients and every
 * client is told that it **rides** the minecart, which the client moves with the cart in the same step, so the display
 * never lags behind. A minecart has one passenger attachment point, shared by every passenger, so a display riding
 * along never moves the real rider; it is listed after the real passengers.
 *
 * ## The pose
 *
 * The renderer has two paths, picked by the minecart's behaviour (the `minecart_improvements` feature):
 *
 *  - **old** (the default): `T(rail correction) · T(0, 0.375, 0) · rotY(180° - yaw) · rotZ(-pitch)`, where position,
 *    yaw and pitch are the ones `OldMinecartBehavior.getPos/getPosOffs` give from the rail under the cart (the cart
 *    leans into slopes and turns on curves), falling back to the entity's own rotation off the rails;
 *  - **new**: `rotY(yRot) · rotZ(-xRot) · T(0, 0.375, 0)`, the entity's own rotation.
 *
 * Both are followed by the hurt wobble `rotX(sin(t) · t · damage / 10 · dir)`. The model is baked with the renderer's
 * `S(-1,-1,1)` ([CartGeometry]), so the display's transformation is the pose times the half turn every item display
 * adds ([pose]).
 *
 * Main thread only.
 */
internal object Carts : Listener {

    private val MARK = NamespacedKey("nova", "cart")
    private const val DEG = (Math.PI / 180.0).toFloat()
    private const val RESEND_PERIOD = 100

    /** Marks [cart] (before it enters the world) as a minecart of [type]. */
    fun mark(cart: Entity, type: MinecartType) {
        cart.persistentDataContainer.set(MARK, PersistentDataType.STRING, type.id.asString())
    }

    /** The type [cart] was marked with, if it is still registered. */
    fun typeOf(cart: Entity): MinecartType? =
        cart.persistentDataContainer.get(MARK, PersistentDataType.STRING)?.let { Key.key(it) }?.let(CartRegistry::get)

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
    }

    // -- state --------------------------------------------------------------------------------------------------

    private class Viewer(val id: UUID) {
        var spawned = false
        /** The real passengers sent with the display, in the order the client has them. */
        var riders: List<Int> = emptyList()
        var resend = false
        var sent: Transformation? = null
        var brightness = Int.MIN_VALUE
        var flags: Byte = -1
        var glowColor = Int.MIN_VALUE
    }

    private class Cart(val entity: Minecart, val handle: AbstractMinecart, val look: Key, val scale: Float = 1f) {
        val id = (entity.world as org.bukkit.craftbukkit.CraftWorld).handle.nextEntityId
        val uuid: UUID = UUID.randomUUID()
        val item: net.minecraft.world.item.ItemStack = CraftItemStack.asNMSCopy(ItemType.PAPER.createItemStack().also {
            it.setData(DataComponentTypes.ITEM_MODEL, CartRegistry.itemModel(look))
        })
        val viewers = HashMap<UUID, Viewer>()
    }

    private val carts = HashMap<Int, Cart>()
    private val scratch = HashMap<UUID, Display.ItemDisplay>()
    private var started = false
    private var ticks = 0L

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    fun start() {
        if (started || CartRegistry.isEmpty()) return
        started = true
        val nova = Bukkit.getPluginManager().getPlugin("Nova") ?: error("Nova plugin is not loaded")
        Bukkit.getPluginManager().registerEvents(this, nova)
        for (world in Bukkit.getWorlds()) for (entity in world.entities) added(entity)
        LOGGER.info("minecarts: ${CartRegistry.all().size} custom type(s) ${CartRegistry.all().map { it.id.asString() }}")
    }

    @DisableFun
    fun stop() {
        if (!started) return
        started = false
        HandlerList.unregisterAll(this)
        for (cart in carts.values) for (viewer in cart.viewers.values) despawn(cart, viewer)
        carts.clear()
        scratch.clear()
    }

    // -- discovery ----------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    fun addedToWorld(event: EntityAddToWorldEvent) = added(event.entity)

    @EventHandler(priority = EventPriority.MONITOR)
    fun removedFromWorld(event: EntityRemoveFromWorldEvent) {
        val cart = carts.remove(event.entity.entityId) ?: return
        for (viewer in cart.viewers.values) despawn(cart, viewer)
    }

    private fun added(entity: Entity) {
        if (entity !is Minecart || entity.entityId in carts) return
        val handle = (entity as CraftEntity).handle as? AbstractMinecart ?: return
        val type = typeOf(entity)
        carts[entity.entityId] = Cart(entity, handle, type?.id ?: CartRegistry.VANILLA, type?.displayScale ?: 1f)
    }

    /** A rider or the cart paired again with a client: that client's passenger list is rewritten. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun tracked(event: PlayerTrackEntityEvent) {
        val handle = (event.entity as CraftEntity).handle
        val cart = handle as? AbstractMinecart ?: handle.vehicle as? AbstractMinecart ?: return
        carts[cart.id]?.viewers?.get(event.player.uniqueId)?.resend = true
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun quit(event: PlayerQuitEvent) {
        for (cart in carts.values) cart.viewers.remove(event.player.uniqueId)
    }

    // -- tick ---------------------------------------------------------------------------------------------------

    /** After the worlds ticked: the carts' own updates for this tick are already queued for the clients. */
    @EventHandler(priority = EventPriority.MONITOR)
    fun tickEnd(@Suppress("UNUSED_PARAMETER") event: ServerTickEndEvent) {
        ticks++
        if (carts.isEmpty()) return
        val iterator = carts.values.iterator()
        while (iterator.hasNext()) {
            val cart = iterator.next()
            if (!cart.entity.isValid) {
                iterator.remove()
                for (viewer in cart.viewers.values) despawn(cart, viewer)
                continue
            }
            try {
                tick(cart)
            } catch (failure: Exception) {
                LOGGER.warn("minecarts: drawing ${cart.entity.uniqueId} failed", failure)
            }
        }
    }

    private fun tick(cart: Cart) {
        val tracking = cart.entity.trackedBy
        if (tracking.isEmpty() && cart.viewers.isEmpty()) return

        // viewers that went away
        val gone = cart.viewers.keys.filter { id -> tracking.none { it.uniqueId == id } }
        for (id in gone) despawn(cart, cart.viewers.remove(id)!!)
        if (tracking.isEmpty()) return

        val handle = cart.handle
        val seat = handle.getPassengerRidingPosition(scratch(cart)).subtract(handle.position())
        val matrix = Matrix4f().translate(-seat.x.toFloat(), -seat.y.toFloat(), -seat.z.toFloat()).scale(cart.scale).mul(pose(handle))
        val transformation = Transformation(matrix)
        val brightness = brightnessOf(handle)
        val flags: Byte = if (handle.isCurrentlyGlowing) 0x40 else 0
        val glowColor = handle.teamColor.takeIf { it != 0xFFFFFF } ?: -1

        for (player in tracking) {
            val viewer = cart.viewers.getOrPut(player.uniqueId) { Viewer(player.uniqueId) }
            val packets = ArrayList<Packet<in ClientGamePacketListener>>()
            draw(cart, viewer, player, seat, transformation, brightness, flags, glowColor, packets)
            send(player, packets)
        }
    }

    /**
     * The renderer's pose of the body as the display's transformation: the display is drawn at
     * `T(pos) · rotY(-yaw) · M · rotY(180°) · model`, the renderer at `T(pos) · P · S(-1,-1,1) · model` and the model
     * is baked with the `S`, so `M = P · rotY(-180°)`. The display keeps a yaw of 0.
     */
    private fun pose(handle: AbstractMinecart): Matrix4f {
        val behavior = handle.behavior
        var yaw = handle.yRot
        var pitch = handle.xRot
        var dx = 0.0
        var dy = 0.0
        var dz = 0.0
        if (behavior is OldMinecartBehavior) {
            // oldExtractState: the rail under the cart decides where and how it sits
            val x = handle.x
            val y = handle.y
            val z = handle.z
            val onRail = behavior.getPos(x, y, z)
            if (onRail != null) {
                val front = behavior.getPosOffs(x, y, z, 0.3) ?: onRail
                val back = behavior.getPosOffs(x, y, z, -0.3) ?: onRail
                dx = onRail.x - x
                dy = (front.y + back.y) / 2.0 - y
                dz = onRail.z - z
                // oldRender: the heading along the rail, the pitch from its slope
                val along = back.add(-front.x, -front.y, -front.z)
                if (along.length() != 0.0) {
                    val unit = along.normalize()
                    yaw = (Math.atan2(unit.z, unit.x) * 180.0 / Math.PI).toFloat()
                    pitch = (Math.atan(unit.y) * 73.0).toFloat()
                }
            }
        }
        return CartGeometry.transform(
            CartGeometry.Pose(
                yaw, pitch, dx, dy, dz,
                hurtTime = handle.hurtTime.toFloat(), damageTime = maxOf(handle.damage, 0f), hurtDir = handle.hurtDir,
                newRender = behavior is NewMinecartBehavior
            )
        )
    }

    /** `EntityRenderer.getPackedLightCoords`: the light at the cart's eyes. */
    private fun brightnessOf(handle: AbstractMinecart): Int {
        val pos = net.minecraft.core.BlockPos.containing(handle.eyePosition)
        val level = handle.level()
        val block = if (handle.isOnFire) 15 else level.getBrightness(LightLayer.BLOCK, pos)
        return Brightness(block, level.getBrightness(LightLayer.SKY, pos)).pack()
    }

    private fun draw(
        cart: Cart,
        viewer: Viewer,
        player: Player,
        seat: Vec3,
        transformation: Transformation,
        brightness: Int,
        flags: Byte,
        glowColor: Int,
        packets: MutableList<Packet<in ClientGamePacketListener>>
    ) {
        val handle = cart.handle
        val riders = handle.passengers.map { it.id }

        if (!viewer.spawned) {
            viewer.spawned = true
            val at = handle.position().add(seat)
            packets += ClientboundAddEntityPacket(
                cart.id, cart.uuid, at.x, at.y, at.z, 0f, 0f,
                EntityTypes.ITEM_DISPLAY, 0, Vec3.ZERO, 0.0
            )
            packets += ClientboundSetEntityDataPacket(
                cart.id, listOf(
                    SynchedEntityData.DataValue.create(Data.ITEM, cart.item),
                    SynchedEntityData.DataValue.create(Data.DURATION, 1),
                    SynchedEntityData.DataValue.create(Data.VIEW_RANGE, viewRange(handle))
                )
            )
        }

        if (viewer.riders != riders || viewer.resend || ticks % RESEND_PERIOD == 0L) {
            viewer.riders = riders
            viewer.resend = false
            packets += passengers(handle.id, (riders + cart.id).toIntArray())
        }

        val values = ArrayList<SynchedEntityData.DataValue<*>>(8)
        if (viewer.sent != transformation) {
            viewer.sent = transformation
            values += SynchedEntityData.DataValue.create(Data.START, 0)
            values += SynchedEntityData.DataValue.create(Data.TRANSLATION, Vector3f(transformation.translation()))
            values += SynchedEntityData.DataValue.create(Data.LEFT, org.joml.Quaternionf(transformation.leftRotation()))
            values += SynchedEntityData.DataValue.create(Data.SCALE, Vector3f(transformation.scale()))
            values += SynchedEntityData.DataValue.create(Data.RIGHT, org.joml.Quaternionf(transformation.rightRotation()))
        }
        if (viewer.brightness != brightness) values += SynchedEntityData.DataValue.create(Data.BRIGHTNESS, brightness)
        if (viewer.flags != flags) values += SynchedEntityData.DataValue.create(Data.FLAGS, flags)
        if (viewer.glowColor != glowColor) values += SynchedEntityData.DataValue.create(Data.GLOW_COLOR, glowColor)
        viewer.brightness = brightness
        viewer.flags = flags
        viewer.glowColor = glowColor
        if (values.isNotEmpty()) packets += ClientboundSetEntityDataPacket(cart.id, values)
    }

    /** `Entity.shouldRenderAtSqrDistance`: the cart is drawn as far as its bounding box's size times 64. */
    private fun viewRange(handle: AbstractMinecart): Float {
        val size = handle.boundingBox.size
        return (if (size.isNaN()) 1.0 else size).toFloat()
    }

    /** A detached item display standing in for ours wherever the game asks about a passenger. */
    private fun scratch(cart: Cart): Display.ItemDisplay =
        scratch.getOrPut(cart.entity.world.uid) {
            EntityTypes.ITEM_DISPLAY.create(cart.handle.level(), EntitySpawnReason.LOAD)!!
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

    private fun despawn(cart: Cart, viewer: Viewer) {
        if (!viewer.spawned) return
        viewer.spawned = false
        val player = Bukkit.getPlayer(viewer.id) ?: return
        send(player, listOf(ClientboundRemoveEntitiesPacket(cart.id)))
    }

    private fun send(player: Player, packets: List<Packet<in ClientGamePacketListener>>) {
        if (packets.isEmpty()) return
        val packet: Packet<in ClientGamePacketListener> = if (packets.size == 1) packets[0] else ClientboundBundlePacket(packets)
        (player as? CraftPlayer)?.handle?.connection?.send(packet)
    }
}
