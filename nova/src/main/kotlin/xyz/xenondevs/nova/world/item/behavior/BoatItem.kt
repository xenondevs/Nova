package xyz.xenondevs.nova.world.item.behavior

import xyz.xenondevs.nova.world.vehicle.vessel.VesselType
import xyz.xenondevs.nova.world.vehicle.vessel.Vessels
import net.minecraft.world.entity.EntitySelector
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType as NmsEntityType
import net.minecraft.world.entity.vehicle.boat.AbstractBoat
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.bukkit.GameMode
import org.bukkit.craftbukkit.entity.CraftEntityType
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.ItemUse
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction
import xyz.xenondevs.nova.world.item.behavior.ItemBehavior

/**
 * An item that places a boat, as vanilla's `BoatItem` does: the real NMS boat is created, turned to the player and
 * checked for room before it is added to the world (Bukkit's generic spawn path allows invalid placements and uses
 * an artificial water-surface offset).
 *
 * The boat remembers the item that placed it ([BoatDrops]): breaking it gives that item back, picking it gives it.
 *
 * @property vessel the custom boat type this item places, or null for a plain vanilla boat
 * @property chest whether it places the chest variant of [vessel]
 */
class BoatItem private constructor(
    private val entityType: EntityType,
    val vessel: VesselType?,
    val chest: Boolean
) : ItemBehavior {

    /** Places a vanilla boat of [entityType], e.g. `EntityType.OAK_BOAT`. */
    constructor(entityType: EntityType) : this(entityType, null, false)

    /**
     * Places a boat of [type]: its host type ([VesselType.host]), or with [chest] the chest variant
     * ([VesselType.chestHost], which needs the type to have a chest texture).
     */
    @JvmOverloads
    constructor(type: VesselType, chest: Boolean = false) : this(
        if (chest) requireNotNull(type.chestHost) { "${type.id.asString()} has no chest texture, so no chest variant" } else type.host,
        type,
        chest
    )

    /** Called by the registry with the id of the item this behaviour belongs to. */
    internal fun registerItem(id: net.kyori.adventure.key.Key) {
        byItem.putIfAbsent(id, this)
    }

    companion object {

        private val byItem = HashMap<net.kyori.adventure.key.Key, BoatItem>()

        /** The behaviour of the item [stack] is, when it is a boat item registered through the engine. */
        internal fun of(stack: ItemStack): BoatItem? {
            if (stack.isEmpty) return null
            val id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(CraftItemStack.asNMSCopy(stack).item)
            return byItem[net.kyori.adventure.key.Key.key(id.namespace, id.path)]
        }
    }

    override fun use(itemStack: ItemStack, ctx: Context<ItemUse>): InteractionResult {
        val player = ctx[ItemUse.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val craftPlayer = player as? CraftPlayer ?: return InteractionResult.Fail
        val level = craftPlayer.handle.level()
        val range = craftPlayer.handle.blockInteractionRange()

        val hit = level.clip(
            ClipContext(
                craftPlayer.handle.eyePosition,
                craftPlayer.handle.eyePosition.add(
                    craftPlayer.handle.getViewVector(1.0f).scale(range)
                ),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY,
                craftPlayer.handle
            )
        )
        if (hit.type == HitResult.Type.MISS) return InteractionResult.Pass

        val view = craftPlayer.handle.getViewVector(1.0f)
        val entities = level.getEntities(
            craftPlayer.handle,
            craftPlayer.handle.boundingBox.expandTowards(view.scale(range)).inflate(1.0),
            EntitySelector.CAN_BE_PICKED
        )
        if (entities.any { it.boundingBox.inflate(it.pickRadius.toDouble()).contains(craftPlayer.handle.eyePosition) }) {
            return InteractionResult.Pass
        }

        if (hit.type != HitResult.Type.BLOCK) return InteractionResult.Pass

        val boat = createBoat(level, hit.location, itemStack, craftPlayer)
            ?: return InteractionResult.Fail

        boat.setYRot(craftPlayer.handle.yRot)
        if (!level.noCollision(boat, boat.boundingBox)) return InteractionResult.Fail

        // the boat remembers which item placed it, so breaking it gives that item back ([BoatDrops])
        BoatDrops.remember(boat.bukkitEntity, itemStack)
        // and, for a custom type, what it is drawn as ([Vessels])
        vessel?.let { Vessels.mark(boat.bukkitEntity, it) }
        if (!level.isClientSide) {
            level.addFreshEntity(boat)
            level.gameEvent(craftPlayer.handle, GameEvent.ENTITY_PLACE, hit.location)
        }
        // the client cannot predict a custom item's use, so it plays no swing of its own; the
        // swing is sent here, the way a vanilla item's use has it
        craftPlayer.swingMainHand()

        return if (player.gameMode == GameMode.CREATIVE) {
            InteractionResult.Success()
        } else {
            InteractionResult.Success(action = ItemAction.Consume())
        }
    }

    private fun createBoat(
        level: net.minecraft.world.level.Level,
        location: Vec3,
        itemStack: ItemStack,
        player: CraftPlayer
    ): AbstractBoat? {
        val nmsType: NmsEntityType<out AbstractBoat> =
            CraftEntityType.bukkitToMinecraft(entityType) as NmsEntityType<out AbstractBoat>
        val boat: AbstractBoat = nmsType.create(level, EntitySpawnReason.SPAWN_ITEM_USE) ?: return null
        boat.setInitialPos(location.x, location.y, location.z)
        NmsEntityType.createDefaultStackConfig<AbstractBoat>(
            level as? net.minecraft.server.level.ServerLevel ?: return boat,
            CraftItemStack.asNMSCopy(itemStack),
            player.handle
        ).apply(boat)
        return boat
    }
}
