package xyz.xenondevs.nova.world.block.host.optimize

import xyz.xenondevs.nova.config.OptimizeConfig
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.nova.packetentity.MAX_PACKET_ENTITY_RENDER_DISTANCE
import xyz.xenondevs.nova.packetentity.MIN_PACKET_ENTITY_RENDER_DISTANCE
import xyz.xenondevs.nova.packetentity.packetEntityRenderDistance
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.runTaskTimer

/**
 * Applies adaptive PacketEntity render-distance management through **Nova's own
 * culling system**.
 *
 * Nova creates a PacketEntity per block, tracks them in a 16x16x16 section grid,
 * and sends each player only the entities within their [packetEntityRenderDistance].
 * This service manages that radius dynamically:
 *
 *  - radius source: client / server / min / max, plus margin,
 *  - lower and upper clamp (Nova's upper limit is 16),
 *  - hysteresis: avoids show/hide flicker when view distance oscillates at a boundary,
 *  - adaptive budget: shrinks radius when TPS drops and restores it once recovered.
 *
 * ## Preserving manual settings
 *
 * Nova stores the player's render distance in PDC (`/nova renderDistance`). If the
 * player set it manually, their choice is preserved while [OptimizeConfig.clientViewOverrideManual]
 * is disabled: we only manage the value if we wrote it, marked via `managedKey`.
 */
object ClientView : Listener {

    private val managedKey by lazy { NamespacedKey("nova", "render_distance_managed") }
    private val novaKey = NamespacedKey("nova", "entity_render_distance")

    /** Last managed radius applied for the player; compared to detect manual overrides. */
    private val applied = ConcurrentHashMap<UUID, Int>()

    /** Players excluded for this session because they set a manual radius. */
    private val manual: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    private var task: BukkitTask? = null
    @Volatile private var level = Adaptive.Level("normal", 1.0, false)
    @Volatile private var lastCostMs = 0.0

    private var statsApplied = 0L

    fun start() {
        stop()
        registerEvents()
        task = runTaskTimer(1L, OptimizeConfig.intervalTicks.get().coerceAtLeast(1).toLong(), ::tick)
    }

    fun stop() {
        task?.cancel()
        task = null
        org.bukkit.event.HandlerList.unregisterAll(this)
    }

    /** Restores managed render-distance values back to Nova defaults on shutdown. */
    fun restoreAll() {
        for (id in applied.keys.toList()) {
            val player = Bukkit.getPlayer(id) ?: continue
            if (player.packetEntityRenderDistance == applied[id]) {
                player.persistentDataContainer.remove(novaKey)
                player.persistentDataContainer.remove(managedKey)
            }
        }
        applied.clear()
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        applied.remove(event.player.uniqueId)
        manual.remove(event.player.uniqueId)
    }

    // -- decision -------------------------------------------------------------

    /** Computes target radius from source + margin, clamped to configured and Nova bounds. */
    fun targetRadius(player: Player, scale: Double): Int {
        val client = player.clientViewDistance
        val server = player.world.viewDistance
        val base = when (OptimizeConfig.clientViewSource.get().trim().lowercase()) {
            "server" -> server
            "min" -> minOf(client, server)
            "max" -> maxOf(client, server)
            else -> client
        } + OptimizeConfig.clientViewMargin.get()

        val min = OptimizeConfig.clientViewMinRadius.get().coerceAtLeast(1)
        val max = OptimizeConfig.clientViewMaxRadius.get().coerceAtLeast(min)
        val scaled = (base * scale).roundToInt()
        return scaled.coerceIn(min, max)
            .coerceIn(MIN_PACKET_ENTITY_RENDER_DISTANCE, MAX_PACKET_ENTITY_RENDER_DISTANCE)
    }

    private fun tick() {
        val started = System.nanoTime()
        try {
            updateLevel()
            if (!OptimizeConfig.clientViewEnabled.get()) return
            for (player in Bukkit.getOnlinePlayers()) {
                if (!OptimizeConfig.worldEnabled(player.world.name)) continue
                step(player)
            }
        } finally {
            val cost = (System.nanoTime() - started) / 1_000_000.0
            lastCostMs = lastCostMs * 0.9 + cost * 0.1
        }
    }

    private fun updateLevel() {
        if (!OptimizeConfig.adaptiveEnabled.get()) {
            level = Adaptive.Level("normal", 1.0, false)
            return
        }
        val next = Adaptive.levelFor(
            Bukkit.getTPS().firstOrNull() ?: 20.0,
            lastCostMs,
            OptimizeConfig.adaptiveMinTps.get(),
            OptimizeConfig.adaptiveCriticalTps.get(),
            OptimizeConfig.adaptiveEmergencyTps.get(),
            OptimizeConfig.adaptiveMaxMsPerTick.get(),
            OptimizeConfig.adaptiveMinScale.get()
        )
        if (next.name != level.name && OptimizeConfig.adaptiveLog.get())
            xyz.xenondevs.nova.LOGGER.info("Host engine adaptive budget: ${level.name} -> ${next.name} (scale ${"%.2f".format(next.scale)})")
        level = next
    }

