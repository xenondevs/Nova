package xyz.xenondevs.nova.world.block.host.optimize

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers every band and boundary of [Adaptive.levelFor]. */
class AdaptiveTest {

    private fun level(tps: Double, costMs: Double) = Adaptive.levelFor(tps, costMs, 18.0, 15.0, 12.0, 3.0, 0.05)

    @Test fun healthyServerKeepsFullBudget() {
        assertEquals(1.0, level(20.0, 0.2).scale)
        assertEquals("normal", level(20.0, 0.2).name)
        assertFalse(level(20.0, 0.2).essentialsOnly)
        assertEquals(1.0, level(18.0, 0.0).scale)
    }

    @Test fun belowMinTpsHalves() {
        assertEquals(0.5, level(17.0, 0.0).scale)
        assertEquals("reduced", level(17.0, 0.0).name)
        assertFalse(level(17.0, 0.0).essentialsOnly)
        assertEquals(0.5, level(15.0, 0.0).scale)
    }

    @Test fun belowCriticalDropsToQuarter() {
        assertEquals(0.25, level(14.0, 0.0).scale)
        assertEquals(0.25, level(12.0, 0.0).scale)
        assertTrue(level(14.0, 0.0).essentialsOnly)
        assertFalse(level(16.0, 0.0).essentialsOnly)
    }

    @Test fun belowEmergencyKeepsOnlyEssentials() {
        val emergency = level(8.0, 0.0)
        assertEquals(0.05, emergency.scale)
        assertTrue(emergency.essentialsOnly)
        assertEquals("critical", emergency.name)
        val slight = level(20.0, 3.1)
        assertFalse(slight.essentialsOnly)
        assertTrue(slight.scale < 1.0 && slight.scale > 0.9)
        assertTrue(level(20.0, 30.0).essentialsOnly)
    }

    @Test fun ownCostCapsTheBudget() {
        assertEquals(0.5, level(20.0, 6.0).scale)
        assertEquals(0.25, level(20.0, 12.0).scale)
        assertEquals(1.0, level(20.0, 2.9).scale)
        assertEquals(1.0, Adaptive.levelFor(20.0, 500.0, 18.0, 15.0, 12.0, 0.0, 0.05).scale)
    }

    @Test fun nonsenseTpsIsTreatedAsHealthy() {
        assertEquals(1.0, level(Double.NaN, 0.0).scale)
        assertEquals(1.0, level(0.0, 0.0).scale)
    }
}
