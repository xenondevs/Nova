package xyz.xenondevs.nova.world.block.host.optimize

/**
 * Pure server-tick budget decision helper (requires no live server state).
 */
object Adaptive {

    /** Active budget level: name, scale factor, and whether non-essential updates are skipped. */
    data class Level(val name: String, val scale: Double, val essentialsOnly: Boolean)

    /**
     * @param tps 1-minute server TPS (default 20 when unknown)
     * @param costMs measured average controller tick duration (ms)
     * @param minTps threshold below which render radius scales down to 50%
     * @param criticalTps threshold below which render radius scales down to 25%
     * @param emergencyTps threshold below which render radius drops to [minScale]
     * @param maxMsPerTick upper budget for own tick cost (0 = unlimited)
     * @param minScale lower clamp on the computed scale
     */
    fun levelFor(
        tps: Double,
        costMs: Double,
        minTps: Double,
        criticalTps: Double,
        emergencyTps: Double,
        maxMsPerTick: Double,
        minScale: Double
    ): Level {
        val floor = minScale.coerceIn(0.0, 1.0)
        val healthy = if (!tps.isFinite() || tps <= 0.0) 20.0 else tps
        val tpsScale = when {
            healthy >= minTps -> 1.0
            healthy >= criticalTps -> 0.5
            healthy >= emergencyTps -> 0.25
            else -> floor
        }
        var costScale = 1.0
        if (maxMsPerTick > 0.0 && costMs.isFinite() && costMs > maxMsPerTick)
            costScale = (maxMsPerTick / costMs).coerceIn(floor, 1.0)
        val scale = minOf(tpsScale, costScale).coerceIn(floor, 1.0)
        val essentialsOnly = healthy < criticalTps || scale < 0.25
        val name = if (scale >= 1.0) "normal" else if (essentialsOnly) "critical" else "reduced"
        return Level(name, scale, essentialsOnly)
    }
}
