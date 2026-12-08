package xyz.xenondevs.nova.world.vehicle.vessel

import xyz.xenondevs.nova.world.vehicle.vessel.VesselType
import net.kyori.adventure.key.Key

/**
 * The registered [VesselType]s, and the names of everything the pack holds for them.
 *
 * Nova caches a built pack, so the runtime never asks the pack task what it wrote: every name is a function of the
 * look's id and model ([texture], [itemModel]), computed the same way by both sides.
 *
 * Besides the custom types there are two **vanilla looks**, `minecraft:pale_oak` and `minecraft:bamboo`: the host
 * types' own textures are made transparent in the pack (the client draws a boat with the texture of its entity type
 * and cannot be told otherwise), so a genuine pale oak boat or bamboo raft is drawn by displays too, with a copy of
 * its vanilla texture. They are only in use when a custom type of the same family is.
 */
internal object VesselRegistry {

    const val NAMESPACE = "nova"

    /** The look of genuine pale oak boats. */
    val PALE_OAK: Key = Key.key("minecraft", "pale_oak")

    /** The look of genuine bamboo rafts. */
    val BAMBOO: Key = Key.key("minecraft", "bamboo")

    private val types = LinkedHashMap<Key, VesselType>()

    fun register(type: VesselType) {
        require(type.id !in types) { "a boat type ${type.id.asString()} is already registered" }
        require(type.id.namespace() != "minecraft") { "${type.id.asString()}: the minecraft namespace is reserved" }
        types[type.id] = type
    }

    operator fun get(id: Key): VesselType? = types[id]

    fun all(): Collection<VesselType> = types.values

    fun isEmpty(): Boolean = types.isEmpty()

    /** True when boats (`raft = false`) or rafts (`raft = true`) are drawn by the engine. */
    fun active(raft: Boolean): Boolean = types.values.any { it.raft == raft }

    /** True when [kind]'s host type is drawn by the engine. */
    fun active(kind: VesselKind): Boolean = active(kind.raft)

    /** The vanilla look of [kind]'s host type. */
    fun vanillaLook(kind: VesselKind): Key = if (kind.raft) BAMBOO else PALE_OAK

    /** The vanilla texture of [kind]'s host type, e.g. `minecraft:entity/chest_boat/pale_oak`. */
    fun vanillaTexture(kind: VesselKind): Key =
        Key.key("minecraft", "entity/${if (kind.chest) "chest_boat" else "boat"}/${vanillaLook(kind).value()}")

    /** Every (look, kind) the pack holds, with the texture it is drawn from. */
    fun looks(): List<Triple<Key, VesselKind, Key>> {
        val out = ArrayList<Triple<Key, VesselKind, Key>>()
        for (kind in VesselKind.entries) {
            if (!active(kind)) continue
            out += Triple(vanillaLook(kind), kind, vanillaTexture(kind))
            for (type in types.values) type.textureOf(kind)?.let { out += Triple(type.id, kind, it) }
        }
        return out
    }

    /** Where the texture of a look is copied to, in the block atlas: `nova:block/vessel/<ns>/<name>/<kind>`. */
    fun texture(look: Key, kind: VesselKind): Key =
        Key.key(NAMESPACE, "block/vessel/${look.namespace()}/${look.value()}/${kind.path}")

    /** The parts a vessel is drawn with, one display each. */
    enum class Piece(val path: String) { BODY("body"), LEFT_PADDLE("left_paddle"), RIGHT_PADDLE("right_paddle") }

    /** The item model (`item_model` component) of one piece: `nova:vessel/<ns>/<name>/<kind>/<piece>`. */
    fun itemModel(look: Key, kind: VesselKind, piece: Piece): Key =
        Key.key(NAMESPACE, "vessel/${look.namespace()}/${look.value()}/${kind.path}/${piece.path}")

    /** The model file behind [itemModel]: `nova:item/vessel/...`. */
    fun model(look: Key, kind: VesselKind, piece: Piece): Key =
        Key.key(NAMESPACE, "item/" + itemModel(look, kind, piece).value())
}
