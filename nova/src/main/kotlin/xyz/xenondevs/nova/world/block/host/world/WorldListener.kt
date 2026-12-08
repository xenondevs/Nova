package xyz.xenondevs.nova.world.block.host.world

import com.destroystokyo.paper.event.block.BlockDestroyEvent
import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.event.CustomBlockBreakEvent
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import xyz.xenondevs.nova.world.block.blockType
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.block.PistonMoveReaction
import org.bukkit.block.data.Directional
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.EntityType
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockPhysicsEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockRedstoneEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.util.runTaskLater
import java.util.IdentityHashMap
import java.util.concurrent.ThreadLocalRandom

/**
 * How custom blocks leave the world, and when the display has to be looked at again.
 *
 * Every removal path below ends in the same place: the cell's identity is dropped, its
 * display is cleared and the block's *own* items drop. None of them lets the host's vanilla
 * loot (a warped stair, a torchflower) reach the ground.
 *
 *  | cause                              | handled by                                   |
 *  |------------------------------------|----------------------------------------------|
 *  | a player breaks it                 | [BlockBreakEvent] (HIGHEST drops, MONITOR removal) |
 *  | support lost, uprooted, door break | Paper's [BlockDestroyEvent]                  |
 *  | explosion                          | [EntityExplodeEvent], [BlockExplodeEvent]    |
 *  | water or lava flows into it        | [BlockFromToEvent]                           |
 *  | fire                               | [BlockBurnEvent]                             |
 *  | piston pushes, pulls or crushes it | [BlockPistonExtendEvent], [BlockPistonRetractEvent] |
 *  | an enderman picks it up            | [EntityChangeBlockEvent] (denied)            |
 */
internal object WorldListener : Listener {

    private val pendingBreaks = IdentityHashMap<BlockBreakEvent, List<ItemStack>>()

