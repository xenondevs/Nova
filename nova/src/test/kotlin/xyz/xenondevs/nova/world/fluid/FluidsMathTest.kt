package xyz.xenondevs.nova.world.fluid

import java.awt.image.BufferedImage
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FluidsMathTest {

    @Test
    fun `packBlock round-trips chunk-local coordinates across negative and positive y`() {
        val cases = listOf(
            Triple(-30_000_000, -64, 30_000_000),
            Triple(0, 0, 0),
            Triple(15, 319, 15),
            Triple(-1, -1, -1),
            Triple(12345, 64, -98765)
        )
        for ([x, y, z] in cases) {
            val packed = FluidMath.packBlock(x, y, z)
            assertEquals(x and 15, FluidMath.unpackLocalX(packed))
            assertEquals(y, FluidMath.unpackY(packed))
            assertEquals(z and 15, FluidMath.unpackLocalZ(packed))
        }
    }

    @Test
    fun `packQuart aligns 4x4x4 cells including negative Y floor division`() {
        // y = -1..-4 share quart -1; y = 0..3 share quart 0
        assertEquals(FluidMath.packQuart(0, -1, 0), FluidMath.packQuart(3, -4, 3))
        assertEquals(-1, FluidMath.quartY(FluidMath.packQuart(0, -1, 0)))
        assertEquals(0, FluidMath.quartY(FluidMath.packQuart(0, 0, 0)))
        assertEquals(0, FluidMath.quartY(FluidMath.packQuart(0, 3, 0)))
        assertEquals(1, FluidMath.quartY(FluidMath.packQuart(0, 4, 0)))

        val q = FluidMath.packQuart(12, 64, 8)
        assertEquals(3, FluidMath.quartLocalX(q))
        assertEquals(2, FluidMath.quartLocalZ(q))
        assertEquals(16, FluidMath.quartY(q))
    }

    @Test
    fun `darkenRgb scales channels without overflow`() {
        assertEquals(0x643219, FluidMath.darkenRgb(0xC86432, 0.5))
        assertEquals(0x000000, FluidMath.darkenRgb(0xFFFFFF, 0.0))
        assertEquals(0xD8143C, FluidMath.darkenRgb(0xD8143C, 1.5))
    }

    @Test
    fun `averageOpaqueRgb ignores transparent pixels and averages opaque ones`() {
        val img = BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, 0x00_00_00_00) // fully transparent -> ignored
        img.setRGB(1, 0, 0x10_00_FF_00) // alpha < 32 -> ignored
        img.setRGB(0, 1, 0xFF_C8_00_20.toInt())
        img.setRGB(1, 1, 0xFF_E8_20_40.toInt())
        assertEquals(0xD81030, FluidMath.averageOpaqueRgb(img))

        val blank = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        blank.setRGB(0, 0, 0x00_FF_FF_FF)
        assertNull(FluidMath.averageOpaqueRgb(blank))
    }

    @Test
    fun `fillPercent maps source falling and flowing levels`() {
        assertEquals(100, FluidMath.fillPercent(0, spread = 5))
        assertEquals(100, FluidMath.fillPercent(8, spread = 5))
        assertEquals(83, FluidMath.fillPercent(1, spread = 5))
        assertEquals(16, FluidMath.fillPercent(5, spread = 5))
    }

    @Test
    fun `voronoiQuart deterministically selects one of the eight surrounding quart corners`() {
        val seed = 0x123456789ABCDEF0L
        val a = IntArray(3)
        val b = IntArray(3)
        for (y in -5..70) {
            for (x in listOf(-9, -4, 0, 3, 15, 64)) {
                val z = x * 2 + 1
                FluidMath.voronoiQuart(seed, x, y, z, a)
                FluidMath.voronoiQuart(seed, x, y, z, b)
                assertEquals(a.toList(), b.toList())
                val lx = (x - 2) shr 2
                val ly = (y - 2) shr 2
                val lz = (z - 2) shr 2
                kotlin.test.assertTrue(a[0] == lx || a[0] == lx + 1)
                kotlin.test.assertTrue(a[1] == ly || a[1] == ly + 1)
                kotlin.test.assertTrue(a[2] == lz || a[2] == lz + 1)
            }
        }
    }

    @Test
    fun `vanillaParticles defaults to false and is configurable per fluid`() {
        val defaultSpec = FluidSpecBuilder(net.kyori.adventure.key.Key.key("test", "molten")).apply {
            texture("block/molten")
        }.build()
        assertEquals(false, defaultSpec.vanillaParticles)

        val enabledSpec = FluidSpecBuilder(net.kyori.adventure.key.Key.key("test", "spring")).apply {
            texture("block/spring")
            vanillaParticles = true
        }.build()
        assertEquals(true, enabledSpec.vanillaParticles)
    }
}
