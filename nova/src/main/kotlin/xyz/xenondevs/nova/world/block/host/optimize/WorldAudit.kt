package xyz.xenondevs.nova.world.block.host.optimize

import xyz.xenondevs.nova.config.OptimizeConfig
import java.io.File
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration

/**
 * Audits and optionally applies recommended server world configuration settings
 * (`paper-world-defaults.yml`, `paper-global.yml`, `spigot.yml`, `bukkit.yml`).
 */
object WorldAudit {

    /** Single configuration probe describing a file, key path, recommended value, and translation note key. */
    data class Probe(val file: String, val path: String, val recommended: String, val noteKey: String)

    private const val PAPER_WORLD = "config/paper-world-defaults.yml"
    private const val PAPER_GLOBAL = "config/paper-global.yml"
    private const val SPIGOT = "spigot.yml"
    private const val BUKKIT = "bukkit.yml"

    private fun noteKey(suffix: String) = "command.nova.host_blocks.world_audit.probe.$suffix"

    val probes: List<Probe> = listOf(
        Probe(PAPER_WORLD, "chunks.max-auto-save-chunks-per-tick", "24", noteKey("chunks_per_tick")),
        Probe(PAPER_WORLD, "chunks.prevent-moving-into-unloaded-chunks", "true", noteKey("unloaded_chunks")),
        Probe(PAPER_WORLD, "chunks.delay-chunk-unloads-by", "10s", noteKey("delay_chunk_unloads")),
        Probe(PAPER_WORLD, "chunks.auto-save-interval", "6000", noteKey("auto_save_interval")),
        Probe(PAPER_WORLD, "entities.spawning.per-player-mob-spawns", "true", noteKey("per_player_mob_spawns")),
        Probe(PAPER_WORLD, "entities.spawning.count-all-mobs-for-spawning", "false", noteKey("count_all_mobs")),
        Probe(PAPER_WORLD, "entities.spawning.alt-item-despawn-rate.enabled", "true", noteKey("alt_item_despawn")),
        Probe(PAPER_WORLD, "entities.behavior.disable-chest-cat-detection", "true", noteKey("disable_chest_cat")),
        Probe(PAPER_WORLD, "environment.optimize-explosions", "true", noteKey("optimize_explosions")),
        Probe(PAPER_WORLD, "collision.max-entity-collisions", "2", noteKey("max_entity_collisions")),
        Probe(PAPER_WORLD, "chunk-loading.target-player-chunk-send-rate", "100.0", noteKey("chunk_send_rate")),
        Probe(PAPER_WORLD, "chunk-loading.enable-frustum-priority", "true", noteKey("frustum_priority")),
        Probe(PAPER_WORLD, "misc.redstone-implementation", "ALTERNATE_CURRENT", noteKey("redstone_impl")),
        Probe(PAPER_GLOBAL, "misc.max-joins-per-tick", "3", noteKey("max_joins_per_tick")),
        Probe(SPIGOT, "world-settings.default.entity-activation-range.animals", "16", noteKey("lower_cpu")),
        Probe(SPIGOT, "world-settings.default.entity-activation-range.monsters", "24", noteKey("lower_cpu")),
        Probe(SPIGOT, "world-settings.default.entity-activation-range.misc", "8", noteKey("lower_cpu")),
        Probe(SPIGOT, "world-settings.default.entity-activation-range.water", "8", noteKey("lower_cpu")),
        Probe(SPIGOT, "world-settings.default.merge-radius.item", "3.5", noteKey("item_merge_radius")),
        Probe(SPIGOT, "world-settings.default.merge-radius.exp", "3.5", noteKey("exp_merge_radius")),
        Probe(SPIGOT, "world-settings.default.item-despawn-rate", "6000", noteKey("item_despawn_rate")),
        Probe(SPIGOT, "world-settings.default.max-entity-collisions", "2", noteKey("max_entity_collisions")),
        Probe(SPIGOT, "world-settings.default.ticks-per.hopper-transfer", "8", noteKey("hopper_transfer")),
        Probe(SPIGOT, "world-settings.default.ticks-per.hopper-check", "8", noteKey("hopper_check")),
        Probe(BUKKIT, "spawn-limits.monsters", "70", noteKey("spawn_limit_monsters")),
        Probe(BUKKIT, "spawn-limits.animals", "10", noteKey("spawn_limit_animals")),
        Probe(BUKKIT, "spawn-limits.water-animals", "5", noteKey("spawn_limit_water")),
        Probe(BUKKIT, "spawn-limits.ambient", "15", noteKey("spawn_limit_ambient")),
        Probe(BUKKIT, "chunk-gc.period-in-ticks", "400", noteKey("chunk_gc_period")),
        Probe(BUKKIT, "settings.save-user-cache-on-stop-only", "true", noteKey("save_user_cache")),
        Probe(BUKKIT, "ticks-per.autosave", "6000", noteKey("auto_save_interval")),
        Probe(PAPER_WORLD, "entities.spawning.despawn-ranges.monster.soft", "32", noteKey("despawn_soft")),
        Probe(PAPER_WORLD, "entities.spawning.despawn-ranges.monster.hard", "128", noteKey("despawn_hard")),
        Probe(PAPER_WORLD, "chunks.entity-per-chunk-save-limit.arrow", "16", noteKey("save_limit_arrow")),
        Probe(PAPER_WORLD, "chunks.entity-per-chunk-save-limit.experience-orb", "16", noteKey("save_limit_xp")),
        Probe(PAPER_WORLD, "chunks.entity-per-chunk-save-limit.falling-block", "16", noteKey("save_limit_falling")),
        Probe(PAPER_WORLD, "misc.region-file-cache-size", "256", noteKey("region_file_cache")),
        Probe(PAPER_GLOBAL, "packet-limiter.interval", "7.0", noteKey("packet_limiter_interval")),
        Probe(PAPER_GLOBAL, "packet-limiter.max-packet-rate", "500.0", noteKey("packet_limiter_rate")),
        Probe(SPIGOT, "world-settings.default.arrow-despawn-rate", "1200", noteKey("arrow_despawn")),
        Probe(SPIGOT, "world-settings.default.trident-despawn-rate", "1200", noteKey("trident_despawn")),
        Probe(SPIGOT, "world-settings.default.view-distance", "8", noteKey("view_distance"))
    )

