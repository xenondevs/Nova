package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.ui.waila.Recognition
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.nova.util.runTaskTimer

/**
 * Starts and stops the world side of the engine. Nothing runs when no addon registered a block.
 */
internal object Engine {

    // TrappedChests comes last: its chunk-load handler needs the cells ChunkListener read, and its
    // place handler needs the identity PlacementListener wrote, before either judges a chest
    private val listeners: List<Listener> = listOf(PlacementListener, WorldListener, ChunkListener, ViewerListener, CropTicker, TreeGrower, GravityListener, xyz.xenondevs.nova.world.block.host.particle.BlockParticles, xyz.xenondevs.nova.world.block.host.nova.NovaFallingWater, Recognition, TrappedChests)
    private var task: BukkitTask? = null
    private var ticks = 0L
    private var started = false

    fun start() {
        if (started || (BlockRegistry.isEmpty() && BlockRegistry.allNova().isEmpty() && xyz.xenondevs.nova.world.fluid.Fluids.isEmpty())) return
        started = true
        val nova = org.bukkit.Bukkit.getPluginManager().getPlugin("Nova") ?: error("Nova plugin is not loaded")
        listeners.forEach { org.bukkit.Bukkit.getPluginManager().registerEvents(it, nova) }
        Refresh.start()
        Reveal.start()
        xyz.xenondevs.nova.world.block.host.particle.BlockParticles.start()
        task = runTaskTimer(1L, 1L, ::tick)
        ChunkListener.enqueueLoaded()
        TrappedChests.start()
        xyz.xenondevs.nova.world.fluid.Fluids.start()
        GravityListener.readoptAll()
        xyz.xenondevs.nova.world.block.host.nova.NovaFallingWater.watchLoaded()
        LOGGER.info("engine: ${BlockRegistry.all().size} host-backed block(s), ${BlockRegistry.allNova().size} Nova cube(s), hosts ${BlockRegistry.hostMaterials().map { it.key().value() }.sorted()}")
    }

    private fun tick() {
        ticks++
        if (ticks % 100 == 50L) ChunkListener.rescanAroundPlayers()
        ChunkListener.tick()
        xyz.xenondevs.nova.world.block.host.nova.NovaFallingWater.tick()
        Reveal.tick()
        DisplayManager.tickLinger()
        xyz.xenondevs.nova.world.block.host.particle.BlockParticles.tick()
        Sweep.tick(ticks)
        if (ticks % 5 == 0L) GravityListener.sweep()
        if (ticks % CropTicker.PERIOD == 0L) CropTicker.tick()
        if (ticks % TreeGrower.PERIOD == 60L) TreeGrower.tick()
        if (ticks % 100 == 25L) TrappedChests.sweep()
        xyz.xenondevs.nova.world.fluid.Fluids.tick(ticks)
        if (ticks % 100 == 0L) {
            BlockStore.flush()
            xyz.xenondevs.nova.world.fluid.Fluids.flush()
        }
    }

    fun stop() {
        if (!started) return
        started = false
        task?.cancel()
        task = null
        listeners.forEach { HandlerList.unregisterAll(it) }
        Refresh.stop()
        Reveal.stop()
        xyz.xenondevs.nova.world.block.host.particle.BlockParticles.stop()
        GravityListener.clear()
        xyz.xenondevs.nova.world.block.host.nova.NovaFallingWater.clear()
        TrappedChests.stop()
        xyz.xenondevs.nova.world.fluid.Fluids.stop()
        ChunkListener.clear()
        BlockStore.flush()
        DisplayManager.clearAll()
        BlockStore.clear()
    }
}
