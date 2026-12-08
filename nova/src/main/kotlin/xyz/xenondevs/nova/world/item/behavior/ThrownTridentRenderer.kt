package xyz.xenondevs.nova.world.item.behavior

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.key.Key
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.craftbukkit.entity.CraftTrident
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.entity.Trident
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityRemoveEvent
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerPickupArrowEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.joml.Matrix4f
import xyz.xenondevs.nova.Nova
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.network.send
import xyz.xenondevs.nova.packetentity.PacketItemDisplay
import xyz.xenondevs.nova.packetentity.packetItemDisplay
import xyz.xenondevs.nova.packetentity.transform
import xyz.xenondevs.nova.util.novaKey
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.runTask
import xyz.xenondevs.nova.util.runTaskTimer
import java.util.*
import kotlin.random.Random

private val THROWN_TRIDENT_KEY = novaKey("thrown_trident")
private val THROWN_MODEL_KEY = novaKey("thrown_trident_model")
private val THROWN_SCALE_KEY = novaKey("thrown_trident_scale")

/**
 * Displays the model of thrown [Trident] behaviors.
 *
 * The client draws every thrown trident with `ThrownTridentRenderer`, which ignores the item and always uses
 * `entity/trident/trident.png`. The vanilla entity is therefore never shown to any client, and a packet item display draws the item's
 * model in its place. Physics, damage, enchantments, sounds, despawning and picking up stay on the real entity.
 *
 * ## The pose
 *
 * `ThrownTridentRenderer.submit` turns the model by `Y(yRot - 90)` and then `Z(xRot + 90)`. The display carries that
 * rotation in its transformation, which is rewritten whenever the trident turns and interpolated over one tick, as the client
 * does with `yRotO` and `xRotO`. The position follows with a one-tick teleport interpolation.
 *
 * The flight model follows the convention of the 3D trident item models of vanilla-style packs: `TridentModel` at half scale, the prongs pointing to `+y`,
 * the pole on the `x = z = 8` axis, and the point where the pole meets the base (the origin of `TridentModel`) at `y = 8`.
 * The display scales it by 2.
 *
 * ## Picking up
 *
 * `AbstractArrow.playerTouch` sends a take-item packet for the (hidden) vanilla entity. The same packet is sent for the
 * display, so that the client plays vanilla's pickup animation on the model that is actually visible.
 */
@Suppress("UnstableApiUsage")
internal object ThrownTridentRenderer : Listener {

    private const val SCALE = 2f

    private class Flight(
        val entityId: Int,
        val uuid: UUID,
        val ownerId: UUID?,
        val visual: ItemStack,
        val modelKey: Key?,
        val scale: Float = 1f
    ) {
        var display: PacketItemDisplay? = null
        var lastYRot = Float.NaN
        var lastXRot = Float.NaN
        var removed = false
        var pickupTarget: UUID? = null
        var pickupTick = -1
    }

    private val flights = HashMap<Int, Flight>()

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    private fun init() {
        registerEvents()
        for (world in Bukkit.getWorlds()) {
            for (entity in world.entities) {
                (entity as? Trident)?.let { track(it, null) }
            }
        }
        runTaskTimer(0, 1, ::tick)
    }

    @DisableFun
    private fun disable() {
        for (flight in flights.values)
            flight.display?.despawn()
        flights.clear()
    }

    //<editor-fold desc="launch" defaultstate="collapsed">
    /**
     * Marks the [trident] as one of ours and hides it from all clients. Called before it enters the world.
     */
    fun prepare(trident: Trident, modelKey: Key?, scale: Float = 1f) {
        trident.persistentDataContainer.set(THROWN_TRIDENT_KEY, PersistentDataType.BYTE, 1)
        if (modelKey != null)
            trident.persistentDataContainer.set(THROWN_MODEL_KEY, PersistentDataType.STRING, modelKey.asString())
        if (scale != 1f)
            trident.persistentDataContainer.set(THROWN_SCALE_KEY, PersistentDataType.FLOAT, scale)
        trident.isVisibleByDefault = false
    }

    /**
     * Forgets the [trident] after its launch was refused.
     */
    fun forget(trident: Trident) {
        flights.remove(trident.entityId)?.display?.despawn()
    }

    /**
     * Displays the [trident] at once, in the tick it was launched in.
     */
    fun launched(trident: Trident, visual: ItemStack) {
        val flight = track(trident, visual) ?: return
        sync(trident, flight)
    }
    //</editor-fold>

