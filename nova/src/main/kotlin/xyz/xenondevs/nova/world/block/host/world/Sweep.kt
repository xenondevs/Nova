package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.LOGGER

import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import java.util.ArrayDeque

/**
 * A slow safety net next to the event-driven redraws.
 *
 * Some host states change without any Bukkit event: a redstone lamp turning off four ticks
 * after its power went away, a campfire burning out, light changing under an opaque host.
 * The sweep walks every drawn cell round-robin at a small fixed budget and redraws it from
 * its live state; an unchanged cell costs one signature comparison.
 */
internal object Sweep {

    private const val PER_TICK = 48
    private const val REFILL_EVERY = 100L
    private const val ROUND_TICKS = 60

    private val queue = ArrayDeque<DisplayManager.CellRef>()

    fun tick(tick: Long) {
        // the exact check: any cell whose block no longer is what it was drawn for is redrawn this very tick
        try {
            DisplayManager.reconcile(tick)
        } catch (failure: Exception) {
            LOGGER.warn("reconcile failed", failure)
        }
        if (queue.isEmpty() && tick % REFILL_EVERY == 0L) queue.addAll(DisplayManager.cells())
        // a full round never takes more than about three seconds, however many cells are drawn
        var budget = maxOf(PER_TICK, queue.size / ROUND_TICKS + 1)
        while (budget-- > 0) {
            val ref = queue.poll() ?: return
            val block = Cells.block(ref.world, ref.packed) ?: continue
            DisplayManager.draw(block)
        }
    }
}
