package xyz.xenondevs.nova.world.item.logic

import xyz.xenondevs.nova.config.OptimizeConfig
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Item
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityRemoveEvent
import org.bukkit.event.entity.ItemDespawnEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.runTaskTimer
import xyz.xenondevs.nova.world.item.itemType

/**
 * Drop protection for custom Nova items.
 *
 * Custom items have a non-`minecraft` [ItemType] namespace. Three protection
 * flags are configured under `protection.drops.custom_items.*` (all `false` by default):
 *
 *  - `keep`: prevents custom items from despawning due to age,
 *  - `fireproof`: protects against fire, lava, magma, cactus, and explosions,
 *  - `void_guard`: teleports items falling below world min-Y back to their last safe position.
 */
object DropGuard : Listener {

    private const val GUARD_LIMIT = 1024

    /** Tracked item -> last safe location (evicts oldest entries past [GUARD_LIMIT]). */
    private val guarded = LinkedHashMap<UUID, Location>()
    private var task: BukkitTask? = null
    private var statsRescued = 0L

    fun start() {
        stop()
        registerEvents()
        task = runTaskTimer(20L, 20L, ::tick)
    }

    fun stop() {
        task?.cancel()
        task = null
        org.bukkit.event.HandlerList.unregisterAll(this)
        guarded.clear()
    }

    fun isCustom(stack: ItemStack): Boolean =
        !stack.isEmpty && stack.itemType.key().namespace() != "minecraft"

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onItemSpawn(event: ItemSpawnEvent) {
        if (!OptimizeConfig.dropsVoidGuard.get()) return
        val item = event.entity
        if (isCustom(item.itemStack)) track(item)
    }

    /** Fire/lava/explosion/cactus: guarded custom items take no damage when protection is enabled. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        if (!OptimizeConfig.dropsFireproof.get()) return
        val item = event.entity as? Item ?: return
        when (event.cause) {
            EntityDamageEvent.DamageCause.FIRE,
            EntityDamageEvent.DamageCause.FIRE_TICK,
            EntityDamageEvent.DamageCause.LAVA,
            EntityDamageEvent.DamageCause.HOT_FLOOR,
            EntityDamageEvent.DamageCause.CONTACT,
            EntityDamageEvent.DamageCause.BLOCK_EXPLOSION,
            EntityDamageEvent.DamageCause.ENTITY_EXPLOSION ->
                if (isCustom(item.itemStack)) event.isCancelled = true
            else -> Unit
        }
    }

    /** Prevents custom item entities from despawning when configured. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDespawn(event: ItemDespawnEvent) {
        if (!OptimizeConfig.dropsKeep.get()) return
        if (isCustom(event.entity.itemStack)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRemove(event: EntityRemoveFromWorldEvent) {
        if (event.entity is Item) guarded.remove(event.entity.uniqueId)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRemove(event: EntityRemoveEvent) {
        if (event.entity is Item) guarded.remove(event.entity.uniqueId)
    }

    /** Clears tracked locations belonging to an unloaded chunk. */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onUnload(event: ChunkUnloadEvent) {
        val chunk = event.chunk
        guarded.values.removeIf {
            it.isWorldLoaded && it.world.uid == chunk.world.uid && (it.blockX shr 4) == chunk.x && (it.blockZ shr 4) == chunk.z
        }
    }

    private fun track(item: Item) {
        guarded[item.uniqueId] = item.location
        while (guarded.size > GUARD_LIMIT) {
            val it = guarded.keys.iterator()
            if (!it.hasNext()) return
            it.next(); it.remove()
        }
    }

    /** Refreshes the last safe location every second and rescues items falling into the void. */
    private fun tick() {
        if (!OptimizeConfig.dropsVoidGuard.get() || guarded.isEmpty()) return
        val iterator = guarded.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val item = Bukkit.getEntity(entry.key) as? Item
            if (item == null || item.isDead) { iterator.remove(); continue }
            val loc = item.location
            if (!loc.world.isChunkLoaded(loc.blockX shr 4, loc.blockZ shr 4)) continue
            if (loc.y < loc.world.minHeight) {
                val safe = entry.value
                if (safe.world == loc.world) {
                    item.teleport(safe)
                    statsRescued++
                } else iterator.remove()
            } else entry.setValue(loc.clone())
        }
    }

    fun census(): List<String> = listOf("  drop guards: ${guarded.size} tracked item(s)")

    fun censusComponents(): List<net.kyori.adventure.text.Component> = listOf(
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.drop_guard.census",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(guarded.size, net.kyori.adventure.text.format.NamedTextColor.AQUA)
        )
    )

    fun report(): List<String> = listOf(
        "drop shields (custom items): persistent ${flag(OptimizeConfig.dropsKeep.get())}, " +
            "fireproof ${flag(OptimizeConfig.dropsFireproof.get())}, void-guard ${flag(OptimizeConfig.dropsVoidGuard.get())}",
        "stats: rescued items $statsRescued, tracked items ${guarded.size}"
    )

    fun reportComponents(): List<net.kyori.adventure.text.Component> = listOf(
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.drop_guard.status",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            flagComponent(OptimizeConfig.dropsKeep.get()),
            flagComponent(OptimizeConfig.dropsFireproof.get()),
            flagComponent(OptimizeConfig.dropsVoidGuard.get())
        ),
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.drop_guard.stats",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(statsRescued, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(guarded.size, net.kyori.adventure.text.format.NamedTextColor.AQUA)
        )
    )

    private fun flag(on: Boolean) = if (on) "on" else "off"

    private fun flagComponent(on: Boolean) = net.kyori.adventure.text.Component.translatable(
        if (on) "command.nova.host_blocks.optimize.flag.on" else "command.nova.host_blocks.optimize.flag.off",
        if (on) net.kyori.adventure.text.format.NamedTextColor.GREEN else net.kyori.adventure.text.format.NamedTextColor.RED
    )
}
