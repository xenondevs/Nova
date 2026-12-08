package xyz.xenondevs.nova.world.block.host.world

import org.bukkit.block.BlockFace
import org.bukkit.block.data.type.Chest

/**
 * The double chest geometry of vanilla's `ChestBlock`, in one place, for [TrappedChests].
 *
 *  - [connected]: which neighbour a half's partner is at — `ChestBlock.getConnectedDirection`,
 *    a left half's partner at the facing's clockwise side, a right half's at the counter-clockwise one;
 *  - [typeFor]: which side a single chest takes among a placement's neighbours — `ChestBlock.getChestType`,
 *    the neighbour at the clockwise side making it a `left` half, the one at the counter-clockwise side
 *    a `right` — when that neighbour is a single chest facing the same way, the one condition a pair
 *    needs: side by side, both backs turned the same way.
 */
internal object ChestPairs {

    /** `Direction.getClockWise`, seen from above. */
    val HORIZONTAL = setOf(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)

    fun clockwise(face: BlockFace): BlockFace = when (face) {
        BlockFace.NORTH -> BlockFace.EAST
        BlockFace.EAST -> BlockFace.SOUTH
        BlockFace.SOUTH -> BlockFace.WEST
        BlockFace.WEST -> BlockFace.NORTH
        else -> face
    }

    fun counterClockwise(face: BlockFace): BlockFace = clockwise(clockwise(clockwise(face)))

    /** The direction of a half's partner, from its [type] and [facing]. */
    fun connected(type: Chest.Type, facing: BlockFace): BlockFace =
        if (type == Chest.Type.LEFT) clockwise(facing) else counterClockwise(facing)

    /**
     * The side a single chest takes among the partners [partnerAt] names (a single chest facing
     * the same way at that direction), the way `ChestBlock.getChestType` asks: the clockwise
     * neighbour a `left`, the counter-clockwise one a `right`, no partner no side.
     */
    fun typeFor(facing: BlockFace, partnerAt: (BlockFace) -> Boolean): Chest.Type = when {
        partnerAt(clockwise(facing)) -> Chest.Type.LEFT
        partnerAt(counterClockwise(facing)) -> Chest.Type.RIGHT
        else -> Chest.Type.SINGLE
    }

    /** The other side of a half (`ChestType.getOpposite`). */
    fun opposite(type: Chest.Type): Chest.Type = when (type) {
        Chest.Type.LEFT -> Chest.Type.RIGHT
        Chest.Type.RIGHT -> Chest.Type.LEFT
        else -> Chest.Type.SINGLE
    }
}
