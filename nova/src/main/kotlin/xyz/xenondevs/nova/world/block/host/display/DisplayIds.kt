package xyz.xenondevs.nova.world.block.host.display

import xyz.xenondevs.nova.world.block.host.model.BlockStateMap
import net.kyori.adventure.key.Key

/**
 * The deterministic names the engine gives to everything it writes into the pack.
 *
 * Nova caches a built pack and does not run pack tasks again on the next boot, so the
 * runtime can never ask a pack task "what did you name that?". Every name is therefore a
 * pure function of its inputs, and both sides call the functions in this object.
 *
 * | what                    | where                                              |
 * |-------------------------|----------------------------------------------------|
 * | hidden host model       | `nova:block/host/<host>/<model>`          |
 * | vanilla mirror item     | `nova:mirror/<model>`                     |
 * | custom display item     | `<ns>:display/<model path>`                        |
 * | uv-locked baked model   | `nova:block/baked/<ns>/<model>__x<X>y<Y>` |
 */
object DisplayIds {

    const val ENGINE_NAMESPACE = "nova"

    /** Texture every hidden host slot points to. */
    val EMPTY_TEXTURE: Key = Key.key(ENGINE_NAMESPACE, "block/empty")

    /** `minecraft:block/warped_stairs_inner` -> `warped_stairs_inner`. */
    fun flat(model: Key): String =
        model.value().removePrefix("block/").replace('/', '_')

    fun hostModel(host: String, vanillaModel: Key): Key =
        Key.key(ENGINE_NAMESPACE, "block/host/$host/${flat(vanillaModel)}")

    fun mirrorItem(vanillaModel: Key): Key =
        Key.key(ENGINE_NAMESPACE, "mirror/${flat(vanillaModel)}")

    fun vanillaModel(part: BlockStateMap.Part): Key =
        Key.key("minecraft", "block/${part.model}")

    /**
     * The item whose only content is the particle texture of [displayItem], darkened like a terrain particle
     * (see [xyz.xenondevs.nova.world.block.host.particle.BlockParticles]).
     */
    fun particleItem(displayItem: Key): Key =
        Key.key(ENGINE_NAMESPACE, "particle/${displayItem.namespace()}/${displayItem.value()}")

    fun customItem(model: Key): Key =
        Key.key(model.namespace(), "display/${model.value()}")

    fun bakedModel(model: Key, xRot: Int, yRot: Int): Key =
        Key.key(ENGINE_NAMESPACE, "block/baked/${model.namespace()}/${model.value().removePrefix("block/").replace('/', '_')}__x${xRot}y${yRot}")

    /** Parts that a display cannot rotate with its transform because the texture must stay world-aligned. */
    fun needsBake(part: BlockStateMap.Part): Boolean =
        part.uvLock && (norm(part.xRot) != 0 || norm(part.yRot) != 0)

    fun norm(degrees: Float): Int = ((Math.round(degrees) % 360) + 360) % 360
}
