package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.CustomBlocks
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.display.Pieces
import xyz.xenondevs.nova.world.block.host.display.Rotations
import xyz.xenondevs.nova.world.block.host.model.VanillaStates
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockType
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Waterlogged
import xyz.xenondevs.nova.world.block.blockType
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.LivingEntity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.util.BoundingBox
import org.bukkit.event.entity.EntityDropItemEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import xyz.xenondevs.nova.util.runTask
import java.util.UUID

/**
 * Falling custom blocks, written for this engine (nothing of Nova's own falling-block code is used).
 *
 * Two kinds exist, told apart by [BlockShape.Gravity]:
 *  - `NATIVE`: the host is a real anvil, dragon egg, scaffolding or pointed dripstone and the game makes
 *    it fall by itself. The engine only carries the identity from the cell to the falling entity and back.
 *  - `MANUAL`: the host is an inert barrier. When the cell below is free the engine turns the cell into a
 *    falling block entity itself (sand, gravel, concrete powder).
 *
 * A falling entity wears the hidden host, so it would be invisible; the model rides it as a passenger
 * `ItemDisplay`. What this class guarantees on top of the naive version:
 *  - the identity lives on the falling entity's persistent data, so a block that was in the air during a
 *    restart or a chunk unload still lands as the same custom block and gets its model back;
 *  - a falling entity that vanishes without any event (`/kill`, the void, a despawn) never leaves a
 *    floating model behind: a sweep every few ticks removes the models of invalid entities;
 *  - concrete powder: a block with [BlockSpec.solidifiesInto] turns solid when water touches it or when
 *    it lands in water;
 *  - a teleporting dragon egg takes its identity along.
 */
internal object GravityListener : Listener {

    private class Falling(val spec: BlockSpec, val age: Int, val startY: Double, val models: MutableList<ItemDisplay> = ArrayList())

    private val falling = HashMap<UUID, Falling>()
    private val DEBUG = System.getProperty("nova.host.debug") != null

    private val SPEC_KEY = NamespacedKey("nova", "fall_spec")
    private val AGE_KEY = NamespacedKey("nova", "fall_age")

