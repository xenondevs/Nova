package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.world.block.host.particle.BlockParticles
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.inventory.ItemStack

/**
 * The particles of custom blocks.
 *
 * A custom block is a vanilla host whose model is invisible, and the client takes the particles of breaking,
 * mining, sprinting and landing from the *host's* model: a transparent texture, so nothing would show. The engine
 * therefore sends `item` particles (what `/particle item <stack>` draws) whose stack carries the block's own model:
 * the client picks the particle sprite from the `particle` texture of that model, so the dust is the block's own.
 *
 * The engine already does all of this for every block whose [BlockSpec.particles] is on:
 *
 *  - **break**: `ClientLevel.addDestroyBlockEffect`'s grid over the block's shape, for every way a block can go;
 *  - **mining**: `addBreakingBlockEffect`, one fragment per tick on the face the player digs, seen by that player;
 *  - **sprinting**: `Entity.spawnSprintParticle` under every sprinting player, seen by them and whoever sees them;
 *  - **landing**: the game's own landing burst (`LivingEntity.checkFallDamage`) of every entity, any fall height.
 *
 * Genuine vanilla blocks of a host type (drawn by mirror displays) get the same treatment with their vanilla texture.
 * The fragments are drawn darkened like vanilla terrain particles (the pack holds a 60 % copy of each texture).
 *
 * The functions below are the same effects for addons that want them elsewhere (a custom tool, a machine).
 */
object BlockParticleEffects {

    /** The stack whose model gives the particle texture of the custom block at [block], or null for anything else. */
    fun stackOf(block: Block): ItemStack? = BlockParticles.stackOf(block)

    /** The burst of a broken block. Call it *before* the block is removed. */
    fun breakBurst(block: Block) {
        BlockParticles.stackOf(block)?.let { BlockParticles.breakBurst(block, it, null) }
    }

    /** One crack particle on [face] of [block]. */
    fun crack(block: Block, face: BlockFace) {
        BlockParticles.stackOf(block)?.let { BlockParticles.crack(block, face, it) }
    }

    /** The dust of something sprinting at [at] on [block], moving by [velocityX]/[velocityZ] per tick. */
    fun sprint(block: Block, at: Location, velocityX: Double, velocityZ: Double) {
        BlockParticles.stackOf(block)?.let { BlockParticles.sprint(at, velocityX, velocityZ, it) }
    }

    /** The burst of landing on [block]; [strength] is vanilla's `min(0.2 + fallPower / 15, 2.5)` (150 fragments per 1.0). */
    fun landing(block: Block, at: Location, strength: Double) {
        BlockParticles.stackOf(block)?.let { BlockParticles.landing(at, strength, it) }
    }
}
