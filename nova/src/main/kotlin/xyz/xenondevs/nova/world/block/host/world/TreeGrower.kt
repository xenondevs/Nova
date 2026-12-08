package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.CustomBlocks
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Particle
import org.bukkit.TreeType
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.block.data.type.Leaves
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.block.LeavesDecayEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import java.util.concurrent.ThreadLocalRandom

/**
 * Grows a registered sapling into a tree **the way vanilla does**.
 *
 *  - **Timing**: vanilla's random ticks. A block is random-ticked 3 times per 4096 ticks; every [PERIOD] ticks each
 *    sapling is rolled with the odds of that many ticks. A random tick needs light 9 above the sapling and a 1 in 7
 *    roll, then `SaplingBlock.advanceTree` runs: the first time it only sets the sapling's *stage*, the second time the
 *    tree grows.
 *  - **Bone meal**: vanilla's 45 % chance, then the same `advanceTree` (two successes grow it).
 *  - **Shape**: the game's own tree generator ([TreeType]) places the tree, so its shape, height, branches and the room
 *    it needs are the vanilla tree's; a tree that does not fit leaves the sapling as it was. Every log of that tree is
 *    placed as the addon's custom log (with its axis), every leaf as [Tree.leaves].
 *  - **Leaf decay**: the game's own decay looks for vanilla logs, which a custom log is not, so every leaf would count as
 *    cut off from its trunk and vanish within minutes. A [LeavesDecayEvent] is therefore cancelled while a custom log of
 *    a registered tree is within vanilla's reach (six leaves), exactly the distance vanilla measures; once the trunk is
 *    gone the leaves decay as usual.
 *  - **Sapling drops**: the leaves of such a tree drop the tree's own sapling in place of the vanilla sapling their
 *    type would give, with the odds the game's loot table already rolled.
 *
 * Main thread only.
 */
internal object TreeGrower : Listener {

    /** Sampling period in ticks. */
    const val PERIOD = 100

    /** The chance a block is random-ticked within [PERIOD] ticks: 3 per 4096 ticks, as in vanilla. */
    private const val RANDOM_TICK_CHANCE = PERIOD * 3.0 / 4096.0

    class Tree(val sapling: Key, val log: BlockSpec, val leavesKey: Key, val type: TreeType) {
        val leaves: BlockType by lazy {
            org.bukkit.Registry.BLOCK.get(leavesKey) ?: error("Unknown leaves block type: ${leavesKey.asString()}")
        }
    }

    private data class Pos(val world: java.util.UUID, val x: Int, val y: Int, val z: Int)

    private val trees = HashMap<Key, Tree>()

    /** Saplings that already took their first `advanceTree` (vanilla's `stage` = 1). */
    private val staged = HashSet<Pos>()

    fun register(sapling: BlockSpec, log: BlockSpec, leaves: Key, type: TreeType) {
        require(sapling.shape == xyz.xenondevs.nova.world.block.host.BlockShape.SAPLING) { "${sapling.id.asString()} is not a SAPLING block" }
        require(log.isNovaBlock) { "the log ${log.id.asString()} of a tree must be a full-cube (PILLAR) block" }
        require(leaves.value().endsWith("_leaves")) { "${leaves.asString()} are not leaves" }
        require(sapling.id !in trees) { "a tree of ${sapling.id.asString()} is already registered" }
        trees[sapling.id] = Tree(sapling.id, log, leaves, type)
    }

    fun isEmpty() = trees.isEmpty()

    private val leafMaterials: Set<BlockType> get() = trees.values.mapTo(HashSet()) { it.leaves }

    /** The registered tree whose custom log keeps a leaf of [leaves] at [start] alive (or whose leaf was at [start]), or null. */
    private fun treeNear(start: Block, leaves: BlockType): Tree? {
        val candidates = trees.values.filter { it.leaves == leaves }
        if (candidates.isEmpty()) return null
        val world = start.world
        // vanilla's leaf distance: a log makes the leaf next to it 1, every leaf between adds 1, 7 decays
        val seen = HashSet<Long>()
        var frontier = listOf(start)
        seen += pack(start)
        for (depth in 0..5) {
            val next = ArrayList<Block>()
            for (leaf in frontier) for (face in FACES) {
                val neighbour = leaf.getRelative(face)
                if (!world.isChunkLoaded(neighbour.x shr 4, neighbour.z shr 4)) continue
                val spec = xyz.xenondevs.nova.world.block.host.nova.NovaCubes.specOf(neighbour.blockData)
                if (spec != null) {
                    candidates.firstOrNull { it.log.id == spec.id }?.let { return it }
                    continue
                }
                if (neighbour.blockType == leaves && seen.add(pack(neighbour))) next += neighbour
            }
            frontier = next
            if (frontier.isEmpty()) break
        }
        return null
    }

    private fun pack(block: Block): Long =
        (block.x.toLong() and 0x3FFFFFF) or ((block.z.toLong() and 0x3FFFFFF) shl 26) or ((block.y.toLong() and 0xFFF) shl 52)

