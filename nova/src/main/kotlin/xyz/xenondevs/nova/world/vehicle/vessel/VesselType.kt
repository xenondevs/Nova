package xyz.xenondevs.nova.world.vehicle.vessel

import xyz.xenondevs.nova.world.vehicle.vessel.VesselKind
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.entity.EntityType

/**
 * A custom boat or raft: its own texture on the vanilla model, with nothing else changed.
 *
 * Registered with [EngineRegistry.boat] or [EngineRegistry.raft] and spawned from an item with
 * [xyz.xenondevs.nova.world.item.behavior.BoatItem]. The entity is a real vanilla boat of a **host type**, so physics,
 * riding, rowing, sounds, the chest, breaking and drops are vanilla's; only its look is drawn by the engine
 * ([xyz.xenondevs.nova.world.vehicle.vessel.Vessels]):
 *
 * | kind        | host type             | texture (vanilla's layout)            |
 * |-------------|-----------------------|---------------------------------------|
 * | boat        | `pale_oak_boat`       | 128x64, like `entity/boat/oak.png`    |
 * | chest boat  | `pale_oak_chest_boat` | 128x128, like `entity/chest_boat/oak.png` |
 * | raft        | `bamboo_raft`         | 128x64, like `entity/boat/bamboo.png` |
 * | chest raft  | `bamboo_chest_raft`   | 128x128, like `entity/chest_boat/bamboo.png` |
 *
 * Genuine pale oak boats and bamboo rafts keep their own look: the engine draws them the same way, with their
 * vanilla texture. A texture may be any multiple of the vanilla size.
 *
 * @property id `<addon>:<name>`, stored in every boat of this type
 * @property raft true for a raft (`RaftModel`), false for a boat (`BoatModel`)
 * @property chestTitle optional container menu title shown when opening the chest variant (`null` resolves automatically to item/container translation, never `"Pale Oak Chest Boat"`)
 * @property displayScale uniform visual scale factor (`1f` by default)
 */
class VesselType internal constructor(
    val id: Key,
    val raft: Boolean,
    internal val texture: Key,
    internal val chestTexture: Key?,
    val chestTitle: Component? = null,
    val displayScale: Float = 1f
) {

    /** The vanilla type a boat of this type is spawned as. */
    val host: EntityType get() = hostOf(VesselKind.of(raft, chest = false))

    /** The vanilla type the chest variant is spawned as; null when the type has no chest texture. */
    val chestHost: EntityType? get() = if (chestTexture == null) null else hostOf(VesselKind.of(raft, chest = true))

    /** The texture of [kind], which must be one of this type's kinds. */
    internal fun textureOf(kind: VesselKind): Key? = when {
        kind.raft != raft -> null
        kind.chest -> chestTexture
        else -> texture
    }

    override fun toString(): String = "VesselType(${id.asString()})"

    companion object {

        /** The host type of each model. */
        fun hostOf(kind: VesselKind): EntityType = when (kind) {
            VesselKind.BOAT -> EntityType.PALE_OAK_BOAT
            VesselKind.CHEST_BOAT -> EntityType.PALE_OAK_CHEST_BOAT
            VesselKind.RAFT -> EntityType.BAMBOO_RAFT
            VesselKind.CHEST_RAFT -> EntityType.BAMBOO_CHEST_RAFT
        }

        /** The model a host type is drawn with, or null when [type] is not a host type. */
        fun kindOf(type: EntityType): VesselKind? = VesselKind.entries.firstOrNull { hostOf(it) == type }
    }
}
