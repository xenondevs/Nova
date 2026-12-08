package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.block.data.type.Chest
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.persistence.PersistentDataType
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import java.util.UUID

/**
 * Every chest in the world is a trapped chest — except Nova's own.
 *
 * A trapped chest is the game's own block: it opens exactly like a chest, and while it is open it
 * powers the blocks next to it and reads its number of viewers into a comparator, which is what an
 * alarm (or a trap) is built from. None of that is imitated here: a chest is turned into the *real*
 * block, so the lid, the look, the signal and the comparator are vanilla's own.
 *
 *  - **A Nova chest is left alone.** A chest one of the engine's [CHEST][xyz.xenondevs.nova.world.block.host.BlockShape.CHEST]
 *    blocks sits on (a cell in [BlockStore], an id of its own) keeps its plain chest: the trap system is
 *    off for it.
 *  - **Any other chest is trapped.** Every chest the world holds or receives — one a player places, the
 *    loot chest of a structure, one another plugin sets — is converted the moment it appears, within the
 *    same tick, so nobody ever sees a plain chest first. A chest that is a trapped chest already (the
 *    game's own, or this system's) is left as it is.
 *
 * A conversion carries everything across: the block's own state (`facing`, `left`/`right`, waterlogged),
 * everything the block entity holds (its items, its name, its lock, its loot table) — chest and trapped
 * chest share their entity, but this does not depend on that — and a mark under [TRAP_ID], an id of the
 * engine's own by which a converted chest is known.
 *
 * Double chests follow vanilla exactly: a pair's halves keep their `left`/`right` state across the swap
 * (a double chest stays a double trapped chest); a chest placed next to a trapped chest is paired the way
 * vanilla pairs two trapped chests (`ChestBlock.getStateForPlacement`, without the sneak that keeps a
 * placement single, which is left alone the same way); and a pair the conversion cuts in half — one half
 * a Nova chest, which stays plain, for a chest and a trapped chest are no pair — is split into two whole
 * singles, the states vanilla itself would hold.
 *
 * Main thread only.
 */
internal object TrappedChests : Listener {

    /** The engine's mark on a trapped chest it made: every conversion gets an id of its own. */
    private val TRAP_ID = NamespacedKey("nova", "trap")

    private val DEBUG = System.getProperty("nova.host.debug") != null

    private var converted = 0L

    // -- the moments a chest appears ------------------------------------------------------------

    /** A chunk that just loaded: every chest in it is trapped. Runs after [ChunkListener] read the chunk's cells. */
    @EventHandler(priority = EventPriority.MONITOR)
    fun chunkLoaded(event: ChunkLoadEvent) = adopt(event.chunk)

    /** A chest a player placed: trapped in the same tick. Sneaking is vanilla's own way to keep a chest single, and stays so. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun placed(event: BlockPlaceEvent) {
        if (!enabled()) return
        val block = event.blockPlaced
        if (block.blockType != BlockType.CHEST || BlockStore.isCustom(block)) return
        // a Nova chest's cell is written after this event (see PlacementListener.commit): it is not yet known as one
        if (PlacementListener.isPlacingCustom()) return
        convert(block, pairing = !event.player.isSneaking)
        if (event.player.isSneaking) sneakPair(block, event.blockAgainst)
    }

    /**
     * Vanilla's sneaking placement against the side of a single chest: the new chest turns to that
     * chest's facing and pairs with it, and with nothing else.
     */
    private fun sneakPair(block: Block, against: Block) {
        if (against.blockType != BlockType.TRAPPED_CHEST || !staysTrapped(against)) return
        val clicked = against.getFace(block) ?: return
        if (clicked !in ChestPairs.HORIZONTAL) return
        val adata = against.blockData as? Chest ?: return
        val data = block.blockData as? Chest ?: return
        if (adata.type != Chest.Type.SINGLE || data.type != Chest.Type.SINGLE) return
        if (adata.facing == clicked || adata.facing == clicked.oppositeFace) return
        data.facing = adata.facing
        data.type = if (ChestPairs.counterClockwise(adata.facing) == clicked.oppositeFace) Chest.Type.RIGHT else Chest.Type.LEFT
        adata.type = ChestPairs.opposite(data.type)
        block.setBlockData(data, false)
        against.setBlockData(adata, false)
    }

