package xyz.xenondevs.nova.world.block.logic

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
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.PacketListener
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLevelParticlesPacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener
import xyz.xenondevs.nova.network.event.unregisterPacketListener
import xyz.xenondevs.nova.util.runTaskTimer
import xyz.xenondevs.nova.util.serverLevel
import xyz.xenondevs.nova.util.serverPlayer
import xyz.xenondevs.nova.world.block.NovaBlock
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The particles of blocks whose client-side state draws none of its own.
 *
 * The client takes the particles of breaking, mining, sprinting and landing from the block state it renders.
 * If that state is invisible (entity-backed blocks on a barrier) or its model is not the block's (a custom collider),
 * those particles are wrong or missing. For every [NovaBlock] that sets [NovaBlock.hitParticles] and is shown like
 * this, the effects are therefore produced here, with the numbers the game uses, as `item` particles of that item:
 *
 * * **break**: `ClientLevel.addDestroyBlockEffect`, the grid over every box of the collision shape
 *   (4×4×4 for a full block), each fragment thrown away from the center.
 * * **mining**: `ClientLevel.addBreakingBlockEffect`, one fragment just outside the face being dug, at power 0.2.
 * * **sprinting**: `Entity.spawnSprintParticle`, with its `canSpawnSprintParticle` conditions.
 * * **landing**: the `block` particles the server sends when an entity lands are taken out of the packet stream and
 *   replaced by the same number of fragments with the same spread.
 *
 * An item particle differs from a terrain particle in two ways: it is not tinted (terrain particles are drawn at
 * 60% brightness, so the item given as [NovaBlock.hitParticles] should have a correspondingly darkened texture),
 * and the client adds a tenth of a random motion to its velocity, whose mean is taken off here.
 */
internal object BlockParticles : PacketListener {

    private val random: ThreadLocalRandom
        get() = ThreadLocalRandom.current()

    private val landings = ConcurrentLinkedQueue<Landing>()
    private val lastPositions = HashMap<UUID, Location>()
    private var task: BukkitTask? = null

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    private fun init() {
        registerPacketListener()
        task = runTaskTimer(0, 1, ::tick)
    }

    @DisableFun
    private fun disable() {
        task?.cancel()
        task = null
        unregisterPacketListener()
        landings.clear()
        lastPositions.clear()
    }

    /**
     * Whether the effects of [state] are produced by this object: [state] belongs to a [NovaBlock] with
     * [NovaBlock.hitParticles] whose client-side state renders no terrain particles.
     */
    fun handles(state: BlockState): Boolean {
        val block = state.block as? NovaBlock
            ?: return false
        if (block.hitParticles == null)
            return false

        val clientside = block.clientsideBlockStates[state]
            ?: return false
        return clientside.renderShape == RenderShape.INVISIBLE || !clientside.shouldSpawnTerrainParticles()
    }

    private fun stackOf(state: BlockState): ItemStack? =
        (state.block as? NovaBlock)?.hitParticles?.createItemStack()

    private fun nmsState(block: Block): BlockState =
        block.world.serverLevel.getBlockState(BlockPos(block.x, block.y, block.z))

    /**
     * The boxes of the collision shape of [block], relative to the block.
     */
    private fun boxes(block: Block): List<DoubleArray> {
        val level = block.world.serverLevel
        val pos = BlockPos(block.x, block.y, block.z)
        val boxes = ArrayList<DoubleArray>(2)
        level.getBlockState(pos).getShape(level, pos).forAllBoxes { x1, y1, z1, x2, y2, z2 ->
            boxes += doubleArrayOf(x1, y1, z1, x2, y2, z2)
        }
        return boxes
    }

    /**
     * The velocity of a terrain particle: [xa], [ya], [za] plus noise, normalized to a random speed, plus a lift
     * of 0.1, then scaled by [power]. The velocity is written to [out], minus the mean of the random part
     * the client adds to the velocity of an item particle.
     */
    private fun terrainVelocity(xa: Double, ya: Double, za: Double, power: Float, out: DoubleArray) {
        val random = random
        var xd = xa + (random.nextFloat() * 2.0f - 1.0f) * 0.4f
        var yd = ya + (random.nextFloat() * 2.0f - 1.0f) * 0.4f
        var zd = za + (random.nextFloat() * 2.0f - 1.0f) * 0.4f
        val speed = ((random.nextFloat() + random.nextFloat() + 1.0f) * 0.15f).toDouble()
        val length = sqrt(xd * xd + yd * yd + zd * zd)
        if (length == 0.0) {
            xd = 0.0
            yd = 0.0
            zd = 0.0
        } else {
            xd = xd / length * speed * 0.4f
            yd = yd / length * speed * 0.4f
            zd = zd / length * speed * 0.4f
        }
        yd += 0.1f
        xd *= power
        yd = (yd - 0.1f) * power + 0.1f
        zd *= power
        out[0] = xd
        out[1] = yd - ITEM_NOISE_LIFT
        out[2] = zd
    }

