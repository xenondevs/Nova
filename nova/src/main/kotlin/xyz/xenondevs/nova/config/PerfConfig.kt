package xyz.xenondevs.nova.config

/**
 * Performance tuning constants.
 *
 * Declared as `const` because they are read on hot paths; the JIT inlines them.
 * Anything an operator may want to change lives in `configs/config.yml` instead
 * (see `xyz.xenondevs.nova.config.OptimizeConfig`).
 */
object PerfConfig {

    /**
     * Upper bound on chained neighbour updates triggered by a single change.
     *
     * Fence and wall networks propagate updates to their neighbours; this cap
     * stops a pathological case (long wall run driven by a piston) from locking
     * the server.
     */
    const val maxCascadeDepth: Int = 4

    /** Minimum delay between repeated guard warnings for one player, in milliseconds. */
    const val guardWarnCooldownMs: Long = 3_000L
}