    private val FACES = arrayOf(
        org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.NORTH,
        org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST
    )

    /** A leaf of a custom tree whose trunk still stands does not decay. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun decay(event: LeavesDecayEvent) {
        if (trees.isEmpty()) return
        val block = event.block
        val type = block.blockType
        if (type in leafMaterials && treeNear(block, type) != null) event.isCancelled = true
    }

    /** The leaves of a custom tree drop that tree's sapling where the game rolled its vanilla one. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun leafDrops(event: BlockDropItemEvent) {
        if (trees.isEmpty()) return
        val leaves = event.blockState.blockData.blockType
        if (leaves !in leafMaterials) return
        val saplings = event.items.filter { it.itemStack.itemType.key.value().endsWith("_sapling") && !it.itemStack.hasItemMeta() }
        if (saplings.isEmpty()) return
        val tree = treeNear(event.block, leaves) ?: return
        val own = xyz.xenondevs.nova.world.block.host.BlockRegistry[tree.sapling] ?: return
        for (item in saplings) item.itemStack = own.createItemStack(item.itemStack.amount)
    }

    fun tick() {
        if (trees.isEmpty()) return
        val random = ThreadLocalRandom.current()
        for (world in Bukkit.getWorlds()) for (chunk in world.loadedChunks) {
            for (cell in BlockStore.cellsOf(chunk)) {
                val tree = trees[cell.entry.spec.id] ?: continue
                if (random.nextDouble() >= RANDOM_TICK_CHANCE) continue
                // SaplingBlock.randomTick
                val block = world.getBlockAt(cell.x, cell.y, cell.z)
                if (block.getRelative(0, 1, 0).lightLevel >= 9 && random.nextInt(7) == 0) advance(block, tree)
            }
        }
    }

    /** Bone meal on a sapling: vanilla's 45 %; the bone meal is spent either way, as in vanilla. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun boneMeal(event: PlayerInteractEvent) {
        if (trees.isEmpty() || event.action != Action.RIGHT_CLICK_BLOCK || event.hand == null) return
        val item = event.item ?: return
        if (item.itemType != ItemType.BONE_MEAL) return
        val block = event.clickedBlock ?: return
        val tree = trees[BlockStore[block]?.spec?.id ?: return] ?: return
        event.isCancelled = true
        if (event.player.gameMode != GameMode.CREATIVE) item.amount -= 1
        if (event.hand == org.bukkit.inventory.EquipmentSlot.OFF_HAND) event.player.swingOffHand() else event.player.swingMainHand()
        block.world.spawnParticle(Particle.HAPPY_VILLAGER, block.location.add(0.5, 0.5, 0.5), 8, 0.3, 0.3, 0.3)
        if (ThreadLocalRandom.current().nextFloat() < 0.45f) advance(block, tree)
    }

    /** `SaplingBlock.advanceTree`: the first call sets the stage, the second grows the tree. */
    private fun advance(base: Block, tree: Tree) {
        if (BlockStore[base]?.spec?.id != tree.sapling) return
        val pos = Pos(base.world.uid, base.x, base.y, base.z)
        if (pos !in staged) {
            staged += pos
            return
        }
        if (grow(base, tree)) staged -= pos
    }

    /** Grows [tree] from the sapling at [base] with the game's tree generator; false (sapling untouched) when it does not fit. */
    private fun grow(base: Block, tree: Tree): Boolean {
        val spec = BlockStore[base]?.spec ?: return false
        val host = base.blockData
        val logs = ArrayList<Pair<Block, org.bukkit.block.data.BlockData>>()
        // the generator needs the sapling's cell empty, as vanilla's does (it restores the sapling when the tree does not fit)
        CustomBlocks.remove(base, drop = false)
        val grown = base.world.generateTree(base.location, java.util.Random(), tree.type, java.util.function.Predicate<org.bukkit.block.BlockState> { state ->
            val name = state.blockData.blockType.key.value().uppercase()
            when {
                name.endsWith("_LOG") || name.endsWith("_WOOD") -> {
                    logs += state.block to state.blockData
                    false
                }
                name.endsWith("_LEAVES") -> {
                    (tree.leaves.createBlockData() as? Leaves)?.let { data ->
                        // not persistent: the leaves decay once the trunk is gone, see [decay]
                        data.isPersistent = false
                        state.blockData = data
                    }
                    true
                }
                else -> true
            }
        })
        if (!grown) {
            CustomBlocks.place(base, spec, host)
            return false
        }
        for ([block, data] in logs) {
            val state = xyz.xenondevs.nova.world.block.host.nova.NovaCubes.stateFromHost(tree.log, data) ?: continue
            block.setBlockData(state, false)
        }
        base.world.spawnParticle(Particle.HAPPY_VILLAGER, base.location.add(0.5, 3.0, 0.5), 16, 0.8, 2.0, 0.8)
        return true
    }
}
