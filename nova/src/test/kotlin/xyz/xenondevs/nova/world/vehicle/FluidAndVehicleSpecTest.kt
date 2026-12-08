package xyz.xenondevs.nova.world.vehicle

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.Particle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import xyz.xenondevs.nova.world.fluid.FluidParticle
import xyz.xenondevs.nova.world.fluid.FluidSpecBuilder

class FluidAndVehicleSpecTest {

    @Test
    fun `fluid spec preserves defaults and overrides particles cleanly`() {
        val defaults = FluidSpecBuilder(Key.key("test", "pure_water")).apply {
            texture("block/pure_water")
        }.build()
        assertEquals(
            Component.translatable("fluid.test.pure_water", "Pure Water"),
            defaults.resolvedName
        )
        assertNull(defaults.damageTypeKey)
        assertNull(defaults.particles.ambient)
        assertNull(defaults.particles.splash)
        assertNull(defaults.particles.swim)
        assertNull(defaults.particles.underwater)
        assertNull(defaults.particles.drip)

        val custom = FluidSpecBuilder(Key.key("test", "acid")).apply {
            texture("block/acid")
            displayName = Component.translatable("fluid.test.custom_acid")
            particles {
                ambient(Particle.DUST, chance = 0.2, color = 0x55FF55, size = 1.5f)
                splash = FluidParticle(Particle.WITCH, count = 12)
                swim = null
                underwater(Particle.MYCELIUM, count = 3)
                drip(Particle.DRIPPING_HONEY, chance = 0.05)
            }
        }.build()
        assertEquals(Component.translatable("fluid.test.custom_acid"), custom.resolvedName)
        assertEquals(Particle.DUST, custom.particles.ambient?.particle)
        assertEquals(0x55FF55, custom.particles.ambient?.color)
        assertEquals(1.5f, custom.particles.ambient?.size)
        assertEquals(12, custom.particles.splash?.count)
        assertNull(custom.particles.swim)
        assertEquals(Particle.MYCELIUM, custom.particles.underwater?.particle)
        assertEquals(Particle.DRIPPING_HONEY, custom.particles.drip?.particle)
    }

    @Test
    fun `vessel and cart builders apply defaults and validate positive scales`() {
        val defaultVessel = VesselSpecBuilder("test", "pine", false).build()
        assertEquals(1f, defaultVessel.displayScale)
        assertNull(defaultVessel.chestTitle)
        assertEquals(Key.key("test", "entity/boat/pine"), defaultVessel.texture)
        assertNull(defaultVessel.chestTexture)

        val customVessel = VesselSpecBuilder("test", "cedar", true).apply {
            chestTexture("entity/chest_raft/cedar")
            chestTitle = Component.translatable("container.test.cedar_raft")
            displayScale = 1.25f
        }.build()
        assertEquals(1.25f, customVessel.displayScale)
        assertEquals(Component.translatable("container.test.cedar_raft"), customVessel.chestTitle)

        val customCart = CartSpecBuilder("test", "gold_cart").apply {
            displayScale = 1.1f
            maxSpeed = 0.8
            slowWhenEmpty = false
            chestTitle = Component.translatable("container.test.gold_cart")
        }.build()
        assertEquals(1.1f, customCart.displayScale)
        assertEquals(0.8, customCart.maxSpeed)
        assertEquals(false, customCart.slowWhenEmpty)
        assertEquals(Component.translatable("container.test.gold_cart"), customCart.chestTitle)

        assertThrows(IllegalArgumentException::class.java) {
            VesselSpecBuilder("test", "bad", false).apply { displayScale = 0f }.build()
        }
        assertThrows(IllegalArgumentException::class.java) {
            CartSpecBuilder("test", "bad").apply { maxSpeed = -0.1 }.build()
        }
    }
}