    fun advice(): List<String> = listOf(
        "Recommended server settings (paper-world-defaults.yml / spigot.yml):",
        "  entities.activation-range.*            -> monsters 24-32, animals 16, misc 8, water 8",
        "  entities.spawn-limits.*                -> adjust per needs (mob/item/ambient)",
        "  entities.misc.item-despawn-rate        -> 6000",
        "  entities.misc.alt-item-despawn-rate.enabled -> true + stone/cobblestone 600",
        "  entities.misc.max-entity-collisions    -> 2 (1 on mob farms)",
        "  entities.misc.merge-radius.item        -> 3.5, merge-radius.exp -> 3.5",
        "  entities.misc.armor-stand-tick         -> false",
        "  entities.spawning.per-player-mob-spawns -> true",
        "  chunks.entity-per-chunk-save-limit.*   -> 16-32",
        "  chunks.max-auto-save-chunks-per-tick   -> 8-24, auto-save-interval -> 6000",
        "  chunks.delay-chunk-unloads-by          -> 10s",
        "  environment.optimize-explosions        -> true",
        "  redstone-implementation                -> ALTERNATE_CURRENT",
        "  misc.region-file-cache-size            -> 256",
        "  view-distance / simulation-distance    -> tune together (e.g. 8 / 6)",
        "  settings.save-empty-scoreboard-teams   -> true",
        "Nova: /nova renderDistance <0-16> (per player), host engine: /nova debug hostBlocks performance"
    )

    fun adviceComponents(): List<net.kyori.adventure.text.Component> = listOf(
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.header", net.kyori.adventure.text.format.NamedTextColor.AQUA),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.activation_range", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.spawn_limits", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.item_despawn", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.alt_item_despawn", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.collisions", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.merge_radius", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.armor_stand_tick", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.per_player_spawns", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.entity_save_limit", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.chunk_autosave", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.chunk_unload_delay", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.optimize_explosions", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.redstone", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.region_cache", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.distances", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.empty_teams", net.kyori.adventure.text.format.NamedTextColor.GRAY),
        net.kyori.adventure.text.Component.translatable("command.nova.host_blocks.world_advice.footer", net.kyori.adventure.text.format.NamedTextColor.YELLOW)
    )

