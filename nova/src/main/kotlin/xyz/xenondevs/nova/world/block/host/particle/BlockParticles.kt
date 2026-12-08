package xyz.xenondevs.nova.world.block.host.particle

import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.DisplayIds
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.display.Pieces
import xyz.xenondevs.nova.world.block.host.model.VanillaStates
import xyz.xenondevs.nova.resources.builder.task.HostLookup
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.state.BlockState
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockType
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.entity.CraftPlayer
import xyz.xenondevs.nova.util.nmsBlock
import xyz.xenondevs.nova.world.block.blockType
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageAbortEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLevelParticlesPacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener
import xyz.xenondevs.nova.network.event.unregisterPacketListener
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Particles of blocks whose host is hidden: custom blocks, and the genuine vanilla blocks of a host type, which a
 * mirror display draws (see [xyz.xenondevs.nova.world.block.host.BlockParticleEffects]).
 *
 * The client takes the particles of breaking, mining, sprinting and landing from the *host's* model, and the pack makes
 * its `particle` texture transparent. Every one of those effects is therefore produced here, with the game's own
 * numbers, as `item` particles whose stack carries the block's particle texture:
 *
 *  - **break** — `ClientLevel.addDestroyBlockEffect`: the grid over every box of the block's shape (4×4×4 = 64 for a
 *    full block), each fragment thrown away from the centre with the velocity `Particle`'s constructor gives it;
 *  - **mining** — `ClientLevel.addBreakingBlockEffect`, once per tick while the player digs: one fragment just outside
 *    the face being dug, at power 0.2; only the digging player sees it, as in vanilla;
 *  - **sprinting** — `Entity.spawnSprintParticle` with its `canSpawnSprintParticle` gate and `getOnPosLegacy` block,
 *    for the sprinting player and everyone who sees them;
 *  - **landing** — the server's own `LivingEntity.checkFallDamage` particles. The game sends `150 · min(0.2 + power /
 *    15, 2.5)` `block` particles of the landed-on host to everyone near; that packet is taken out and replaced, for the
 *    same player, by the same number of fragments with the same random spread. So every mob, every fall height
 *    (feather falling, boots, slow falling included) lands exactly like vanilla.
 *
 * An item particle differs from a terrain particle in two ways, both made up for: it is not tinted (terrain particles
 * are drawn at 60 % brightness, so the pack holds a darkened copy of each particle texture, [DisplayIds.particleItem]),
 * and it adds a tenth of a random motion to the velocity it is given (`BreakingItemParticle`), so the terrain
 * particle's velocity is drawn here and sent with that tenth's mean taken off.
 *
 * Main thread, except the packet handler, which only reads immutable data and queues.
 */
object BlockParticles : Listener, xyz.xenondevs.nova.network.event.PacketListener {

    private val random: ThreadLocalRandom get() = ThreadLocalRandom.current()

    // ---------------------------------------------------------------------------------------- the stack

    /** The stack whose model gives the particle texture of the block at [block], or null when it has none of ours. */
    fun stackOf(block: Block): ItemStack? {
        val nms = nmsState(block)
        val entry = BlockStore[block]
        val item = if (entry != null) {
            if (!entry.spec.particles) return null
            Pieces.custom(entry.spec, block.blockType, VanillaStates.ofNms(nms), entry.age).firstOrNull()?.item
        } else {
            if (block.blockType !in hosts) return null
            Pieces.mirror(block.blockType, VanillaStates.ofNms(nms)).firstOrNull()?.item
        } ?: return null
        val particle = if (HostLookup.hasParticle(item.asString())) DisplayIds.particleItem(item) else item
        return DisplayManager.stackFor(particle)
    }

    private fun nmsState(block: Block): BlockState =
        (block.world as CraftWorld).handle.getBlockState(BlockPos(block.x, block.y, block.z))

    /** The boxes of the block's shape, block-relative, as `ClientLevel.addDestroyBlockEffect` walks them. */
    private fun boxes(block: Block): List<DoubleArray> {
        val level = (block.world as CraftWorld).handle
        val pos = BlockPos(block.x, block.y, block.z)
        val out = ArrayList<DoubleArray>(2)
        level.getBlockState(pos).getShape(level, pos).forAllBoxes { x1, y1, z1, x2, y2, z2 ->
            out += doubleArrayOf(x1, y1, z1, x2, y2, z2)
        }
        return out
    }

    // ------------------------------------------------------------------------------------- the velocity

    /**
     * `Particle(level, x, y, z, xa, ya, za)`: the given direction plus noise, normalised to a random speed, plus a
     * lift of 0.1, then `setPower`. Returned as the velocity to send in an `item` particle: `BreakingItemParticle`
     * adds `0.1 ×` a random motion of its own whose mean is `(0, 0.01, 0)`, which is taken off here.
     */
    private fun terrainVelocity(xa: Double, ya: Double, za: Double, power: Float, out: DoubleArray) {
        val r = random
        var xd = xa + (r.nextFloat() * 2.0f - 1.0f) * 0.4f
        var yd = ya + (r.nextFloat() * 2.0f - 1.0f) * 0.4f
        var zd = za + (r.nextFloat() * 2.0f - 1.0f) * 0.4f
        val speed = ((r.nextFloat() + r.nextFloat() + 1.0f) * 0.15f).toDouble()
        val dd = sqrt(xd * xd + yd * yd + zd * zd)
        if (dd == 0.0) {
            xd = 0.0; yd = 0.0; zd = 0.0
        } else {
            xd = xd / dd * speed * 0.4f
            yd = yd / dd * speed * 0.4f
            zd = zd / dd * speed * 0.4f
        }
        yd += 0.1f
        // setPower
        xd *= power
        yd = (yd - 0.1f) * power + 0.1f
        zd *= power
        out[0] = xd
        out[1] = yd - ITEM_NOISE_LIFT
        out[2] = zd
    }

    private fun send(viewer: Player, x: Double, y: Double, z: Double, v: DoubleArray, stack: ItemStack) {
        // count 0: the client takes the offsets as the velocity (times the speed, 1)
        viewer.spawnParticle(Particle.ITEM, x, y, z, 0, v[0], v[1], v[2], 1.0, stack)
    }

    // --------------------------------------------------------------------------------------- the effects

    /**
     * `ClientLevel.addDestroyBlockEffect`, sent to everyone within the 64 blocks the game sends a `2001` level event
     * to. [breaker] is accepted for the API's sake: the breaking player's client draws the effect from the hidden
     * host itself, so it gets these particles like everyone else.
     */
    fun breakBurst(block: Block, stack: ItemStack, breaker: Player?) {
        val viewers = viewersOf(block.world, block.x + 0.5, block.y + 0.5, block.z + 0.5, BREAK_RANGE)
        if (viewers.isEmpty()) return
        val shape = boxes(block).ifEmpty { listOf(FULL_BLOCK) }
        val v = DoubleArray(3)
        for (box in shape) {
            val widthX = min(1.0, box[3] - box[0])
            val widthY = min(1.0, box[4] - box[1])
            val widthZ = min(1.0, box[5] - box[2])
            val countX = max(2, ceil(widthX / 0.25).toInt())
            val countY = max(2, ceil(widthY / 0.25).toInt())
            val countZ = max(2, ceil(widthZ / 0.25).toInt())
            for (xx in 0 until countX) for (yy in 0 until countY) for (zz in 0 until countZ) {
                val relX = (xx + 0.5) / countX
                val relY = (yy + 0.5) / countY
                val relZ = (zz + 0.5) / countZ
                val x = block.x + relX * widthX + box[0]
                val y = block.y + relY * widthY + box[1]
                val z = block.z + relZ * widthZ + box[2]
                for (viewer in viewers) {
                    terrainVelocity(relX - 0.5, relY - 0.5, relZ - 0.5, 1.0f, v)
                    send(viewer, x, y, z, v, stack)
                }
            }
        }
    }

    /** `ClientLevel.addBreakingBlockEffect`: one fragment just outside [face], power 0.2. Only [viewer] sees it. */
    fun crack(block: Block, face: BlockFace, stack: ItemStack, viewer: Player? = null) {
        val shape = boxes(block)
        if (shape.isEmpty()) return
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        for (b in shape) {
            minX = min(minX, b[0]); minY = min(minY, b[1]); minZ = min(minZ, b[2])
            maxX = max(maxX, b[3]); maxY = max(maxY, b[4]); maxZ = max(maxZ, b[5])
        }
        val r = random
        val d = 0.1f.toDouble()
        var x = block.x + r.nextDouble() * (maxX - minX - d * 2) + d + minX
        var y = block.y + r.nextDouble() * (maxY - minY - d * 2) + d + minY
        var z = block.z + r.nextDouble() * (maxZ - minZ - d * 2) + d + minZ
        when (face) {
            BlockFace.DOWN -> y = block.y + minY - d
            BlockFace.UP -> y = block.y + maxY + d
            BlockFace.NORTH -> z = block.z + minZ - d
            BlockFace.SOUTH -> z = block.z + maxZ + d
            BlockFace.WEST -> x = block.x + minX - d
            BlockFace.EAST -> x = block.x + maxX + d
            else -> Unit
        }
        val v = DoubleArray(3)
        val targets = viewer?.let { listOf(it) } ?: viewersOf(block.world, x, y, z, CRACK_RANGE)
        for (target in targets) {
            terrainVelocity(0.0, 0.0, 0.0, 0.2f, v)
            send(target, x, y, z, v, stack)
        }
    }

    /**
     * `Entity.spawnSprintParticle` of [entity] at [at] moving by [vx]/[vz] per tick, on the block [onPos] it stands
     * on, sent to [viewers]. The particle is a terrain particle *without* the random part: vanilla passes its
     * velocity straight through the same constructor, so it gets the same treatment.
     */
    private fun sprint(at: Location, width: Double, onPos: Block, vx: Double, vz: Double, stack: ItemStack, viewers: Collection<Player>) {
        val r = random
        var x = at.x + (r.nextDouble() - 0.5) * width
        var z = at.z + (r.nextDouble() - 0.5) * width
        if (at.blockX != onPos.x) x = x.coerceIn(onPos.x.toDouble(), onPos.x + 1.0)
        if (at.blockZ != onPos.z) z = z.coerceIn(onPos.z.toDouble(), onPos.z + 1.0)
        val v = DoubleArray(3)
        for (viewer in viewers) {
            terrainVelocity(vx * -4.0, 1.5, vz * -4.0, 1.0f, v)
            send(viewer, x, at.y + 0.1, z, v, stack)
        }
    }

    /** Public form of the sprint dust, for the API: one fragment kicked up at [at], seen by everyone near. */
    fun sprint(at: Location, vx: Double, vz: Double, stack: ItemStack) {
        val viewers = viewersOf(at.world, at.x, at.y, at.z, CRACK_RANGE)
        sprint(at, 0.6, at.clone().subtract(0.0, 0.2, 0.0).block, vx, vz, stack, viewers)
    }

    /**
     * The landing burst of `LivingEntity.checkFallDamage` for [viewers]: [count] fragments at [x]/[y]/[z], each with
     * the gaussian speed (`maxSpeed` [speed]) the client draws for a counted particle packet.
     */
    private fun landing(x: Double, y: Double, z: Double, count: Int, speed: Double, stack: ItemStack, viewers: Collection<Player>) {
        val r = random
        val v = DoubleArray(3)
        for (viewer in viewers) repeat(count) {
            terrainVelocity(r.nextGaussian() * speed, r.nextGaussian() * speed, r.nextGaussian() * speed, 1.0f, v)
            send(viewer, x, y, z, v, stack)
        }
    }

    /** Public form of the landing burst: [strength] is vanilla's `min(0.2 + power / 15, 2.5)`. */
    fun landing(at: Location, strength: Double, stack: ItemStack) {
        val count = (150.0 * strength.coerceIn(0.0, 2.5)).toInt()
        landing(at.x, at.y, at.z, count, 0.15f.toDouble(), stack, viewersOf(at.world, at.x, at.y, at.z, LANDING_RANGE))
    }

    private fun viewersOf(world: World, x: Double, y: Double, z: Double, range: Double): List<Player> =
        world.players.filter {
            val l = it.location
            val dx = l.x - x; val dy = l.y - y; val dz = l.z - z
            dx * dx + dy * dy + dz * dz < range * range
        }

    // --------------------------------------------------------------------------------- vanilla host breaks

    /**
     * A genuine vanilla block of a host type is drawn by a mirror display, and its own particles are hidden like a
     * custom block's: give it its break burst. Custom blocks get theirs from the engine's break handling.
     */
    /**
     * Cells of custom blocks that are breaking in this very tick. The engine removes a block's record while it handles
     * the break event, and a later handler of the same event would then take the still-standing host for a genuine
     * vanilla block and burst its look (the host's, which the player never saw) on top of the custom block's burst.
     * [markCustomBreak] is called before the record goes, [vanillaHostBroken]/[vanillaHostDestroyed] skip a marked
     * cell, and the set is emptied every tick.
     */
    private val customBreaks = HashSet<Block>()
    private val suppressedDestroys = HashSet<Pair<UUID, Long>>()
    private val suppressedLevelEvents = java.util.concurrent.ConcurrentHashMap<Pair<UUID, Long>, Int>()

    fun markCustomBreak(block: Block) {
        customBreaks += block
    }

    /**
     * Marks a two-cell block's partner cell so its automatic cascade break emits neither a second vanilla
     * `2001` level event (duplicate break sound) nor the host's own break particles.
     */
    fun suppressPartnerBreak(block: Block) {
        val key = block.world.uid to xyz.xenondevs.nova.world.block.host.store.BlockStore.pack(block.x, block.y, block.z)
        suppressedDestroys += key
        suppressedLevelEvents[key] = clock + 2
    }

    @JvmStatic
    fun isSuppressedLevelEvent(worldId: UUID, x: Int, y: Int, z: Int): Boolean {
        if (suppressedLevelEvents.isEmpty()) return false
        val key = worldId to xyz.xenondevs.nova.world.block.host.store.BlockStore.pack(x, y, z)
        val until = suppressedLevelEvents[key] ?: return false
        return until >= clock
    }

    fun consumeSuppressedDestroy(block: Block): Boolean {
        val key = block.world.uid to xyz.xenondevs.nova.world.block.host.store.BlockStore.pack(block.x, block.y, block.z)
        return suppressedDestroys.remove(key)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun vanillaHostBroken(event: BlockBreakEvent) {
        val block = event.block
        if (customBreaks.contains(block) || block.blockType !in hosts || BlockStore[block] != null) return
        stackOf(block)?.let { breakBurst(block, it, event.player) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun vanillaHostDestroyed(event: com.destroystokyo.paper.event.block.BlockDestroyEvent) {
        val block = event.block
        if (customBreaks.contains(block) || !event.playEffect() || block.blockType !in hosts || BlockStore[block] != null) return
        stackOf(block)?.let { breakBurst(block, it, null) }
    }

    // ----------------------------------------------------------------------------------------- mining

    private class Mining(val block: Block, val face: BlockFace, val started: Int)

    private val mining = HashMap<UUID, Mining>()
    @Volatile
    private var clock = 0

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun startMining(event: BlockDamageEvent) {
        val block = event.block
        if (event.instaBreak || event.player.gameMode == GameMode.CREATIVE) return
        if (BlockStore[block] == null && block.blockType !in hosts) return
        mining[event.player.uniqueId] = Mining(block, event.blockFace, clock)
    }

    @EventHandler
    fun stopMining(event: BlockDamageAbortEvent) {
        mining.remove(event.player.uniqueId)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun brokenWhileMining(event: BlockBreakEvent) {
        mining.remove(event.player.uniqueId)
    }

    @EventHandler
    fun quit(event: PlayerQuitEvent) {
        mining.remove(event.player.uniqueId)
        lastPositions.remove(event.player.uniqueId)
    }

    // ------------------------------------------------------------------------------------------ landing

    private class Landing(val viewer: UUID, val x: Double, val y: Double, val z: Double, val count: Int, val speed: Double, val state: BlockState)

    private val landings = ConcurrentLinkedQueue<Landing>()

    /** NMS blocks of the hosts in use; read by the packet handler on network threads, so it is replaced, never changed. */
    @Volatile
    private var hostBlocks: Set<net.minecraft.world.level.block.Block> = emptySet()

    @Volatile
    private var hosts: Set<BlockType> = emptySet()

    /**
     * The `block` particles the server sends for a hidden host are invisible: they are taken out, and the main thread
     * sends the block's own fragments instead ([drainLandings]).
     */
    @PacketHandler
    private fun particles(event: ClientboundLevelParticlesPacketEvent) {
        val particle = event.particle as? BlockParticleOption ?: return
        if (particle.type != ParticleTypes.BLOCK) return
        val state = particle.state
        if (state.block !in hostBlocks) return
        event.isCancelled = true
        if (event.count <= 0) return
        landings += Landing(
            event.player.uniqueId, event.x, event.y, event.z, event.count,
            event.xMaxSpeed.toDouble(), state
        )
    }

    @PacketHandler
    private fun levelEvent(event: xyz.xenondevs.nova.network.event.clientbound.ClientboundLevelEventPacketEvent) {
        if (event.type != 2001 || suppressedLevelEvents.isEmpty()) return
        val pos = event.pos
        val key = event.player.world.uid to xyz.xenondevs.nova.world.block.host.store.BlockStore.pack(pos.x, pos.y, pos.z)
        val until = suppressedLevelEvents[key] ?: return
        if (until >= clock) event.isCancelled = true
    }

    private fun drainLandings() {
        while (true) {
            val landing = landings.poll() ?: return
            val viewer = Bukkit.getPlayer(landing.viewer) ?: continue
            val block = landedOn(viewer.world, landing) ?: continue
            val stack = stackOf(block) ?: continue
            landing(landing.x, landing.y, landing.z, landing.count, landing.speed, stack, listOf(viewer))
        }
    }

    /**
     * The block a landing particle packet came from. The game sends it at the entity's feet, pulled to the edge of the
     * landed-on block when the entity's own column is another one, so the block is one of the cells touching that
     * point below the feet whose state is the packet's.
     */
    private fun landedOn(world: World, landing: Landing): Block? {
        val level = (world as CraftWorld).handle
        val xs = intArrayOf(floorOf(landing.x), floorOf(landing.x - EDGE), floorOf(landing.x + EDGE)).distinct()
        val zs = intArrayOf(floorOf(landing.z), floorOf(landing.z - EDGE), floorOf(landing.z + EDGE)).distinct()
        val ys = intArrayOf(floorOf(landing.y - 0.2), floorOf(landing.y - 1.0e-5), floorOf(landing.y - 0.500001), floorOf(landing.y - 1.0)).distinct()
        for (y in ys) for (x in xs) for (z in zs) {
            if (!world.isChunkLoaded(x shr 4, z shr 4)) continue
            if (level.getBlockState(BlockPos(x, y, z)) === landing.state) return world.getBlockAt(x, y, z)
        }
        return null
    }

    private fun floorOf(value: Double): Int = kotlin.math.floor(value).toInt()

    // ------------------------------------------------------------------------------------------- the tick

    private val lastPositions = HashMap<UUID, Location>()
    private var registered = false

    fun start() {
        hosts = BlockRegistry.hiddenHostMaterials()
        hostBlocks = hosts.mapTo(HashSet()) { it.nmsBlock }
        if (!registered) {
            with(this) { registerPacketListener() }
            registered = true
        }
    }

    fun stop() {
        if (registered) {
            with(this) { unregisterPacketListener() }
            registered = false
        }
        hostBlocks = emptySet()
        hosts = emptySet()
        mining.clear()
        lastPositions.clear()
        landings.clear()
        customBreaks.clear()
        suppressedDestroys.clear()
        suppressedLevelEvents.clear()
    }

    /** Once per server tick: landing bursts, the crack of everyone digging and the dust of everyone sprinting. */
    fun tick() {
        clock++
        customBreaks.clear()
        suppressedDestroys.clear()
        if (suppressedLevelEvents.isNotEmpty()) {
            val now = clock
            suppressedLevelEvents.entries.removeIf { it.value < now }
        }
        drainLandings()
        tickMining()
        tickSprinting()
    }

    private fun tickMining() {
        if (mining.isEmpty()) return
        val it = mining.entries.iterator()
        while (it.hasNext()) {
            val [id, m] = it.next()
            val player = Bukkit.getPlayer(id)
            if (player == null || !player.isOnline || player.world != m.block.world || clock - m.started > MAX_MINING_TICKS) {
                it.remove(); continue
            }
            val stack = stackOf(m.block)
            if (stack == null) { it.remove(); continue }
            crack(m.block, m.face, stack, player)
        }
    }

    private fun tickSprinting() {
        for (player in Bukkit.getOnlinePlayers()) {
            val now = player.location
            val last = lastPositions.put(player.uniqueId, now)
            // Entity.canSpawnSprintParticle
            if (!player.isSprinting || player.isInWater || player.gameMode == GameMode.SPECTATOR || player.isSneaking ||
                player.isInLava || player.isDead
            ) continue
            val handle = (player as CraftPlayer).handle
            val pos = handle.onPosLegacy
            val onBlock = player.world.getBlockAt(pos.x, pos.y, pos.z)
            if (onBlock.blockType !in hosts && BlockStore[onBlock] == null) continue
            val state = handle.level().getBlockState(pos)
            if (state.renderShape == RenderShape.INVISIBLE) continue
            val stack = stackOf(onBlock) ?: continue
            // the client moves by its own delta movement; the server sees it as the step since the last tick
            val vx = if (last != null && last.world == now.world) now.x - last.x else 0.0
            val vz = if (last != null && last.world == now.world) now.z - last.z else 0.0
            val viewers = ArrayList<Player>(player.trackedBy.size + 1)
            viewers += player
            viewers += player.trackedBy
            sprint(now, handle.bbWidth.toDouble(), onBlock, vx, vz, stack, viewers)
        }
    }

    private val FULL_BLOCK = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)

    /** Mean of the random tenth an item particle adds to its velocity (`0.1 ×` the 0.1 lift of `Particle`). */
    private const val ITEM_NOISE_LIFT = 0.01
    private const val BREAK_RANGE = 64.0
    private const val CRACK_RANGE = 32.0
    private const val LANDING_RANGE = 32.0
    private const val EDGE = 1.0e-4
    private const val MAX_MINING_TICKS = 20 * 60 * 5
}
