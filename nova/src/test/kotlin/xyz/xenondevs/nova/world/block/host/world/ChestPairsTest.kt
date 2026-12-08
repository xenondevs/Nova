package xyz.xenondevs.nova.world.block.host.world

import xyz.xenondevs.nova.world.block.host.BlockShape
import org.bukkit.block.BlockFace
import org.bukkit.block.data.type.Chest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The double chest geometry must be vanilla's own (`ChestBlock`), for the trapped chest system
 * builds its pairs with it.
 */
class ChestPairsTest {

    @Test
    fun `clockwise turns the way vanilla's Direction does`() {
        assertEquals(BlockFace.EAST, ChestPairs.clockwise(BlockFace.NORTH))
        assertEquals(BlockFace.SOUTH, ChestPairs.clockwise(BlockFace.EAST))
        assertEquals(BlockFace.WEST, ChestPairs.clockwise(BlockFace.SOUTH))
        assertEquals(BlockFace.NORTH, ChestPairs.clockwise(BlockFace.WEST))
        assertEquals(BlockFace.NORTH, ChestPairs.counterClockwise(BlockFace.EAST))
        assertEquals(BlockFace.EAST, ChestPairs.counterClockwise(BlockFace.SOUTH))
        assertEquals(BlockFace.WEST, ChestPairs.counterClockwise(BlockFace.NORTH))
    }

    @Test
    fun `a left half's partner is at the facing's clockwise side`() {
        // ChestBlock.getConnectedDirection
        assertEquals(BlockFace.EAST, ChestPairs.connected(Chest.Type.LEFT, BlockFace.NORTH))
        assertEquals(BlockFace.SOUTH, ChestPairs.connected(Chest.Type.LEFT, BlockFace.EAST))
        assertEquals(BlockFace.WEST, ChestPairs.connected(Chest.Type.RIGHT, BlockFace.NORTH))
        assertEquals(BlockFace.NORTH, ChestPairs.connected(Chest.Type.RIGHT, BlockFace.EAST))
    }

    @Test
    fun `the clockwise neighbour makes a left half, the counter-clockwise one a right half`() {
        // ChestBlock.getChestType
        assertEquals(Chest.Type.LEFT, ChestPairs.typeFor(BlockFace.NORTH) { it == BlockFace.EAST })
        assertEquals(Chest.Type.RIGHT, ChestPairs.typeFor(BlockFace.NORTH) { it == BlockFace.WEST })
        assertEquals(Chest.Type.LEFT, ChestPairs.typeFor(BlockFace.SOUTH) { it == BlockFace.WEST })
        assertEquals(Chest.Type.SINGLE, ChestPairs.typeFor(BlockFace.NORTH) { false })
        // a chest straight in front or behind never pairs, whatever it faces
        assertEquals(Chest.Type.SINGLE, ChestPairs.typeFor(BlockFace.NORTH) { it == BlockFace.NORTH })
    }

    @Test
    fun `opposite halves are each other's other side`() {
        assertEquals(Chest.Type.RIGHT, ChestPairs.opposite(Chest.Type.LEFT))
        assertEquals(Chest.Type.LEFT, ChestPairs.opposite(Chest.Type.RIGHT))
        assertEquals(Chest.Type.SINGLE, ChestPairs.opposite(Chest.Type.SINGLE))
    }

    @Test
    fun `the chest shape keeps its host visible and is not a host the pack hides`() {
        val chestKey = net.kyori.adventure.key.Key.key("minecraft", "chest")
        val trappedKey = net.kyori.adventure.key.Key.key("minecraft", "trapped_chest")
        val copperKey = net.kyori.adventure.key.Key.key("minecraft", "copper_chest")
        val oxidizedCopperKey = net.kyori.adventure.key.Key.key("minecraft", "oxidized_copper_chest")
        val enderKey = net.kyori.adventure.key.Key.key("minecraft", "ender_chest")
        assertEquals(listOf(chestKey), BlockShape.CHEST.placedKeys.toList())
        assertEquals(true, BlockShape.CHEST.visibleHost)
        assertEquals(false, BlockShape.CHEST.nova)
        assertEquals(BlockShape.CHEST, BlockShape.ofHostKey(chestKey))
        assertEquals(BlockShape.CHEST, BlockShape.inferFromKey(chestKey))
        assertEquals(BlockShape.CHEST, BlockShape.inferFromKey(trappedKey))
        assertEquals(BlockShape.CHEST, BlockShape.inferFromKey(copperKey))
        assertEquals(BlockShape.CHEST, BlockShape.inferFromKey(oxidizedCopperKey))
        assertEquals(BlockShape.ENDER_CHEST, BlockShape.inferFromKey(enderKey))
    }
}
