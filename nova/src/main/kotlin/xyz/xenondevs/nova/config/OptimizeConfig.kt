package xyz.xenondevs.nova.config

import xyz.xenondevs.commons.provider.Provider

/**
 * Configuration accessor for `configs/nova/host_engine.yml`.
 *
 * Every property returns a live-reloaded Nova [Provider] updated on `/nova reload configs`.
 */
object OptimizeConfig {

    private val config by lazy { CONFIGS["nova:host_engine"] }

    private inline fun <reified T : Any> value(default: T, vararg path: String): Lazy<Provider<T>> =
        lazy { config.entry<T>(default, *path) }

    /** Scale multiplier for thrown trident flight displays (`projectile.scale_multiplier`). */
    val projectileScale by value(1.0, "projectile", "scale_multiplier")

    /**
     * Server ticks the block update of a freshly drawn host cell is held back so its displays can render first
     * (`placement.reveal_hold_ticks`). Lower is a snappier placement, `0` disables the hold.
     */
    val revealHoldTicks by value(1, "placement", "reveal_hold_ticks")

    // -- optimize ------------------------------------------------------------
    val enabled by value(true, "optimize", "enabled")
    val worlds by value(emptyList<String>(), "optimize", "worlds")
    val intervalTicks by value(10, "optimize", "interval_ticks")

    // -- optimize.models -----------------------------------------------------
    val modelFaceCulling by value(true, "optimize", "models", "face_culling")

    // -- optimize.client_view ------------------------------------------------
    val clientViewEnabled by value(true, "optimize", "client_view", "enabled")
    val clientViewSource by value("client", "optimize", "client_view", "radius_source")
    val clientViewMargin by value(0, "optimize", "client_view", "margin_chunks")
    val clientViewHysteresis by value(1, "optimize", "client_view", "hysteresis_chunks")
    val clientViewMinRadius by value(2, "optimize", "client_view", "min_radius_chunks")
    val clientViewMaxRadius by value(16, "optimize", "client_view", "max_radius_chunks")
    val clientViewOverrideManual by value(false, "optimize", "client_view", "override_manual")

    // -- optimize.adaptive ---------------------------------------------------
    val adaptiveEnabled by value(true, "optimize", "adaptive", "enabled")
    val adaptiveMinTps by value(18.0, "optimize", "adaptive", "min_tps")
    val adaptiveCriticalTps by value(15.0, "optimize", "adaptive", "critical_tps")
    val adaptiveEmergencyTps by value(12.0, "optimize", "adaptive", "emergency_tps")
    val adaptiveMaxMsPerTick by value(3.0, "optimize", "adaptive", "max_ms_per_tick")
    val adaptiveMinScale by value(0.05, "optimize", "adaptive", "min_scale")
    val adaptiveLog by value(true, "optimize", "adaptive", "log_changes")

    // -- optimize.world_defaults ---------------------------------------------
    val worldAudit by value(true, "optimize", "world_defaults", "audit")
    val worldApply by value(false, "optimize", "world_defaults", "apply")
    val wdViewDistance by value(0, "optimize", "world_defaults", "view_distance")
    val wdSimulationDistance by value(0, "optimize", "world_defaults", "simulation_distance")
    val wdSendViewDistance by value(-1, "optimize", "world_defaults", "send_view_distance")
    val wdNoTickViewDistance by value(-1, "optimize", "world_defaults", "no_tick_view_distance")
    val wdKeepSpawnInMemory by value("default", "optimize", "world_defaults", "keep_spawn_in_memory")
    val wdAutoSave by value("default", "optimize", "world_defaults", "auto_save")
    val wdMonsterLimit by value(-1, "optimize", "world_defaults", "monster_spawn_limit")
    val wdAnimalLimit by value(-1, "optimize", "world_defaults", "animal_spawn_limit")
    val wdWaterAnimalLimit by value(-1, "optimize", "world_defaults", "water_animal_spawn_limit")
    val wdAmbientLimit by value(-1, "optimize", "world_defaults", "ambient_spawn_limit")
    val wdWaterAmbientLimit by value(-1, "optimize", "world_defaults", "water_ambient_spawn_limit")
    val wdTicksPerMonsterSpawns by value(-1, "optimize", "world_defaults", "ticks_per_monster_spawns")
    val wdTicksPerAnimalSpawns by value(-1, "optimize", "world_defaults", "ticks_per_animal_spawns")
    val wdTicksPerWaterSpawns by value(-1, "optimize", "world_defaults", "ticks_per_water_spawns")
    val wdTicksPerAmbientSpawns by value(-1, "optimize", "world_defaults", "ticks_per_ambient_spawns")

    // -- protection.drops ----------------------------------------------------
    val dropsKeep by value(false, "protection", "drops", "custom_items", "keep")
    val dropsFireproof by value(false, "protection", "drops", "custom_items", "fireproof")
    val dropsVoidGuard by value(false, "protection", "drops", "custom_items", "void_guard")

    /** Combined check for `optimize.enabled` and the configured world filter. */
    fun worldEnabled(name: String): Boolean =
        enabled.get() && worlds.get().let { it.isEmpty() || name in it }

    /** Tri-state config parser (`"default"` / `"true"` / `"false"`); unknown values fall back to `"default"`. */
    fun tri(raw: String): String = raw.trim().lowercase().let { if (it == "true" || it == "false") it else "default" }
}