    //<editor-fold desc="tracking" defaultstate="collapsed">
    private fun isOurs(entity: Entity) = entity.persistentDataContainer.has(THROWN_TRIDENT_KEY, PersistentDataType.BYTE)

    private fun flightOf(entity: Entity): Flight? {
        val flight = flights[entity.entityId] ?: return null
        return if (flight.uuid == entity.uniqueId) flight else null
    }

    private fun track(trident: Trident, visual: ItemStack?): Flight? {
        if (!isOurs(trident))
            return null

        hide(trident)
        flightOf(trident)?.let { return it }

        val modelKey = trident.persistentDataContainer
            .get(THROWN_MODEL_KEY, PersistentDataType.STRING)
            ?.let { runCatching { Key.key(it) }.getOrNull() }
        val scale = trident.persistentDataContainer.get(THROWN_SCALE_KEY, PersistentDataType.FLOAT) ?: 1f
        val flight = Flight(
            trident.entityId, trident.uniqueId, trident.ownerUniqueId,
            (visual ?: trident.itemStack).asOne(), modelKey, scale
        )
        flights[flight.entityId] = flight
        return flight
    }

    // a trident that was loaded from disk or added in another way
    @EventHandler(priority = EventPriority.LOWEST)
    private fun handleAdd(event: EntityAddToWorldEvent) {
        (event.entity as? Trident)?.let { track(it, null) }
    }

    @EventHandler
    private fun handleLoad(event: EntitiesLoadEvent) {
        for (entity in event.entities) {
            (entity as? Trident)?.let { track(it, null) }
        }
    }
    //</editor-fold>

    //<editor-fold desc="hiding the vanilla entity" defaultstate="collapsed">
    private fun hide(trident: Trident) {
        trident.isVisibleByDefault = false
        for (viewer in Bukkit.getOnlinePlayers()) {
            hide(trident, viewer)
        }
    }

    private fun hide(trident: Trident, viewer: Player) {
        if (viewer.isOnline && viewer.canSee(trident))
            viewer.hideEntity(Nova, trident)
    }

    @EventHandler
    private fun handleJoin(event: PlayerJoinEvent) = reconcile(event.player)

    @EventHandler
    private fun handleWorldChange(event: PlayerChangedWorldEvent) = reconcile(event.player)

    private fun reconcile(player: Player) {
        runTask {
            if (!player.isOnline)
                return@runTask

            for (flight in flights.values) {
                (Bukkit.getEntity(flight.uuid) as? Trident)?.let { hide(it, player) }
            }
        }
    }
    //</editor-fold>