    private val EMPTY: FileConfiguration = YamlConfiguration()

    fun audit(): List<String> = auditComponents().map {
        net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(it)
    }

    fun auditComponents(): List<net.kyori.adventure.text.Component> {
        val root = Bukkit.getWorldContainer()
        val lines = ArrayList<net.kyori.adventure.text.Component>()
        lines += net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.world_audit.header",
            net.kyori.adventure.text.format.NamedTextColor.AQUA,
            net.kyori.adventure.text.Component.text(root.path, net.kyori.adventure.text.format.NamedTextColor.WHITE)
        )
        val cache = LinkedHashMap<String, FileConfiguration>()
        val missingFiles = LinkedHashSet<String>()
        var deviations = 0
        var unreadable = 0
        var read = 0

        for (probe in probes) {
            var config = cache[probe.file]
            if (config == null) {
                val file = File(root, probe.file)
                if (!file.isFile) {
                    missingFiles += probe.file
                    cache[probe.file] = EMPTY
                    continue
                }
                config = runCatching { YamlConfiguration.loadConfiguration(file) }.getOrElse {
                    xyz.xenondevs.nova.LOGGER.warn("Host engine: could not read config (${probe.file}): ${it.message}")
                    EMPTY
                }
                cache[probe.file] = config
            }
            if (config === EMPTY) continue
            val raw = config.get(probe.path)
            read++
            if (raw == null) {
                unreadable++
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.world_audit.missing",
                    net.kyori.adventure.text.format.NamedTextColor.GRAY,
                    net.kyori.adventure.text.Component.text(probe.path, net.kyori.adventure.text.format.NamedTextColor.WHITE),
                    net.kyori.adventure.text.Component.text(probe.file, net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY),
                    net.kyori.adventure.text.Component.text(probe.recommended, net.kyori.adventure.text.format.NamedTextColor.GREEN),
                    net.kyori.adventure.text.Component.translatable(probe.noteKey, net.kyori.adventure.text.format.NamedTextColor.GRAY)
                )
                continue
            }
            val actual = raw.toString().trim()
            if (actual.equals(probe.recommended, ignoreCase = true) || numericEquals(actual, probe.recommended)) {
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.world_audit.ok",
                    net.kyori.adventure.text.format.NamedTextColor.GREEN,
                    net.kyori.adventure.text.Component.text(probe.path, net.kyori.adventure.text.format.NamedTextColor.WHITE),
                    net.kyori.adventure.text.Component.text(actual, net.kyori.adventure.text.format.NamedTextColor.AQUA)
                )
            } else {
                deviations++
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.world_audit.suggest",
                    net.kyori.adventure.text.format.NamedTextColor.YELLOW,
                    net.kyori.adventure.text.Component.text(probe.path, net.kyori.adventure.text.format.NamedTextColor.WHITE),
                    net.kyori.adventure.text.Component.text(actual, net.kyori.adventure.text.format.NamedTextColor.RED),
                    net.kyori.adventure.text.Component.text(probe.recommended, net.kyori.adventure.text.format.NamedTextColor.GREEN),
                    net.kyori.adventure.text.Component.translatable(probe.noteKey, net.kyori.adventure.text.format.NamedTextColor.GRAY)
                )
            }
        }
        for (file in missingFiles) {
            lines += net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.world_audit.no_file",
                net.kyori.adventure.text.format.NamedTextColor.GRAY,
                net.kyori.adventure.text.Component.text(file, net.kyori.adventure.text.format.NamedTextColor.WHITE)
            )
        }
        lines += net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.world_audit.summary",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(read, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(deviations, net.kyori.adventure.text.format.NamedTextColor.YELLOW),
            net.kyori.adventure.text.Component.text(unreadable, net.kyori.adventure.text.format.NamedTextColor.GRAY)
        )
        lines += net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.world_audit.note",
            net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY
        )
        return lines
    }

    private fun numericEquals(actual: String, recommended: String): Boolean {
        val a = actual.toDoubleOrNull() ?: return false
        val b = recommended.toDoubleOrNull() ?: return false
        return a == b
    }

    /**
     * Applies world defaults allowed by the Bukkit/Paper API when enabled (`optimize.world_defaults.apply: true`).
     */
    fun apply(): List<String> {
        val lines = ArrayList<String>()
        if (!OptimizeConfig.worldApply.get()) return lines
        val logger = xyz.xenondevs.nova.LOGGER

        fun int(lines: MutableList<String>, label: String, value: Int, enabled: Boolean, action: () -> Unit) {
            if (!enabled) return
            runCatching(action)
                .onSuccess { lines += "  $label = $value" }
                .onFailure {
                    lines += "  $label FAILED: ${it.message}"
                    logger.warn("Host engine: failed to apply world setting $label -> ${it.message}")
                }
        }

        val c = OptimizeConfig
        for (world in Bukkit.getWorlds()) {
            if (!c.worldEnabled(world.name)) continue
            lines += "world: ${world.name}"
            applyTo(world, lines, ::int)
        }
        if (lines.isNotEmpty()) logger.info("Host engine: applied world defaults (${lines.size} entries)")
        return lines
    }

    fun applyComponents(): List<net.kyori.adventure.text.Component> =
        apply().map { net.kyori.adventure.text.Component.text(it, net.kyori.adventure.text.format.NamedTextColor.GRAY) }

    private fun applyTo(
        world: World,
        lines: MutableList<String>,
        int: (MutableList<String>, String, Int, Boolean, () -> Unit) -> Unit
    ) {
        val c = OptimizeConfig
        val vd = c.wdViewDistance.get(); int(lines, "view-distance", vd, vd > 0) { world.viewDistance = vd }
        val sd = c.wdSimulationDistance.get(); int(lines, "simulation-distance", sd, sd > 0) { world.simulationDistance = sd }
        val svd = c.wdSendViewDistance.get(); int(lines, "send-view-distance", svd, svd >= 0) { world.sendViewDistance = svd }
        val ntd = c.wdNoTickViewDistance.get(); int(lines, "no-tick-view-distance", ntd, ntd >= 0) { world.noTickViewDistance = ntd }

        val keep = OptimizeConfig.tri(c.wdKeepSpawnInMemory.get())
        if (keep != "default") runCatching { world.keepSpawnInMemory = keep.toBoolean(); lines += "  keep-spawn-in-memory = $keep" }
        val save = OptimizeConfig.tri(c.wdAutoSave.get())
        if (save != "default") runCatching { world.isAutoSave = save.toBoolean(); lines += "  auto-save = $save" }

        val m = c.wdMonsterLimit.get(); int(lines, "monster-spawn-limit", m, m >= 0) { world.setSpawnLimit(org.bukkit.entity.SpawnCategory.MONSTER, m) }
        val a = c.wdAnimalLimit.get(); int(lines, "animal-spawn-limit", a, a >= 0) { world.setSpawnLimit(org.bukkit.entity.SpawnCategory.ANIMAL, a) }
        val wa = c.wdWaterAnimalLimit.get(); int(lines, "water-animal-spawn-limit", wa, wa >= 0) { world.setSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_ANIMAL, wa) }
        val am = c.wdAmbientLimit.get(); int(lines, "ambient-spawn-limit", am, am >= 0) { world.setSpawnLimit(org.bukkit.entity.SpawnCategory.AMBIENT, am) }
        val wam = c.wdWaterAmbientLimit.get(); int(lines, "water-ambient-spawn-limit", wam, wam >= 0) { world.setSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_AMBIENT, wam) }

        val tm = c.wdTicksPerMonsterSpawns.get(); int(lines, "ticks-per-monster-spawns", tm, tm >= 0) { world.setTicksPerSpawns(org.bukkit.entity.SpawnCategory.MONSTER, tm) }
        val ta = c.wdTicksPerAnimalSpawns.get(); int(lines, "ticks-per-animal-spawns", ta, ta >= 0) { world.setTicksPerSpawns(org.bukkit.entity.SpawnCategory.ANIMAL, ta) }
        val tw = c.wdTicksPerWaterSpawns.get(); int(lines, "ticks-per-water-spawns", tw, tw >= 0) { world.setTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_ANIMAL, tw) }
        val tam = c.wdTicksPerAmbientSpawns.get(); int(lines, "ticks-per-ambient-spawns", tam, tam >= 0) { world.setTicksPerSpawns(org.bukkit.entity.SpawnCategory.AMBIENT, tam) }
    }
}