    private fun send(viewer: Player, x: Double, y: Double, z: Double, velocity: DoubleArray, stack: ItemStack) {
        // with a count of 0, the client reads the offsets as the velocity
        viewer.spawnParticle(Particle.ITEM, x, y, z, 0, velocity[0], velocity[1], velocity[2], 1.0, stack)
    }

    private fun viewersOf(block: Block, range: Double): List<Player> =
        block.world.players.filter { it.location.distanceSquared(block.location.add(0.5, 0.5, 0.5)) < range * range }

    /**
     * Plays the break effect of [block] (`ClientLevel.addDestroyBlockEffect`) for everyone within 64 blocks,
     * except [excludedPlayer].
     */
    fun breakBurst(block: Block, state: BlockState, excludedPlayer: Player?) {
        val stack = stackOf(state) ?: return
        val viewers = viewersOf(block, BREAK_RANGE).filter { it != excludedPlayer }
        if (viewers.isEmpty())
            return

        val shape = boxes(block).ifEmpty { listOf(FULL_BLOCK) }
        val velocity = DoubleArray(3)
        for (box in shape) {
            val widthX = min(1.0, box[3] - box[0])
            val widthY = min(1.0, box[4] - box[1])
            val widthZ = min(1.0, box[5] - box[2])
            val countX = max(2, ceil(widthX / 0.25).toInt())
            val countY = max(2, ceil(widthY / 0.25).toInt())
            val countZ = max(2, ceil(widthZ / 0.25).toInt())
            for (xx in 0..<countX) for (yy in 0..<countY) for (zz in 0..<countZ) {
                val relX = (xx + 0.5) / countX
                val relY = (yy + 0.5) / countY
                val relZ = (zz + 0.5) / countZ
                val x = block.x + relX * widthX + box[0]
                val y = block.y + relY * widthY + box[1]
                val z = block.z + relZ * widthZ + box[2]
                for (viewer in viewers) {
                    terrainVelocity(relX - 0.5, relY - 0.5, relZ - 0.5, 1.0f, velocity)
                    send(viewer, x, y, z, velocity, stack)
                }
            }
        }
    }

    /**
     * Plays the mining effect of [block] (`ClientLevel.addBreakingBlockEffect`) for [player]:
     * one fragment just outside [face], at power 0.2.
     */
    fun crack(player: Player, block: Block, face: BlockFace) {
        val stack = stackOf(nmsState(block)) ?: return
        val shape = boxes(block)
        if (shape.isEmpty())
            return

        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var maxZ = -Double.MAX_VALUE
        for (box in shape) {
            minX = min(minX, box[0])
            minY = min(minY, box[1])
            minZ = min(minZ, box[2])
            maxX = max(maxX, box[3])
            maxY = max(maxY, box[4])
            maxZ = max(maxZ, box[5])
        }

        val random = random
        val d = 0.1f.toDouble()
        var x = block.x + random.nextDouble() * (maxX - minX - d * 2) + d + minX
        var y = block.y + random.nextDouble() * (maxY - minY - d * 2) + d + minY
        var z = block.z + random.nextDouble() * (maxZ - minZ - d * 2) + d + minZ
        when (face) {
            BlockFace.DOWN -> y = block.y + minY - d
            BlockFace.UP -> y = block.y + maxY + d
            BlockFace.NORTH -> z = block.z + minZ - d
            BlockFace.SOUTH -> z = block.z + maxZ + d
            BlockFace.WEST -> x = block.x + minX - d
            BlockFace.EAST -> x = block.x + maxX + d
            else -> Unit
        }

        val velocity = DoubleArray(3)
        terrainVelocity(0.0, 0.0, 0.0, 0.2f, velocity)
        send(player, x, y, z, velocity, stack)
    }

    // landing

    private class Landing(
        val viewer: UUID,
        val x: Double, val y: Double, val z: Double,
        val count: Int,
        val speed: Double,
        val state: BlockState
    )