    private fun step(player: Player) {
        val id = player.uniqueId
        val pdc = player.persistentDataContainer
        val current = player.packetEntityRenderDistance

        if (!OptimizeConfig.clientViewOverrideManual.get()) {
            // Manual override: Nova key is present without matching our managed marker.
            val lastApplied = applied[id] ?: pdc.get(managedKey, PersistentDataType.INTEGER)
            val hasNova = pdc.has(novaKey, PersistentDataType.INTEGER)
            if (id in manual) return
            if (lastApplied == null && hasNova) { manual += id; return }
            if (lastApplied != null && current != lastApplied) { manual += id; return }
        }

        val target = targetRadius(player, level.scale)
        val hysteresis = OptimizeConfig.clientViewHysteresis.get().coerceAtLeast(0)
        // Asymmetric show/hide hysteresis: growth applies immediately, shrinkage waits
        // unless hysteresis is exceeded; adaptive throttling (scale < 1) bypasses the delay.
        if (target == current) return
        if (target < current && current - target <= hysteresis && level.scale >= 1.0) return

        player.packetEntityRenderDistance = target
        applied[id] = target
        pdc.set(managedKey, PersistentDataType.INTEGER, target)
        statsApplied++
    }

    // -- reporting ------------------------------------------------------------

    fun report(): List<String> = listOf(
        "client view: " + if (OptimizeConfig.clientViewEnabled.get())
            "on (source ${OptimizeConfig.clientViewSource.get()}, Nova PacketEntity radius 0-16)" else "off",
        "adaptive budget: " + if (OptimizeConfig.adaptiveEnabled.get())
            "on, level ${level.name} (scale ${"%.2f".format(level.scale)}), controller cost ${"%.3f".format(lastCostMs)} ms"
        else "off",
        "stats: ${statsApplied} radius updates, ${applied.size} managed players, ${manual.size} manual players"
    )

    fun reportComponents(): List<net.kyori.adventure.text.Component> = listOf(
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.client_view.status",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            if (OptimizeConfig.clientViewEnabled.get()) {
                net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.client_view.on",
                    net.kyori.adventure.text.format.NamedTextColor.GREEN,
                    net.kyori.adventure.text.Component.text(OptimizeConfig.clientViewSource.get(), net.kyori.adventure.text.format.NamedTextColor.AQUA)
                )
            } else {
                net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.optimize.flag.off", net.kyori.adventure.text.format.NamedTextColor.RED)
            }
        ),
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.adaptive.status",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            if (OptimizeConfig.adaptiveEnabled.get()) {
                net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.adaptive.on",
                    net.kyori.adventure.text.format.NamedTextColor.GREEN,
                    net.kyori.adventure.text.Component.text(level.name, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text("%.2f".format(level.scale), net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text("%.3f".format(lastCostMs), net.kyori.adventure.text.format.NamedTextColor.AQUA)
                )
            } else {
                net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.optimize.flag.off", net.kyori.adventure.text.format.NamedTextColor.RED)
            }
        ),
        net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.client_view.stats",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(statsApplied, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(applied.size, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(manual.size, net.kyori.adventure.text.format.NamedTextColor.AQUA)
        )
    )

    fun census(): List<String> =
        Bukkit.getOnlinePlayers().map {
            "  ${it.name}: Nova radius ${it.packetEntityRenderDistance}, client ${it.clientViewDistance}, " +
                "server ${it.world.viewDistance}" + if (it.uniqueId in manual) " (manual)" else ""
        }

    fun censusComponents(): List<net.kyori.adventure.text.Component> =
        Bukkit.getOnlinePlayers().map {
            val key = if (it.uniqueId in manual) "command.nova.host_blocks.client_view.census_manual" else "command.nova.host_blocks.client_view.census"
            net.kyori.adventure.text.Component.translatable(
                key,
                net.kyori.adventure.text.format.NamedTextColor.GRAY,
                net.kyori.adventure.text.Component.text(it.name, net.kyori.adventure.text.format.NamedTextColor.WHITE),
                net.kyori.adventure.text.Component.text(it.packetEntityRenderDistance, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(it.clientViewDistance, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(it.world.viewDistance, net.kyori.adventure.text.format.NamedTextColor.AQUA)
            )
        }
}
