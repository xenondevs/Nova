package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.event.CustomBlockPlaceEvent
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockMultiPlaceEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import xyz.xenondevs.nova.util.runTask
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Host-backed placement: the game places the host block, the engine records the cell.
 *
 * 1. `PlayerInteractEvent` (HIGHEST): the player right-clicks with the carrier item of a
 *    custom block. Unless vanilla would consume the click (a door, a chest...), the event
 *    is cancelled and [PlaceBridge] replays the click through vanilla's own `useOn`.
 * 2. `BlockPlaceEvent` (HIGHEST), fired by that vanilla placement: the engine checks that
 *    no two identities merge (two different slabs becoming one double slab) and writes the
 *    identity of the new host(s) to [BlockStore] as a *preview*.
 * 3. `BlockPlaceEvent` (MONITOR): if another plugin cancelled the placement the previous
 *    identities are restored; otherwise the placement is final and the cells are drawn.
 *
 * Genuine vanilla placements of a host block take the same path with no identity: they are
 * mirrored by the display layer and never become custom.
 */
internal object PlacementListener : Listener {

    /** Ignores a second use event of the same click (the client sends one per hand). */
    private object UseGate {
        private val ticks = HashMap<UUID, Int>()
        fun recent(player: UUID, tick: Int): Boolean = ticks[player]?.let { tick - it in 0..1 } ?: false
        fun claim(player: UUID, tick: Int): Boolean {
            if (recent(player, tick)) return false
            ticks[player] = tick
            return true
        }
        fun release(player: UUID) { ticks.remove(player) }
    }

    /** The block being placed through the bridge, if any. */
    private var placing: BlockSpec? = null

    /** True while a custom item is being placed: its cell is written after the place event, so the block is not yet known as custom. */
    fun isPlacingCustom(): Boolean = placing != null
    private val completions = ArrayList<() -> Any?>()
    private val previews = IdentityHashMap<BlockPlaceEvent, Map<Block, BlockStore.Entry?>>()
    private val authorized = IdentityHashMap<BlockPlaceEvent, BlockSpec?>()
    private val vanillaAuthorized = IdentityHashMap<BlockPlaceEvent, List<Block>>()