    /**
     * The `block` particles the server sends when an entity lands on a block this object handles are invisible
     * on the client. They are taken out and queued; [drainLandings] sends the fragments instead.
     */
    @PacketHandler
    private fun handleLevelParticles(event: ClientboundLevelParticlesPacketEvent) {
        val particle = event.particle as? BlockParticleOption
            ?: return
        if (particle.type != ParticleTypes.BLOCK || !handles(particle.state))
            return

        event.isCancelled = true
        if (event.count > 0) {
            landings += Landing(
                event.player.uniqueId,
                event.x, event.y, event.z,
                event.count, event.xMaxSpeed.toDouble(),
                particle.state
            )
        }
    }

    private fun drainLandings() {
        while (true) {
            val landing = landings.poll() ?: return
            val viewer = Bukkit.getPlayer(landing.viewer) ?: continue
            if (landedOn(viewer.world, landing) == null)
                continue
            val stack = stackOf(landing.state) ?: continue

            val velocity = DoubleArray(3)
            val random = random
            repeat(landing.count) {
                terrainVelocity(
                    random.nextGaussian() * landing.speed,
                    random.nextGaussian() * landing.speed,
                    random.nextGaussian() * landing.speed,
                    1.0f, velocity
                )
                send(viewer, landing.x, landing.y, landing.z, velocity, stack)
            }
        }
    }

    /**
     * The block a landing particle packet came from. The game sends it at the feet of the entity, pulled to the edge of
     * the landed-on block if the entity's own column is another one. So it is one of the cells touching that point
     * below the feet whose state is the one of the packet.
     */
    private fun landedOn(world: World, landing: Landing): Block? {
        val level = world.serverLevel
        val xs = intArrayOf(floor(landing.x).toInt(), floor(landing.x - EDGE).toInt(), floor(landing.x + EDGE).toInt()).distinct()
        val zs = intArrayOf(floor(landing.z).toInt(), floor(landing.z - EDGE).toInt(), floor(landing.z + EDGE).toInt()).distinct()
        val ys = intArrayOf(
            floor(landing.y - 0.2).toInt(), floor(landing.y - 1.0e-5).toInt(),
            floor(landing.y - 0.500001).toInt(), floor(landing.y - 1.0).toInt()
        ).distinct()
        for (y in ys) for (x in xs) for (z in zs) {
            if (!world.isChunkLoaded(x shr 4, z shr 4))
                continue
            if (level.getBlockState(BlockPos(x, y, z)) === landing.state)
                return world.getBlockAt(x, y, z)
        }
        return null
    }

    // sprinting

    private fun tick() {
        drainLandings()
        tickSprinting()
    }

    /**
     * `Entity.spawnSprintParticle`, for every sprinting player standing on a block this object handles,
     * seen by the player and everyone who tracks them.
     */
    private fun tickSprinting() {
        val players = Bukkit.getOnlinePlayers()
        lastPositions.keys.retainAll(players.mapTo(HashSet()) { it.uniqueId })
        for (player in players) {
            val now = player.location
            val last = lastPositions.put(player.uniqueId, now)

            // Entity.canSpawnSprintParticle
            if (!player.isSprinting || player.isInWater || player.isInLava || player.isSneaking
                || player.isDead || player.gameMode == GameMode.SPECTATOR
            ) continue

            val handle = player.serverPlayer
            val pos = handle.onPosLegacy
            val state = handle.level().getBlockState(pos)
            if (!handles(state))
                continue
            val stack = stackOf(state) ?: continue

            // the client moves by its own delta movement; the server sees the step since the last tick
            val sameWorld = last != null && last.world == now.world
            val vx = if (sameWorld) now.x - last!!.x else 0.0
            val vz = if (sameWorld) now.z - last!!.z else 0.0

            val random = random
            var x = now.x + (random.nextDouble() - 0.5) * handle.bbWidth
            var z = now.z + (random.nextDouble() - 0.5) * handle.bbWidth
            if (now.blockX != pos.x)
                x = x.coerceIn(pos.x.toDouble(), pos.x + 1.0)
            if (now.blockZ != pos.z)
                z = z.coerceIn(pos.z.toDouble(), pos.z + 1.0)

            val velocity = DoubleArray(3)
            val viewers = listOf(player) + player.trackedBy
            for (viewer in viewers) {
                terrainVelocity(vx * -4.0, 1.5, vz * -4.0, 1.0f, velocity)
                send(viewer, x, now.y + 0.1, z, velocity, stack)
            }
        }
    }

    private val FULL_BLOCK = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)

    /**
     * The mean of the random tenth an item particle adds to its velocity (`0.1 ×` the 0.1 lift of `Particle`).
     */
    private const val ITEM_NOISE_LIFT = 0.01
    private const val BREAK_RANGE = 64.0
    private const val EDGE = 1.0e-4

}