    /** Chunks that were loaded before the engine started. Called by [Engine]. */
    fun start() {
        for (world in Bukkit.getWorlds()) for (chunk in world.loadedChunks) adopt(chunk)
    }

    fun stop() {
        converted = 0
    }

    /**
     * Every few seconds, the loaded chunks again. A chest that arrived with no event of its own (a plugin's
     * raw `setType`, a paste) has no other moment; for every other chest this is the usual no-op. Called by [Engine].
     */
    fun sweep() {
        if (!enabled()) return
        // only where someone can see or use a chest: the chunks around the players; any other chunk is adopted
        // when it loads, which is the one moment a chest in it can matter
        val seen = HashSet<Long>()
        for (player in Bukkit.getOnlinePlayers()) {
            val world = player.world
            val cx = player.location.blockX shr 4
            val cz = player.location.blockZ shr 4
            for (dx in -SWEEP_RADIUS..SWEEP_RADIUS) for (dz in -SWEEP_RADIUS..SWEEP_RADIUS) {
                val x = cx + dx
                val z = cz + dz
                if (!seen.add(world.uid.hashCode().toLong() * 31 * 1_000_003L + (x.toLong() shl 32 xor (z.toLong() and 0xFFFFFFFFL)))) continue
                if (!world.isChunkLoaded(x, z)) continue
                adopt(world.getChunkAt(x, z, false))
            }
        }
    }

    private const val SWEEP_RADIUS = 5

    /** The trapped chests the engine made, among the loaded chunks. */
    fun count(): Int {
        var total = 0
        for (world in Bukkit.getWorlds()) for (chunk in world.loadedChunks) {
            for (state in chunk.getTileEntities(false)) {
                if (state is org.bukkit.block.Chest && state.blockData.blockType == BlockType.TRAPPED_CHEST &&
                    state.persistentDataContainer.has(TRAP_ID, PersistentDataType.STRING)
                ) total++
            }
        }
        return total
    }

    // -- the conversion ------------------------------------------------------------------------

    /** Traps every plain chest of [chunk] that is neither the game's own nor a Nova chest. */
    /**
     * The trap system exists so a Nova chest can be told apart from the world's chests: with no chest registered
     * on `minecraft:chest` there is nothing to tell apart, and the world's chests are left alone.
     */
    private fun enabled(): Boolean = xyz.xenondevs.nova.world.block.host.BlockRegistry.visibleHostSpecs().any {
        it.shape == xyz.xenondevs.nova.world.block.host.BlockShape.CHEST &&
            it.hostPlacedKeys.any { key -> key.value() == "chest" }
    }

