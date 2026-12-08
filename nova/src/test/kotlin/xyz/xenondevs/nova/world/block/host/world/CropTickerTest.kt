package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.BlockSpec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CropTickerTest {

    @Test fun chanceIsOneRollPerPeriod() {
        // 270 s = 5400 ticks; a roll every 100 ticks -> 100/5400
        assertEquals(100.0 / 5400.0, CropTicker.chance(BlockSpec.Crop(growthSeconds = 270.0, stages = 3)), 1e-12)
    }

    @Test fun chanceIsClamped() {
        assertEquals(1.0, CropTicker.chance(BlockSpec.Crop(growthSeconds = 0.1)))
    }

    @Test fun cropRejectsNonsense() {
        assertFailsWith<IllegalArgumentException> { BlockSpec.Crop(growthSeconds = 0.0) }
        assertFailsWith<IllegalArgumentException> { BlockSpec.Crop(stages = 0) }
    }
}