    @EventHandler(priority = EventPriority.HIGHEST)
    fun interact(event: PlayerInteractEvent) {
        if (placing != null || event.action != Action.RIGHT_CLICK_BLOCK || event.hand == null) return
        val clicked = event.clickedBlock ?: return
        if (event.useItemInHand() == Event.Result.DENY) return
        val stack = event.item ?: return
        val spec = BlockRegistry.forItem(stack.itemType.key()) ?: return
        if (event.player.gameMode == GameMode.SPECTATOR) return

        val player = event.player.uniqueId
        // Dedup first: after a replacement placement this block may already be a menu-bearing host.
        if (UseGate.recent(player, Bukkit.getCurrentTick())) {
            event.isCancelled = true
            return
        }

        // Vanilla's use-before-place: doors, chests and workstations take the click first.
        val preserve = !event.player.isSneaking && clicked.blockType.isInteractable &&
            event.useInteractedBlock() != Event.Result.DENY
        if (preserve && BlockUseRules.consumesUse(event)) return

        // Both channels are denied even for a duplicate callback: a rejected callback must
        // never fall through into another vanilla interaction.
        event.isCancelled = true
        if (!UseGate.claim(player, Bukkit.getCurrentTick())) return

        placing = spec
        var placed = false
        try {
            placed = PlaceBridge.place(event, spec.hostItem ?: return)
            if (placed) {
                if (event.hand == EquipmentSlot.OFF_HAND) event.player.swingOffHand() else event.player.swingMainHand()
            }
        } catch (failure: Exception) {
            LOGGER.error("placement of ${spec.id.asString()} failed", failure)
            event.player.sendMessage(Component.translatable("nova.host.placement_failed", NamedTextColor.RED))
        } finally {
            placing = null
            val pending = completions.toList()
            completions.clear()
            pending.forEach { it() }
        }
        if (!placed && preserve) {
            // the prediction said "pass through" but nothing was placed: give the click back to vanilla
            UseGate.release(player)
            event.isCancelled = false
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun authorize(event: BlockPlaceEvent) {
        if (!event.canBuild()) return
        val spec = placing
        val placed = event.blockPlaced

        // Vanilla sees every block of one host as the same block. Same material before and after
        // means the placement merged into the old cell (slab + slab, one more pickle, one more
        // candle...): merging two *different* identities would silently destroy one of them.
        val replaced = event.blockReplacedState
        if (replaced.blockData.blockType == placed.blockType) {
            val previous = BlockStore[placed]?.spec
            if (previous !== spec) {
                event.isCancelled = true
                return
            }
        }
        if (spec == null) {
            // Genuine vanilla placement of a hidden base block: spawn the mirror display and arm Reveal immediately
            // in the same tick instead of waiting a tick in commit(), eliminating the base-block X-ray window.
            val cells = cellsOf(event).filter { BlockRegistry.isHiddenHost(it.blockType) }
            if (cells.isEmpty()) return
            vanillaAuthorized[event] = cells
            for (cell in cells) Refresh.now(cell)
            return
        }
        if (placed.blockType !in spec.hostPlaced) {
            event.isCancelled = true
            LOGGER.warn("rejected ${spec.id.asString()}: the game placed ${placed.blockType}, not a ${spec.shape} host")
            return
        }

        val custom = CustomBlockPlaceEvent(event.player, placed, spec)
        Bukkit.getPluginManager().callEvent(custom)
        if (custom.isCancelled) {
            event.isCancelled = true
            return
        }

        authorized[event] = spec
        val cells = cellsOf(event)
        previews[event] = cells.associateWith { BlockStore[it] }
        // Same-tick preview: the MONITOR step below stays authoritative.
        for (cell in cells) {
            if (cell.blockType in spec.hostPlaced) {
                BlockStore.put(cell, BlockStore.Entry(spec, 0))
                Refresh.now(cell)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun commit(event: BlockPlaceEvent) {
        val spec = authorized.remove(event)
        val previous = previews.remove(event)
        val vanillaCells = vanillaAuthorized.remove(event)
        val cells = cellsOf(event)
        val finish = {
            if (event.isCancelled || !event.canBuild()) {
                previous?.forEach { [block, entry] ->
                    if (entry == null) BlockStore.remove(block) else BlockStore.put(block, entry)
                    Refresh.now(block)
                }
                vanillaCells?.forEach { Refresh.now(it) }
            } else {
                // the game plays the place sound only for a playerless placement (26.3): a player's own
                // client plays it from its prediction, which a custom item never gets. Vanilla's own
                // numbers (`BlockItem.place`), once, at the host the game placed.
                if (spec != null) {
                    val level = (event.block.world as org.bukkit.craftbukkit.CraftWorld).handle
                    val pos = net.minecraft.core.BlockPos(event.block.x, event.block.y, event.block.z)
                    val sound = level.getBlockState(pos).soundType
                    level.playSound(
                        null, pos, sound.placeSound, net.minecraft.sounds.SoundSource.BLOCKS,
                        (sound.volume + 1.0f) / 2.0f, sound.pitch * 0.8f
                    )
                }
                for (cell in cells) finish(cell, spec)
                // two-cell blocks: the game placed the second half itself, take its note too
                if (spec != null) for (cell in cells.toList()) {
                    Cells.partnerOf(cell, spec.shape)?.takeIf { it.blockType in spec.hostPlaced }?.let { finish(it, spec) }
                }
            }
        }
        // PAPER placements finish right after the native useOn returns, inside the same tick.
        // Vanilla hidden-host placements also finish synchronously in the same tick unless deferred by another path.
        when {
            placing != null -> completions.add(finish)
            vanillaCells != null -> finish()
            else -> runTask { finish() }
        }
    }

    private fun finish(cell: Block, spec: BlockSpec?) {
        if (!cell.world.isChunkLoaded(cell.x shr 4, cell.z shr 4)) return
        if (spec != null && cell.blockType in spec.hostPlaced) {
            BlockStore.put(cell, BlockStore.Entry(spec, 0))
            if (spec.shape == BlockShape.CHEST) TrappedChests.isolate(cell, spec)
        } else if (BlockRegistry.isHost(cell.blockType)) {
            // a vanilla placement of a host: nobody owns it
            BlockStore.remove(cell)
        }
        Refresh.around(cell)
        Refresh.now(cell)
        Refresh.flush()
        GravityListener.check(cell)
    }

    private fun cellsOf(event: BlockPlaceEvent): List<Block> =
        if (event is BlockMultiPlaceEvent) event.replacedBlockStates.map { it.block }.ifEmpty { listOf(event.blockPlaced) }
        else listOf(event.blockPlaced)

    @EventHandler
    fun quit(event: PlayerQuitEvent) = UseGate.release(event.player.uniqueId)
}
