package xyz.xenondevs.nova.world.block.host.display

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ViewRangeTest {

    /**
     * The client draws a display within `viewRange * 64 * entityViewScale` blocks. Which displays a player has
     * is decided by the chunks they see, so the range must out-reach any render distance (32 chunks = 512 blocks)
     * even with the entity distance slider at its lowest (0.5).
     */
    @Test
    fun `display view range out-reaches the render distance`() {
        assertTrue(DisplayPackets.VIEW_RANGE * 64 * 0.5 >= 32 * 16)
    }

    @Test
    fun `x-ray cover lingers a few ticks only`() {
        assertTrue(DisplayManager.XRAY_COVER_TICKS in 2..20)
    }
}