    // -- removal ------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun breakBlock(event: BlockBreakEvent) {
        val block = event.block
        val entry = BlockStore[block] ?: return
        xyz.xenondevs.nova.world.block.host.particle.BlockParticles.markCustomBreak(block)
        Cells.partnerOf(block, entry.spec.shape)?.takeIf { BlockStore[it]?.spec === entry.spec }?.let { partner ->
            xyz.xenondevs.nova.world.block.host.particle.BlockParticles.markCustomBreak(partner)
            xyz.xenondevs.nova.world.block.host.particle.BlockParticles.suppressPartnerBreak(partner)
        }
        // null when the game itself broke the block (a used-up anvil), not a player
        val player = event.player
        val drops = ArrayList<ItemStack>()
        var experience = 0
        if (event.isDropItems && player.gameMode != GameMode.CREATIVE) {
            // the host decides whether this tool harvests it, exactly as in vanilla
            val tool = player.inventory.itemInMainHand
            val harvest = !block.blockData.requiresCorrectToolForDrops() ||
                block.isPreferredTool(tool)
            val silk = tool.containsEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH)
            if (harvest) drops += Cells.dropsOf(block, silk)
            experience = if (harvest && !silk) entry.spec.experience?.random() ?: 0 else 0
        }
        Bukkit.getPluginManager().callEvent(CustomBlockBreakEvent(player, block, entry.spec, drops))
        event.isDropItems = false
        event.expToDrop = experience
        pendingBreaks[event] = drops
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun breakDone(event: BlockBreakEvent) {
        val drops = pendingBreaks.remove(event) ?: return
        if (event.isCancelled) return
        val block = event.block
        // the other half of a two-cell block breaks with this one: vanilla bursts both at
        // once, so its burst goes out here too, in the very same tick
        val entry = BlockStore[block]
        val partner = entry?.let { Cells.partnerOf(block, it.spec.shape) }?.takeIf { BlockStore[it]?.spec === entry.spec }
        val particles = xyz.xenondevs.nova.world.block.host.particle.BlockParticles.stackOf(block)
        val partnerParticles = partner?.let(xyz.xenondevs.nova.world.block.host.particle.BlockParticles::stackOf)
        BlockStore.remove(block)
        xyz.xenondevs.nova.world.block.host.display.DisplayManager.release(block, except = event.player.uniqueId)
        particles?.let { xyz.xenondevs.nova.world.block.host.particle.BlockParticles.breakBurst(block, it, event.player) }
        if (partner != null) {
            BlockStore.remove(partner)
            xyz.xenondevs.nova.world.block.host.display.DisplayManager.release(partner, except = event.player.uniqueId)
            partnerParticles?.let { xyz.xenondevs.nova.world.block.host.particle.BlockParticles.breakBurst(partner, it, event.player) }
        }
        val at = Cells.center(block)
        drops.forEach { block.world.dropItemNaturally(at, it) }
        Refresh.around(block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun destroyed(event: BlockDestroyEvent) {
        val block = event.block
        if (xyz.xenondevs.nova.world.block.host.particle.BlockParticles.consumeSuppressedDestroy(block)) {
            event.setWillDrop(false)
            event.setPlayEffect(false)
            return
        }
        val entry = BlockStore[block] ?: return
        xyz.xenondevs.nova.world.block.host.particle.BlockParticles.markCustomBreak(block)
        val partner = Cells.partnerOf(block, entry.spec.shape)?.takeIf { BlockStore[it]?.spec === entry.spec }
        if (partner != null) {
            xyz.xenondevs.nova.world.block.host.particle.BlockParticles.markCustomBreak(partner)
            xyz.xenondevs.nova.world.block.host.particle.BlockParticles.suppressPartnerBreak(partner)
        }
        val drops = if (event.willDrop()) Cells.dropsOf(block).toMutableList() else ArrayList()
        Bukkit.getPluginManager().callEvent(CustomBlockBreakEvent(null, block, entry.spec, drops))
        event.setWillDrop(false)
        val particles = xyz.xenondevs.nova.world.block.host.particle.BlockParticles.stackOf(block)
        val partnerParticles = partner?.let(xyz.xenondevs.nova.world.block.host.particle.BlockParticles::stackOf)
        BlockStore.remove(block)
        xyz.xenondevs.nova.world.block.host.display.DisplayManager.release(block)
        particles?.let { xyz.xenondevs.nova.world.block.host.particle.BlockParticles.breakBurst(block, it, null) }
        if (partner != null) {
            BlockStore.remove(partner)
            xyz.xenondevs.nova.world.block.host.display.DisplayManager.release(partner)
            partnerParticles?.let { xyz.xenondevs.nova.world.block.host.particle.BlockParticles.breakBurst(partner, it, null) }
        }
        val at = Cells.center(block)
        drops.forEach { block.world.dropItemNaturally(at, it) }
        Refresh.around(block)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun entityExplode(event: EntityExplodeEvent) = explode(event.blockList(), event.yield)

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun blockExplode(event: BlockExplodeEvent) = explode(event.blockList(), event.yield)

    private fun explode(blocks: MutableList<Block>, yield: Float) {
        val customs = blocks.filter { BlockStore[it] != null }
        if (customs.isEmpty()) return
        blocks.removeAll(customs.toSet())
        val random = ThreadLocalRandom.current()
        for (block in customs) {
            if (BlockStore[block] == null) continue // the partner of one we already removed
            Cells.destroy(block, drop = random.nextFloat() < yield, keepContents = true)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun fluid(event: BlockFromToEvent) {
        val to = event.toBlock
        if (BlockStore[to] == null) return
        // a waterloggable host takes the water in instead of breaking
        if (to.blockData is Waterlogged) return
        destroyThenGuard(to)
    }

    /**
     * Fluids and pistons run vanilla's own break *after* their event, and vanilla drops the loot of the
     * block it remembered (a soul torch, a torchflower). The custom drop is made here, so the
     * host's vanilla drop that follows within the same tick is cancelled by [guardedSpawn].
     */
    private fun destroyThenGuard(block: Block) {
        val cells = listOfNotNull(block, BlockStore[block]?.let { Cells.partnerOf(block, it.spec.shape) })
        if (!Cells.destroy(block, drop = true)) return
        val tick = Bukkit.getCurrentTick()
        if (guards.size > 64) guards.values.removeIf { it != tick }
        for (cell in cells) guards[Triple(cell.world.uid, cell.x, cell.y) to cell.z] = tick
    }

    private val guards = HashMap<Pair<Triple<java.util.UUID, Int, Int>, Int>, Int>()

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun guardedSpawn(event: org.bukkit.event.entity.ItemSpawnEvent) {
        if (guards.isEmpty()) return
        val at = event.location
        val key = Triple(at.world.uid, at.blockX, at.blockY) to at.blockZ
        if (guards[key] == Bukkit.getCurrentTick()) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun burn(event: BlockBurnEvent) {
        val block = event.block
        if (BlockStore.remove(block) == null) return
        xyz.xenondevs.nova.world.block.host.display.DisplayManager.clear(block)
        Refresh.around(block)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun entityChange(event: EntityChangeBlockEvent) {
        if (event.entityType == EntityType.ENDERMAN && BlockStore[event.block] != null) event.isCancelled = true
    }

    // -- pistons ------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun extend(event: BlockPistonExtendEvent) {
        val direction = event.direction
        val moved = event.blocks.toSet()
        // the cell the push stops at is crushed when its block breaks instead of moving
        val crush = (event.blocks + event.block).map { it.getRelative(direction) }.filter { it !in moved }
        for (cell in crush) {
            if (BlockStore[cell] != null && cell.pistonMoveReaction == PistonMoveReaction.BREAK)
                destroyThenGuard(cell)
        }
        move(event.blocks, direction)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun retract(event: BlockPistonRetractEvent) {
        val facing = (event.block.blockData as? Directional)?.facing ?: return
        move(event.blocks, facing.oppositeFace)
    }

    /** A moved block keeps its identity: lifted off now, put down where the piston leaves it. */
    private fun move(blocks: List<Block>, direction: org.bukkit.block.BlockFace) {
        val lifted = blocks.mapNotNull { block -> BlockStore[block]?.let { block to it } }
        if (lifted.isEmpty()) return
        for ([block, _] in lifted) {
            BlockStore.remove(block)
            xyz.xenondevs.nova.world.block.host.display.DisplayManager.clear(block)
        }
        // put each block down on the very tick the piston lands it (normally tick 2), checking up to tick 4
        val pending = lifted.toMutableList()
        for (delay in 1L..4L) runTaskLater(delay) {
            val it = pending.iterator()
            while (it.hasNext()) {
                val [block, entry] = it.next()
                val target = block.getRelative(direction)
                if (!target.world.isChunkLoaded(target.x shr 4, target.z shr 4)) { it.remove(); continue }
                if (target.blockData.blockType == org.bukkit.block.BlockType.MOVING_PISTON && delay < 4L) continue
                if (target.blockType in entry.spec.hostPlaced) BlockStore.put(target, entry)
                Refresh.around(target)
                Refresh.now(target)
                it.remove()
            }
            Refresh.flush()
        }
        for ([block, _] in lifted) Refresh.queue(block)
    }

    // -- redraw triggers ----------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun physics(event: BlockPhysicsEvent) {
        // The cell that *changed* announces itself as the source of the update. A custom block that something
        // replaced behind our back (a command, another plugin, a missing support) leaves its display behind
        // and nothing else tells us, so a drawn source cell is looked at again.
        val source = event.sourceBlock
        // A host that appeared with no event of its own (a command, a paste, another plugin) is not drawn yet and is
        // announced the same way, by being the source of the update that followed.
        if (DisplayManager.isDrawn(source) || xyz.xenondevs.nova.world.block.host.BlockRegistry.isHost(source.blockType)) Refresh.queue(source)
        // fires for every block update in the world: only host cells are worth a look
        if (xyz.xenondevs.nova.world.block.host.BlockRegistry.isHost(event.block.blockType)) {
            Refresh.queue(event.block)
            GravityListener.check(event.block)
        }
    }

    // A vanilla block placed or broken next to a custom one changes the host's state (a fence connects, a stair
    // turns into a corner). Physics events usually announce it, but not every path raises one, so these
    // handlers make the redraw certain. The custom-block paths above already refresh their own surroundings.

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun placedNearby(event: org.bukkit.event.block.BlockPlaceEvent) = Refresh.adjacent(event.blockPlaced)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun brokenNearby(event: BlockBreakEvent) = Refresh.adjacent(event.block)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun blownNearby(event: EntityExplodeEvent) = event.blockList().forEach(Refresh::adjacent)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun blownNearby(event: BlockExplodeEvent) = event.blockList().forEach(Refresh::adjacent)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun grown(event: org.bukkit.event.block.BlockFormEvent) = Refresh.adjacent(event.block)

    @EventHandler(priority = EventPriority.MONITOR)
    fun redstone(event: BlockRedstoneEvent) = Refresh.around(event.block)

    @EventHandler(priority = EventPriority.MONITOR)
    fun interact(event: PlayerInteractEvent) {
        val block = event.clickedBlock ?: return
        if (event.action != Action.RIGHT_CLICK_BLOCK && event.action != Action.PHYSICAL) return
        Refresh.around(block)
    }
}