    /** Gives single and double custom chests their localized or custom container title cleanly on open. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun inventoryOpen(event: org.bukkit.event.inventory.InventoryOpenEvent) {
        when (val holder = event.inventory.holder) {
            is org.bukkit.block.Chest -> {
                val entry = BlockStore[holder.block] ?: return
                val spec = entry.spec
                if (spec.shape != xyz.xenondevs.nova.world.block.host.BlockShape.CHEST) return
                val legacy = net.kyori.adventure.text.Component.translatable("block.${spec.id.namespace()}.${spec.id.value()}")
                val existing = holder.customName()
                if (existing == null || existing == legacy) {
                    event.titleOverride(spec.resolvedChestTitle)
                }
            }
            is org.bukkit.block.DoubleChest -> {
                val left = holder.leftSide as? org.bukkit.block.Chest
                val right = holder.rightSide as? org.bukkit.block.Chest
                val leftSpec = left?.let { BlockStore[it.block]?.spec }?.takeIf { it.shape == xyz.xenondevs.nova.world.block.host.BlockShape.CHEST }
                val rightSpec = right?.let { BlockStore[it.block]?.spec }?.takeIf { it.shape == xyz.xenondevs.nova.world.block.host.BlockShape.CHEST }
                val spec = leftSpec ?: rightSpec ?: return
                val legacy = net.kyori.adventure.text.Component.translatable("block.${spec.id.namespace()}.${spec.id.value()}")
                val leftNamed = left?.customName()?.let { it != legacy } == true
                val rightNamed = right?.customName()?.let { it != legacy } == true
                if (!leftNamed && !rightNamed) {
                    event.titleOverride(spec.resolvedDoubleChestTitle)
                }
            }
        }
    }

    private fun adopt(chunk: Chunk) {
        if (!enabled()) return
        // the chunk's cells are not read yet (it never went through the listeners): nothing here would know
        // a Nova chest, so nothing is judged
        if (!BlockStore.isLoaded(chunk)) return
        // the predicate looks at the block, so no state is made for the furnaces, signs and hoppers of the chunk
        for (state in chunk.getTileEntities({ it.blockType == BlockType.CHEST }, false)) {
            if (state !is org.bukkit.block.Chest) continue
            val block = state.block
            if (BlockStore.isCustom(block)) continue // a Nova chest: the trap system is off for it
            convert(block, pairing = false)
        }
    }

    /**
     * Turns [block], a plain chest, into the game's own trapped chest: the block's state carried over,
     * everything the entity held carried after it, and the entity marked with the engine's trap id. A
     * pair the conversion cuts in half is settled here; [pairing] then forms the double vanilla would
     * have formed (see [pair]).
     */
    private fun convert(block: Block, pairing: Boolean) {
        val before = block.blockData as? Chest ?: return
        val entity = block.getState() as? org.bukkit.block.Chest ?: return
        val items = entity.snapshotInventory.contents.map { it?.clone() }
        val name = entity.customName()
        val lock = entity.lock
        val loot = entity.hasLootTable()
        val lootTable = if (loot) entity.lootTable else null
        val lootSeed = if (loot) entity.seed else 0L

        val trapped = BlockType.TRAPPED_CHEST.createBlockData { data ->
            val chest = data as Chest
            chest.facing = before.facing
            chest.type = before.type
            chest.isWaterlogged = before.isWaterlogged
        }
        // empty the live chest first: swapping the block runs the old entity's removal side effects,
        // which would otherwise spill every item onto the ground on top of the copy carried over
        // (`blockInventory`: this half only. `inventory` of a placed chest is the whole double chest, and clearing it
        // would wipe the other half's items too)
        (block.getState(false) as? org.bukkit.block.Chest)?.blockInventory?.clear()
        block.setBlockData(trapped, false)

        // a fresh snapshot of the (possibly new) entity, with the trapped block's own state, so applying
        // it can never undo the swap
        val after = block.getState() as? org.bukkit.block.Chest ?: return
        after.snapshotInventory.contents = items.toTypedArray()
        name?.let { after.customName(it) }
        if (!lock.isNullOrEmpty()) after.setLock(lock)
        if (lootTable != null) after.setLootTable(lootTable, lootSeed)
        after.persistentDataContainer.set(TRAP_ID, PersistentDataType.STRING, UUID.randomUUID().toString())
        after.update(true, false)
        converted++
        if (DEBUG) LOGGER.info("chest: trapped ${block.location}")

        settle(block)
        if (pairing) pair(block)
    }

    /**
     * A chest converted in mid-pair keeps its pair only while the pair stays whole: the other half, at
     * [ChestPairs.connected], must face the same way and hold the matching `left`/`right` — as a trapped
     * chest, or as a plain chest still waiting for its own conversion, which keeps it until then.
     * Anything else (the other half a Nova chest, which stays plain, or no chest at all any more) splits
     * the pair: both halves become whole singles. A half whose chunk is not loaded is left for its own
     * arrival to judge.
     */
    private fun settle(block: Block) {
        val data = block.blockData as? Chest ?: return
        if (data.type == Chest.Type.SINGLE) return
        val partner = block.getRelative(ChestPairs.connected(data.type, data.facing))
        if (!partner.world.isChunkLoaded(partner.x shr 4, partner.z shr 4)) return
        val pdata = partner.blockData as? Chest
        val whole = pdata != null && pdata.facing == data.facing &&
            pdata.type == ChestPairs.opposite(data.type) && staysTrapped(partner)
        if (whole) return
        data.type = Chest.Type.SINGLE
        block.setBlockData(data, false)
        if (pdata != null && pdata.type != Chest.Type.SINGLE) {
            pdata.type = Chest.Type.SINGLE
            partner.setBlockData(pdata, false)
        }
    }

    /** A trapped chest stays; a plain chest is trapped in the same pass — a Nova chest stays plain. */
    private fun staysTrapped(block: Block): Boolean = when (block.blockType) {
        BlockType.TRAPPED_CHEST -> true
        BlockType.CHEST -> !BlockStore.isCustom(block)
        else -> false
    }

