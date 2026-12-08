package xyz.xenondevs.nova.world.block.host.model

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.state.BlockState
import org.bukkit.block.Block
import org.bukkit.craftbukkit.CraftWorld

/**
 * Reads the properties of a real vanilla block into the plain
 * `name -> value` map [xyz.xenondevs.nova.world.block.host.model.BlockStateMap] expects.
 *
 * The live NMS [BlockState] is the source of truth: every property is taken
 * through `Property.Value.valueName()`, which is the same spelling Mojang writes
 * into the blockstate JSON (`inner_left`, `true`, `low`, …).
 */
object VanillaStates {

    /**
     * Reads the NMS state straight from the world. `CraftBlock.blockState` would build a snapshot first (and
     * copy the block entity of a sign or a shelf along with it), which is wasted work on a path the sweep
     * walks for every drawn cell.
     */
    fun of(block: Block): Map<String, String> =
        ofNms((block.world as CraftWorld).handle.getBlockState(BlockPos(block.x, block.y, block.z)))

    fun ofNms(state: BlockState): Map<String, String> {
        val out = HashMap<String, String>(8)
        state.values.forEach { pv ->
            out[pv.property().name] = pv.valueName()
        }
        return out
    }

    /** Extracts the `[a=b,c=d]` section, if there is one. */
    fun parse(asString: String): Map<String, String> {
        val open = asString.indexOf('[')
        if (open < 0) return emptyMap()
        val close = asString.lastIndexOf(']')
        if (close <= open) return emptyMap()

        val body = asString.substring(open + 1, close)
        if (body.isEmpty()) return emptyMap()

        val out = HashMap<String, String>(8)
        for (pair in body.split(',')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            out[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
        }
        return out
    }
}
