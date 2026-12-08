package xyz.xenondevs.nova.world.block.host.nova

import org.bukkit.Bukkit
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.block.data.CraftBlockData
import org.bukkit.entity.FallingBlock
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import java.util.UUID

/**
 * The one part of concrete powder that lives in `FallingBlockEntity` rather than in the block: a falling concrete
 * powder stops in the first water it enters (or, faster than one block per tick, the first water source on its
 * path) and lands there, so it turns solid at the surface instead of sinking. The game only does that for
 * `ConcretePowderBlock`, so a falling Nova block with [NovaCubes.Solidifies] is watched here and landed the same way.
 *
 * The check runs at the start of each tick on where the entity ended the previous one, which is where the game makes
 * it in that tick's end; the block appears one tick later than in vanilla, nothing else differs.
 */
internal object NovaFallingWater : Listener {

    private class Watched(val entity: FallingBlock, var from: Location)

    private val watched = HashMap<UUID, Watched>()

    /** The lift-off of a falling cube (fired before the entity is in the world). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun liftOff(event: EntityChangeBlockEvent) {
        val entity = event.entity as? FallingBlock ?: return
        if (watched.containsKey(entity.uniqueId)) return
        if (!solidifies(event.block.blockData)) return
        watched[entity.uniqueId] = Watched(entity, event.block.location.add(0.5, 0.0, 0.5))
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun loaded(event: EntitiesLoadEvent) {
        for (entity in event.entities) if (entity is FallingBlock) watch(entity)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun unloaded(event: EntitiesUnloadEvent) {
        for (entity in event.entities) watched.remove(entity.uniqueId)
    }

    fun watchLoaded() {
        for (world in Bukkit.getWorlds()) world.getEntitiesByClass(FallingBlock::class.java).forEach(::watch)
    }

    fun watch(entity: FallingBlock) {
        if (entity.isValid && solidifies(entity.blockData)) watched.putIfAbsent(entity.uniqueId, Watched(entity, entity.location))
    }

    private fun solidifies(data: org.bukkit.block.data.BlockData): Boolean = NovaCubes.specOf(data)?.solidifiesInto != null

    /** Called every tick by the runtime. */
    fun tick() {
        if (watched.isEmpty()) return
        val iterator = watched.values.iterator()
        while (iterator.hasNext()) {
            val watch = iterator.next()
            val entity = watch.entity
            if (!entity.isValid || entity.isDead) {
                iterator.remove()
                continue
            }
            val from = watch.from
            val now = entity.location
            watch.from = now
            if (entity.ticksLived <= 0) continue
            val target = stuckIn(entity, from, now) ?: continue
            iterator.remove()
            land(entity, target)
        }
    }

    /** The water cell the entity is stuck in, as `FallingBlockEntity.tick` computes `isStuckInWater`. */
    private fun stuckIn(entity: FallingBlock, from: Location, now: Location): Block? {
        val world = entity.world
        var cell = world.getBlockAt(now.blockX, now.blockY, now.blockZ)
        var stuck = isWater(cell)
        if (entity.velocity.lengthSquared() > 1.0 && from.world == world) {
            val path = now.toVector().subtract(from.toVector())
            val length = path.length()
            if (length > 1.0E-7) {
                val hit = world.rayTraceBlocks(from, path.normalize(), length, FluidCollisionMode.SOURCE_ONLY, false)?.hitBlock
                if (hit != null && isWater(hit)) {
                    cell = hit
                    stuck = true
                }
            }
        }
        return cell.takeIf { stuck }
    }

    private fun isWater(block: Block): Boolean =
        NovaCubes.Solidifies.canSolidify((block.blockData as CraftBlockData).state)

    /** The landing branch of `FallingBlockEntity.tick` for a block stuck in water. */
    private fun land(entity: FallingBlock, cell: Block) {
        val level = (cell.world as CraftWorld).handle
        val pos = net.minecraft.core.BlockPos(cell.x, cell.y, cell.z)
        val current = level.getBlockState(pos)
        if (current.`is`(net.minecraft.world.level.block.Blocks.MOVING_PISTON)) return
        val nms = (entity as org.bukkit.craftbukkit.entity.CraftFallingBlock).handle
        entity.velocity = entity.velocity.multiply(org.bukkit.util.Vector(0.7, -0.5, 0.7))
        if (nms.cancelDrop) {
            entity.remove()
            return
        }
        val mayReplace = current.canBeReplaced(
            net.minecraft.world.item.context.DirectionalPlaceContext(
                level, pos, net.minecraft.core.Direction.DOWN, net.minecraft.world.item.ItemStack.EMPTY, net.minecraft.core.Direction.UP
            )
        )
        val state = nms.blockState
        if (!mayReplace || !state.canSurvive(level, pos)) return
        if (!org.bukkit.craftbukkit.event.CraftEventFactory.callEntityChangeBlockEvent(nms, pos, state)) {
            entity.remove()
            return
        }
        if (level.setBlockAndUpdate(pos, state)) {
            entity.remove()
            // Fallable.onLand: the replaced block held water, so the block turns solid at once
            val spec = NovaCubes.specOf(entity.blockData) ?: return
            NovaCubes.Solidifies(spec.id, spec.solidifiesInto ?: return).form(cell)
        }
    }

    fun clear() = watched.clear()
}