    /**
     * Forms the double vanilla would have formed. The game does not pair the chest a player places next
     * to a trapped chest (they are not the same block), but the conversion that follows makes them one,
     * and this is the pairing `ChestBlock.getChestType` would have run: a single trapped chest facing
     * the same way at the clockwise side makes this chest the left half, at the counter-clockwise side
     * the right one, and the neighbour takes the other side (`updateShape`).
     */
    private fun pair(block: Block) {
        val data = block.blockData as? Chest ?: return
        if (data.type != Chest.Type.SINGLE) return // the game itself paired it already
        val facing = data.facing
        val type = ChestPairs.typeFor(facing) { direction ->
            val partner = block.getRelative(direction)
            if (partner.blockType != BlockType.TRAPPED_CHEST) return@typeFor false
            val pdata = partner.blockData as? Chest ?: return@typeFor false
            pdata.type == Chest.Type.SINGLE && pdata.facing == facing
        }
        if (type == Chest.Type.SINGLE) return
        data.type = type
        block.setBlockData(data, false)
        val partner = block.getRelative(ChestPairs.connected(type, facing))
        val pdata = partner.blockData as? Chest ?: return
        if (pdata.type == Chest.Type.SINGLE) {
            pdata.type = ChestPairs.opposite(type)
            partner.setBlockData(pdata, false)
        }
    }

    /** True when [block] is a plain chest this system turned into a trapped chest. */
    fun isConverted(block: Block): Boolean =
        block.blockType == BlockType.TRAPPED_CHEST &&
            (block.getState(false) as? org.bukkit.block.Chest)?.persistentDataContainer?.has(TRAP_ID, PersistentDataType.STRING) == true

    /** A converted chest broken by a player gives back the plain chest it was. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun dropped(event: BlockDropItemEvent) {
        val state = event.blockState as? org.bukkit.block.Chest ?: return
        if (state.blockData.blockType != BlockType.TRAPPED_CHEST || !state.persistentDataContainer.has(TRAP_ID, PersistentDataType.STRING)) return
        for (item in event.items) {
            val stack = item.itemStack
            if (stack.itemType == ItemType.TRAPPED_CHEST && !stack.hasItemMeta()) item.itemStack = ItemType.CHEST.createItemStack(stack.amount)
        }
    }

    private val brokenTraps = HashSet<org.bukkit.Location>()

    /** Converted chests about to be blown up: their trapped-chest drop is turned back into a chest. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun exploded(event: org.bukkit.event.entity.EntityExplodeEvent) = remember(event.blockList())

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun exploded(event: org.bukkit.event.block.BlockExplodeEvent) = remember(event.blockList())

    private fun remember(blocks: List<Block>) {
        val hits = blocks.filter { isConverted(it) }
        if (hits.isEmpty()) return
        if (brokenTraps.isEmpty()) xyz.xenondevs.nova.util.runTask { brokenTraps.clear() }
        hits.forEach { brokenTraps += it.location }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun spawned(event: ItemSpawnEvent) {
        if (brokenTraps.isEmpty()) return
        val stack = event.entity.itemStack
        if (stack.itemType != ItemType.TRAPPED_CHEST || stack.hasItemMeta()) return
        val loc = event.location.block.location
        if (brokenTraps.any { it.world == loc.world && it.distanceSquared(loc) <= 2.0 }) event.entity.itemStack = ItemType.CHEST.createItemStack(stack.amount)
    }

    /** Pick-block on a converted chest gives the plain chest. */
    fun pickStack(block: Block): ItemStack? = if (isConverted(block)) ItemType.CHEST.createItemStack() else null

    /**
     * A Nova chest stays in a double only with a half of its very own kind; vanilla pairs any two
     * plain chests, so a pair with another kind (or a plain chest) is split back into singles. Container
     * titles are localized dynamically on open via [inventoryOpen].
     */
    fun isolate(block: Block, spec: xyz.xenondevs.nova.world.block.host.BlockSpec) {
        val data = block.blockData as? Chest ?: return
        if (data.type != Chest.Type.SINGLE) {
            val partner = block.getRelative(ChestPairs.connected(data.type, data.facing))
            if (BlockStore[partner]?.spec !== spec) {
                data.type = Chest.Type.SINGLE
                block.setBlockData(data, false)
                (partner.blockData as? Chest)?.let { it.type = Chest.Type.SINGLE; partner.setBlockData(it, false) }
            }
        }
    }
}