    // -- the game's own falling (native shapes, and the landing of both kinds) ----------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun change(event: EntityChangeBlockEvent) {
        val entity = event.entity as? FallingBlock ?: return
        val owner = falling.remove(entity.uniqueId)
        if (DEBUG) LOGGER.info("gravity: change ${event.block.blockType.key().asString()} at ${event.block.x},${event.block.y},${event.block.z} -> ${event.blockData.blockType.key().asString()}, owner=${owner?.spec?.id?.asString()}, cell=${BlockStore[event.block]?.spec?.id?.asString()}")
        if (owner == null) {
            // not ours yet: lift-off of a block the game makes fall (it fires before the entity exists)
            val entry = BlockStore[event.block] ?: return
            if (entry.spec.shape.gravity == BlockShape.Gravity.NONE) return
            BlockStore.remove(event.block)
            // the entity is added to the world only after this event, so its model can be put on it one tick later;
            // until then (and until the model has reached the clients) the cell keeps its own display
            DisplayManager.release(event.block, LIFT_OFF_COVER_TICKS, always = true)
            adopt(entity, entry.spec, entry.age, later = true)
            Refresh.around(event.block)
            return
        }
        val block = event.block
        if (owner.spec.shape == BlockShape.ANVIL) hurtBelow(block, owner.startY - block.y)
        val intoWater = block.blockType == BlockType.WATER || (block.blockData as? Waterlogged)?.isWaterlogged == true
        // the block is placed after this event returns. The riding model stays where it is until then: the client
        // leaves a passenger where it last drew it when its vehicle goes, so the block keeps showing; the cell is
        // drawn first and the model taken away after it in the same tick, so the block never blinks on landing
        val models = owner.models.toList()
        runTask {
            if (block.blockType in owner.spec.hostPlaced) {
                BlockStore.put(block, BlockStore.Entry(owner.spec, owner.age))
                Refresh.now(block)
                Refresh.around(block)
            }
            models.forEach { it.remove() }
            if (BlockStore[block]?.spec === owner.spec && block.blockType in owner.spec.hostPlaced) {
                if (intoWater && owner.spec.solidifiesInto != null) solidify(block, owner.spec) else check(block)
            }
        }
    }

    /** What a falling anvil does to whoever is under it: the game's `ceil(fall - 1) * 2`, at most 40. */
    private fun hurtBelow(block: Block, fall: Double) {
        val steps = Math.ceil(fall - 1.0)
        if (steps < 0) return
        val amount = minOf(Math.floor(steps * 2.0), 40.0)
        if (amount <= 0.0) return
        val source = DamageSource.builder(DamageType.FALLING_ANVIL).build()
        for (victim in block.world.getNearbyEntities(BoundingBox.of(block)).filterIsInstance<LivingEntity>()) victim.damage(amount, source)
    }

    /**
     * Using a custom anvil wears it down exactly like vanilla: the wear steps the host through
     * `ANVIL -> CHIPPED_ANVIL -> DAMAGED_ANVIL`, and all three are the anvil family's own hosts,
     * so the identity stays and the display follows the stage (`_chipped`/`_damaged` models,
     * generated from vanilla's damaged geometry when the addon does not author them).
     */

    /** A falling block that cannot land breaks into an item: give back the block's own item. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun drop(event: EntityDropItemEvent) {
        val entity = event.entity as? FallingBlock ?: return
        val owner = falling.remove(entity.uniqueId) ?: return
        if (DEBUG) LOGGER.info("gravity: drop of ${owner.spec.id.asString()}")
        owner.models.forEach { it.remove() }
        event.isCancelled = true
        val spec = owner.spec
        val stacks = if (spec.dropsSelf) listOf(spec.createItemStack()) else spec.drops?.invoke(owner.age).orEmpty()
        for (stack in stacks) entity.world.dropItemNaturally(entity.location, stack)
    }

    /** A dragon egg teleports by moving its block: the identity follows. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun teleport(event: BlockFromToEvent) {
        val from = event.block
        if (from.blockType != BlockType.DRAGON_EGG) return
        val entry = BlockStore[from] ?: return
        val to = event.toBlock
        BlockStore.remove(from)
        DisplayManager.clear(from)
        runTask {
            if (to.world.isChunkLoaded(to.x shr 4, to.z shr 4) && to.blockType == BlockType.DRAGON_EGG) {
                BlockStore.put(to, entry)
                Refresh.now(to)
            }
            Refresh.around(from)
            check(to)
        }
    }

    // -- persistence ----------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    fun loaded(event: EntitiesLoadEvent) {
        val entities = event.entities.filterIsInstance<FallingBlock>()
        if (entities.isEmpty()) return
        runTask { entities.forEach(::readopt) }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun unloaded(event: EntitiesUnloadEvent) {
        for (entity in event.entities) {
            if (entity !is FallingBlock) continue
            falling.remove(entity.uniqueId)?.models?.forEach { it.remove() }
        }
    }

    /** Picks up falling entities that carry an identity but have no model (after a restart or a reload). */
    fun readoptAll() {
        for (world in Bukkit.getWorlds()) world.getEntitiesByClass(FallingBlock::class.java).forEach(::readopt)
    }

    private fun readopt(entity: FallingBlock) {
        if (!entity.isValid || entity.uniqueId in falling) return
        val data = entity.persistentDataContainer
        val id = data.get(SPEC_KEY, PersistentDataType.STRING) ?: return
        val spec = BlockRegistry[Key.key(id)] ?: return
        adopt(entity, spec, data.get(AGE_KEY, PersistentDataType.INTEGER) ?: 0)
    }

    // -- manual gravity -------------------------------------------------------------------------------

    /** Called whenever the world around a cell changed. Starts the fall of an unsupported MANUAL block, asks the game to look at a NATIVE one. */
    fun check(block: Block) {
        val entry = BlockStore[block] ?: return
        val spec = entry.spec
        if (block.blockType !in spec.hostPlaced) return
        if (spec.shape.gravity == BlockShape.Gravity.NATIVE) {
            // the game makes these fall itself, from the host block's own scheduled tick. A block placed through the
            // API (physics off) or by a world edit never got that tick, so it is asked for here; if the block is
            // supported the tick does nothing
            val state = (block.blockData as org.bukkit.craftbukkit.block.data.CraftBlockData).state
            (block.world as org.bukkit.craftbukkit.CraftWorld).handle
                .scheduleTick(net.minecraft.core.BlockPos(block.x, block.y, block.z), state.block, 2)
            return
        }
        if (spec.shape.gravity != BlockShape.Gravity.MANUAL) return
        if (spec.solidifiesInto != null && touchesWater(block)) {
            solidify(block, spec)
            return
        }
        if (!canFallInto(block.getRelative(BlockFace.DOWN))) return
        // FallingBlockEntity.fall: the cell becomes what its fluid leaves behind (water for a waterlogged host),
        // with updates, and the entity starts from the block's own state. No break particles or sound: nothing broke
        val data = block.blockData
        val leftover = if ((data as? Waterlogged)?.isWaterlogged == true) BlockType.WATER else BlockType.AIR
        BlockStore.remove(block)
        DisplayManager.release(block, LIFT_OFF_COVER_TICKS, always = true)
        val entity = block.world.spawnFallingBlock(block.location.add(0.5, 0.0, 0.5), data)
        entity.dropItem = true
        entity.setHurtEntities(false)
        block.setBlockData(leftover.createBlockData(), true)
        Refresh.around(block)
        adopt(entity, spec, entry.age, later = false)
    }

    /** Concrete powder: water on any side but below, like the game's own. */
    private fun touchesWater(block: Block): Boolean = FACES.any { face ->
        val side = block.getRelative(face)
        side.blockType == BlockType.WATER || (side.blockData as? Waterlogged)?.isWaterlogged == true
    }

    private fun solidify(block: Block, spec: BlockSpec) {
        val target = spec.solidifiesInto?.let { CustomBlocks.spec(it) }
        if (target == null) {
            LOGGER.warn("${spec.id.asString()} solidifies into ${spec.solidifiesInto?.asString()}, which is not registered")
            return
        }
        if (target.isNovaBlock) {
            CustomBlocks.place(block, target, physics = true)
            return
        }
        val host = target.hostPlaced.firstOrNull() ?: return
        CustomBlocks.place(block, target, host.createBlockData(), 0, physics = true)
    }

    private fun canFallInto(below: Block): Boolean {
        if (below.world.minHeight > below.y) return false
        val type = below.blockType
        return below.isEmpty || below.isLiquid || (below.isPassable && type != BlockType.BARRIER && BlockStore[below] == null && below.isReplaceable)
    }

    // -- the model on the falling entity --------------------------------------------------------------

    /**
     * Remembers the identity on the entity itself and gives it its model: at once when the entity is already in the
     * world, one tick [later] when it is not yet (the game's own lift-off event fires before the entity is added).
     */
    private fun adopt(entity: FallingBlock, spec: BlockSpec, age: Int, later: Boolean = false) {
        entity.persistentDataContainer.set(SPEC_KEY, PersistentDataType.STRING, spec.id.asString())
        entity.persistentDataContainer.set(AGE_KEY, PersistentDataType.INTEGER, age)
        val owner = Falling(spec, age, entity.location.y)
        falling[entity.uniqueId] = owner
        val data = entity.blockData
        val attach = Runnable {
            if (falling[entity.uniqueId] !== owner || !entity.isValid) return@Runnable
            // the game wears a falling anvil down (a damaged one breaks on landing) and sets that up after the
            // lift-off event, so it is switched off here, one tick later; a custom anvil keeps its identity and
            // what it does to whoever is under it is done by [hurtBelow]
            if (spec.shape == BlockShape.ANVIL) entity.setHurtEntities(false)
            attachModels(entity, owner, data)
        }
        if (later) runTask { attach.run() } else attach.run()
    }

    private fun attachModels(entity: FallingBlock, owner: Falling, data: BlockData) {
        val spec = owner.spec
        val state = VanillaStates.ofNms((data as org.bukkit.craftbukkit.block.data.CraftBlockData).state)
        val pieces = Pieces.custom(spec, data.blockType, state, owner.age)
        // a passenger sits on the falling entity's attachment point (its height, 0.98), while the cell display the
        // model has to line up with is drawn at the block's centre: the model is moved down by the difference.
        // The client places a passenger from its vehicle every frame, so the display gets no teleport or
        // transformation interpolation of its own: with it, it would trail and wobble behind the block
        val seatGuess = entity.height
        val ride = entity.location.add(0.0, seatGuess, 0.0)
        for (piece in pieces) {
            val model = entity.world.spawn(ride, ItemDisplay::class.java) { display ->
                display.setItemStack(DisplayManager.stackFor(piece.item))
                display.isPersistent = false
                display.viewRange = xyz.xenondevs.nova.world.block.host.display.DisplayPackets.VIEW_RANGE
                display.shadowRadius = 0f
                display.teleportDuration = 0
                display.interpolationDuration = 0
                display.interpolationDelay = 0
                display.transformation = Transformation(
                    Vector3f(0f, (0.5 - seatGuess).toFloat(), 0f), Rotations.displayQuaternion(piece.xRot, piece.yRot),
                    Vector3f(spec.displayScale), Quaternionf()
                )
            }
            if (!entity.addPassenger(model)) {
                model.remove()
                continue
            }
            val measured = model.location.y - entity.location.y
            if (measured > 0.005 && Math.abs(measured - seatGuess) > 1.0e-4) {
                val t = model.transformation
                model.transformation = Transformation(Vector3f(0f, (0.5 - measured).toFloat(), 0f), t.leftRotation, t.scale, t.rightRotation)
            }
            owner.models += model
        }
    }

    /** Removes the models of falling entities that no longer exist. Called every few ticks. */
    fun sweep() {
        if (falling.isEmpty()) return
        val iterator = falling.entries.iterator()
        while (iterator.hasNext()) {
            val [id, owner] = iterator.next()
            val entity = Bukkit.getEntity(id)
            if (entity != null && entity.isValid) continue
            // an entity in an unloaded chunk is handled by [unloaded]; a missing one is gone for good
            owner.models.forEach { it.remove() }
            iterator.remove()
        }
    }

    /** Number of falling custom blocks being followed; for diagnostics. */
    fun count(): Int = falling.size

    /** Removes every riding model; called on shutdown. */
    fun clear() {
        falling.values.forEach { owner -> owner.models.forEach { it.remove() } }
        falling.clear()
    }

    /** Ticks a cell stays drawn after its block started falling: until the falling entity and model are on the clients. */
    private const val LIFT_OFF_COVER_TICKS = 2

    private val FACES = listOf(BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)
}
