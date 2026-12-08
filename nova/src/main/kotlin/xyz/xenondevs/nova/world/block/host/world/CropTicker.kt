package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.resources.builder.task.HostLookup
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Particle
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import java.util.concurrent.ThreadLocalRandom

/**
 * Growth of custom plants.
 *
 * - Stage counts are resolved from the pack build (the number of `<model>_stage_<n>`
 *   models that exist, see [xyz.xenondevs.nova.resources.builder.task.EnginePackTask]) or from the spec.
 * - [BlockSpec.Crop.growthSeconds] defines the average time per stage.
 * - Growth is a property of the cell (`age` in [BlockStore]), not of the host: the host's own
 *   random ticks never advance it and bone meal never spreads flowers around a custom plant.
 * - A cell has one display group, so a stage change replaces the old model cleanly.
 */
internal object CropTicker : Listener {

    /** Sampling period in ticks; one growth roll per plant per period. */
    const val PERIOD = 100

    fun stagesOf(spec: BlockSpec): Int =
        HostLookup.stages(spec.id.asString()) ?: spec.crop?.stages ?: 1

    /** Probability that a plant grows one stage in one [PERIOD]. */
    fun chance(crop: BlockSpec.Crop): Double =
        (PERIOD / (crop.growthSeconds * 20.0)).coerceIn(0.0, 1.0)

    fun tick() {
        val random = ThreadLocalRandom.current()
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) {
                for (cell in BlockStore.cellsOf(chunk)) {
                    val spec = cell.entry.spec
                    val crop = spec.crop ?: continue
                    if (cell.entry.age >= stagesOf(spec) - 1) continue
                    val block = world.getBlockAt(cell.x, cell.y, cell.z)
                    if (block.blockType !in spec.hostPlaced) continue
                    if (crop.minLight > 0 && block.lightLevel < crop.minLight) continue
                    if (random.nextDouble() >= chance(crop)) continue
                    grow(block, 1)
                }
            }
        }
    }

    /** Advances the plant at [block] by [steps]; returns whether it changed. */
    fun grow(block: org.bukkit.block.Block, steps: Int): Boolean {
        val entry = BlockStore[block] ?: return false
        val spec = entry.spec
        if (spec.crop == null) return false
        val max = stagesOf(spec) - 1
        val age = (entry.age + steps).coerceAtMost(max)
        if (age == entry.age) return false
        BlockStore.put(block, BlockStore.Entry(spec, age))
        Refresh.now(block)
        return true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun boneMeal(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK || event.hand == null) return
        val item = event.item ?: return
        if (item.itemType != ItemType.BONE_MEAL) return
        val block = event.clickedBlock ?: return
        val entry = BlockStore[block] ?: return
        // Only a crop keeps vanilla's bone meal away from its host (the engine owns its growth,
        // and the host's own bonemeal would scatter flowers around a custom plant). Every other
        // custom cell (a sea pickle, a lichen, a sapling, stacked petals) grows the vanilla way.
        if (entry.spec.crop == null) return
        event.isCancelled = true
        if (!grow(block, 1)) return
        if (event.player.gameMode != GameMode.CREATIVE) item.amount -= 1
        block.world.spawnParticle(Particle.HAPPY_VILLAGER, block.location.add(0.5, 0.5, 0.5), 8, 0.25, 0.25, 0.25)
        if (event.hand == EquipmentSlot.OFF_HAND) event.player.swingOffHand() else event.player.swingMainHand()
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun fertilize(event: BlockFertilizeEvent) {
        // same line as above: only crops are engine-grown
        if (BlockStore[event.block]?.spec?.crop != null) event.isCancelled = true
    }
}
