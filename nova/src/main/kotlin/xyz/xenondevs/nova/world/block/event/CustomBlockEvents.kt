package xyz.xenondevs.nova.world.block.event

import xyz.xenondevs.nova.world.block.host.BlockSpec
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/**
 * Called after the game has placed the host of a custom block and before the engine records
 * it as custom. Cancelling it cancels the vanilla placement as well.
 *
 * @property block the host cell that was placed (for a two-cell block, the cell vanilla reports)
 */
class CustomBlockPlaceEvent(
    val player: Player,
    val block: Block,
    val spec: BlockSpec
) : Event(), Cancellable {

    private var cancelled = false
    override fun isCancelled(): Boolean = cancelled
    override fun setCancelled(cancel: Boolean) { cancelled = cancel }

    override fun getHandlers(): HandlerList = HANDLER_LIST

    companion object {
        @JvmStatic val HANDLER_LIST = HandlerList()
        @JvmStatic fun getHandlerList(): HandlerList = HANDLER_LIST
    }
}

/**
 * Called when a player breaks a custom block, before the engine replaces the vanilla drops
 * with the block's own. Cancel [BlockBreakEvent][org.bukkit.event.block.BlockBreakEvent] to stop
 * the break; use this event to change [drops] or to react.
 *
 * @property drops the items about to drop; the list may be modified
 */
class CustomBlockBreakEvent(
    val player: Player?,
    val block: Block,
    val spec: BlockSpec,
    val drops: MutableList<org.bukkit.inventory.ItemStack>
) : Event() {

    override fun getHandlers(): HandlerList = HANDLER_LIST

    companion object {
        @JvmStatic val HANDLER_LIST = HandlerList()
        @JvmStatic fun getHandlerList(): HandlerList = HANDLER_LIST
    }
}
