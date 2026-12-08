package xyz.xenondevs.nova.world.block.host

import net.kyori.adventure.key.Key
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BlockSpecBuilderTest {

    private fun builder(shape: BlockShape) = BlockSpecBuilder(Key.key("test", "block"), shape)

    @Test
    fun `solidifiesInto resolves against the addon namespace`() {
        val spec = builder(BlockShape.FALLING).apply { solidifiesInto = "hard" }.build()
        assertEquals(Key.key("test", "hard"), spec.solidifiesInto)
        val full = builder(BlockShape.FALLING).apply { solidifiesInto = "other:hard" }.build()
        assertEquals(Key.key("other", "hard"), full.solidifiesInto)
    }

    @Test
    fun `solidifiesInto needs the falling shape`() {
        assertThrows(IllegalArgumentException::class.java) {
            builder(BlockShape.SOLID).apply { solidifiesInto = "hard" }.build()
        }
    }

    @Test
    fun `translucent is off unless asked for`() {
        assertFalse(builder(BlockShape.PANE).build().translucent)
        assertTrue(builder(BlockShape.PANE).apply { translucent = true }.build().translucent)
    }

    @Test
    fun `only the manual and native shapes fall`() {
        assertEquals(BlockShape.Gravity.MANUAL, BlockShape.FALLING.gravity)
        assertEquals(BlockShape.Gravity.NATIVE, BlockShape.ANVIL.gravity)
        assertEquals(BlockShape.Gravity.NONE, BlockShape.SOLID.gravity)
    }

    @Test
    fun `block particles are on unless switched off`() {
        assertTrue(builder(BlockShape.SOLID).build().particles)
        assertFalse(builder(BlockShape.SOLID).apply { particles = false }.build().particles)
    }

    @Test
    fun `baseBlock infers BlockShape and exposes custom hostPlaced`() {
        val stoneStairs = Key.key("minecraft", "stone_stairs")
        val oakSlab = Key.key("minecraft", "oak_slab")
        val cobbleWall = Key.key("minecraft", "cobblestone_wall")
        assertEquals(BlockShape.STAIRS, BlockShape.inferFromKey(stoneStairs))
        assertEquals(BlockShape.SLAB, BlockShape.inferFromKey(oakSlab))
        assertEquals(BlockShape.WALL, BlockShape.inferFromKey(cobbleWall))

        val spec = BlockSpecBuilder(Key.key("test", "ruby_stairs"), initialBaseBlockKey = stoneStairs).build()
        assertEquals(BlockShape.STAIRS, spec.shape)
        assertEquals(stoneStairs, spec.baseBlockKey)
        assertEquals(setOf(stoneStairs), spec.hostPlacedKeys)
        assertEquals(stoneStairs, spec.hostItemKey)
    }

    @Test
    fun `setShape and setBaseBlock validate compatibility and cover game shapes`() {
        val oakStairs = Key.key("minecraft", "oak_stairs")
        val blueBanner = Key.key("minecraft", "blue_banner")
        val blueWallBanner = Key.key("minecraft", "blue_wall_banner")
        val oakSlab = Key.key("minecraft", "oak_slab")

        val stairs = BlockSpecBuilder(Key.key("test", "ruby_oak_stairs"))
            .setShape(BlockShape.STAIRS)
            .setBaseKey(oakStairs)
            .build()
        assertEquals(BlockShape.STAIRS, stairs.shape)
        assertEquals(setOf(oakStairs), stairs.hostPlacedKeys)

        val banner = BlockSpecBuilder(Key.key("test", "ruby_banner"))
            .setShape(BlockShape.BANNER)
            .setBaseKey(blueBanner)
            .build()
        assertEquals(setOf(blueBanner, blueWallBanner), banner.hostPlacedKeys)
        assertEquals(blueBanner, banner.hostItemKey)

        assertThrows(IllegalArgumentException::class.java) {
            BlockSpecBuilder(Key.key("test", "bad_combo"))
                .setShape(BlockShape.STAIRS)
                .setBaseKey(oakSlab)
                .build()
        }

        assertEquals(BlockShape.RAIL, BlockShape.inferFromKey(Key.key("minecraft", "powered_rail")))
        assertEquals(BlockShape.REDSTONE_WIRE, BlockShape.inferFromKey(Key.key("minecraft", "redstone_wire")))
        assertEquals(BlockShape.REPEATER, BlockShape.inferFromKey(Key.key("minecraft", "repeater")))
        assertEquals(BlockShape.COMPARATOR, BlockShape.inferFromKey(Key.key("minecraft", "comparator")))
        assertEquals(BlockShape.BARREL, BlockShape.inferFromKey(Key.key("minecraft", "barrel")))
        assertEquals(BlockShape.FURNACE, BlockShape.inferFromKey(Key.key("minecraft", "blast_furnace")))
        assertEquals(BlockShape.SHULKER_BOX, BlockShape.inferFromKey(Key.key("minecraft", "cyan_shulker_box")))
        assertEquals(BlockShape.HEAD, BlockShape.inferFromKey(Key.key("minecraft", "creeper_head")))
        assertEquals(BlockShape.SNOW_LAYER, BlockShape.inferFromKey(Key.key("minecraft", "snow")))
        assertEquals(BlockShape.FARMLAND, BlockShape.inferFromKey(Key.key("minecraft", "farmland")))
        assertEquals(BlockShape.BAMBOO, BlockShape.inferFromKey(Key.key("minecraft", "bamboo")))
        assertEquals(BlockShape.CACTUS, BlockShape.inferFromKey(Key.key("minecraft", "cactus")))
        assertEquals(BlockShape.COPPER_BULB, BlockShape.inferFromKey(Key.key("minecraft", "copper_bulb")))
        assertEquals(BlockShape.SCULK_SENSOR, BlockShape.inferFromKey(Key.key("minecraft", "calibrated_sculk_sensor")))

        val cherryStairs = io.papermc.paper.registry.TypedKey.create(
            io.papermc.paper.registry.RegistryKey.BLOCK,
            Key.key("minecraft", "cherry_stairs")
        )
        assertEquals(BlockShape.STAIRS, BlockShape.inferFrom(cherryStairs))
        val typedSpec = BlockSpecBuilder(Key.key("test", "cherry_typed"))
            .setShape(BlockShape.STAIRS)
            .setBaseBlock(cherryStairs)
            .build()
        assertEquals(cherryStairs.key(), typedSpec.baseBlockKey)
        assertEquals(setOf(cherryStairs.key()), typedSpec.hostPlacedKeys)
    }

    @Test
    fun `chest titles and cube options use defaults unless configured`() {
        val defaultChest = builder(BlockShape.CHEST).build()
        assertEquals(
            net.kyori.adventure.text.Component.translatable("item.test.block"),
            defaultChest.resolvedChestTitle
        )
        assertEquals(
            net.kyori.adventure.text.Component.translatable(
                "container.nova.large_chest",
                net.kyori.adventure.text.Component.translatable("item.test.block")
            ),
            defaultChest.resolvedDoubleChestTitle
        )

        val customChest = builder(BlockShape.CHEST).apply {
            chestTitle = net.kyori.adventure.text.Component.translatable("container.test.chest")
            doubleChestTitle = net.kyori.adventure.text.Component.translatable("container.test.large_chest")
            item { maxStackSize(16) }
        }.build()
        assertEquals(net.kyori.adventure.text.Component.translatable("container.test.chest"), customChest.resolvedChestTitle)
        assertEquals(net.kyori.adventure.text.Component.translatable("container.test.large_chest"), customChest.resolvedDoubleChestTitle)

        assertThrows(IllegalArgumentException::class.java) {
            builder(BlockShape.SOLID).apply {
                chestTitle = net.kyori.adventure.text.Component.text("invalid")
            }.build()
        }

        val defaultSolid = builder(BlockShape.SOLID).build()
        assertTrue(defaultSolid.physical!!.showBreakAnimation)
        val noAnimSolid = builder(BlockShape.SOLID).apply { showBreakAnimation = false }.build()
        assertFalse(noAnimSolid.physical!!.showBreakAnimation)
    }
}