    //<editor-fold desc="pickup and removal" defaultstate="collapsed">
    // only a candidate: a cancelled event or a failed transfer is not a pickup
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private fun handlePickup(event: PlayerPickupArrowEvent) {
        val flight = flightOf(event.arrow) ?: return
        flight.pickupTarget = event.player.uniqueId
        flight.pickupTick = Bukkit.getCurrentTick()
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private fun handleRemove(event: EntityRemoveEvent) {
        val trident = event.entity as? Trident ?: return
        val flight = flightOf(trident) ?: return
        flights.remove(flight.entityId)
        flight.removed = true

        val display = flight.display
        flight.display = null
        if (display == null)
            return

        if (event.cause == EntityRemoveEvent.Cause.PICKUP) {
            val collector = collector(flight, trident)
            if (collector != null) {
                playTakeAnimation(display, trident.location, collector)
                // the client removes the entity itself and animates a copy for three ticks
                runTask { display.despawn() }
                return
            }
        }

        // unloaded, despawned, killed: no fabricated animation
        display.despawn()
    }

    // the removal can be announced here first; the decision is left to handleRemove
    @EventHandler(priority = EventPriority.MONITOR)
    private fun handleRemoveFromWorld(event: EntityRemoveFromWorldEvent) {
        val trident = event.entity as? Trident ?: return
        val flight = flightOf(trident) ?: return
        runTask {
            if (flight.removed)
                return@runTask

            flights.remove(flight.entityId)
            flight.display?.despawn()
            flight.display = null
        }
    }

    private fun collector(flight: Flight, carrier: Trident): Player? {
        val target = flight.pickupTarget
        if (target != null && flight.pickupTick == Bukkit.getCurrentTick())
            Bukkit.getPlayer(target)?.let { return it }

        // ThrownTrident.playerTouch only lets the owner pick it up (or anyone, if there is no owner)
        flight.ownerId?.let { owner -> Bukkit.getPlayer(owner)?.let { return it } }

        var nearest: Player? = null
        var best = Double.MAX_VALUE
        val creativeOnly = carrier.pickupStatus == AbstractArrow.PickupStatus.CREATIVE_ONLY
        for (candidate in carrier.world.players) {
            if (candidate.gameMode == GameMode.SPECTATOR)
                continue
            if (creativeOnly && candidate.gameMode != GameMode.CREATIVE)
                continue
            if (!candidate.boundingBox.expand(1.0, 0.5, 1.0).overlaps(carrier.boundingBox))
                continue

            val distance = candidate.location.distanceSquared(carrier.location)
            if (distance < best) {
                best = distance
                nearest = candidate
            }
        }
        return nearest
    }

    // vanilla's take-item packet, naming the visible display instead of the hidden trident
    private fun playTakeAnimation(display: PacketItemDisplay, at: Location, player: Player) {
        val packet = ClientboundTakeItemEntityPacket(display.id, player.entityId, 1)
        for (viewer in at.world.players) {
            if (viewer.location.distanceSquared(at) < VIEW_DISTANCE_SQUARED || viewer == player)
                viewer.send(packet)
        }

        // 26.3's LivingEntity.take plays no sound any more, and the take packet names an entity that clients have never seen
        at.world.playSound(
            player.location, Sound.ENTITY_ITEM_PICKUP, SoundCategory.PLAYERS,
            0.2f, (Random.nextFloat() - Random.nextFloat()) * 0.7f + 0.6f
        )
    }
    //</editor-fold>

    //<editor-fold desc="the display" defaultstate="collapsed">
    private fun tick() {
        for (flight in flights.values.toList()) {
            val trident = Bukkit.getEntity(flight.uuid) as? Trident
            if (trident == null) {
                flights.remove(flight.entityId)
                flight.display?.despawn()
                flight.display = null
                continue
            }
            if (!trident.isValid || trident.isDead)
                continue

            sync(trident, flight)
            bubbles(trident)
        }
    }

    /**
     * `AbstractArrow.tick` draws four bubbles per tick on the client while the arrow flies through water.
     * Clients never have the trident, so they are sent from here, with the same position and velocity.
     */
    private fun bubbles(trident: Trident) {
        val handle = (trident as CraftTrident).handle
        if (handle.isInGround || !handle.isInWater)
            return

        val v = handle.deltaMovement
        // the client spawns them at the position before this tick's move
        val x = handle.x - v.x - v.x * 0.25
        val y = handle.y - v.y - v.y * 0.25
        val z = handle.z - v.z - v.z * 0.25
        repeat(4) { trident.world.spawnParticle(Particle.BUBBLE, x, y, z, 0, v.x, v.y, v.z, 1.0) }
    }

    private fun sync(trident: Trident, flight: Flight) {
        val handle = (trident as CraftTrident).handle
        val yRot = handle.yRot
        val xRot = handle.xRot
        val at = Location(trident.world, handle.x, handle.y, handle.z, 0f, 0f)

        val display = flight.display
        if (display != null) {
            display.location = at
            if (yRot != flight.lastYRot || xRot != flight.lastXRot) {
                flight.lastYRot = yRot
                flight.lastXRot = xRot
                display.metadata.transform = flightTransform(yRot, xRot, flight.scale)
            }
            return
        }

        // an item display resolves an item definition; the trident's own definition usually selects on the display context
        // and would show the flat sprite, so the definition of the flight model is used if there is one
        val shown = flight.visual.clone().apply {
            if (flight.modelKey != null)
                setData(DataComponentTypes.ITEM_MODEL, flight.modelKey)
        }
        flight.lastYRot = yRot
        flight.lastXRot = xRot
        flight.display = packetItemDisplay {
            location by at
            metadata {
                itemStack by shown
                transform by flightTransform(yRot, xRot, flight.scale)
                transformationInterpolationDuration by 1
                posRotInterpolationDuration by 1
                viewRange by 4f
                shadowRadius by 0f
                shadowStrength by 0f
            }
        }.apply { spawn() }
    }

    // Y(yRot - 90) * Z(xRot - 90) of ThrownTridentRenderer, scaled
    private fun flightTransform(yRot: Float, xRot: Float, scale: Float): Matrix4f =
        Matrix4f()
            .rotateY(Math.toRadians(yRot - 90.0).toFloat())
            .rotateZ(Math.toRadians(xRot - 90.0).toFloat())
            .scale(SCALE * scale)
    //</editor-fold>

    private const val VIEW_DISTANCE_SQUARED = 64.0 * 64.0

}
