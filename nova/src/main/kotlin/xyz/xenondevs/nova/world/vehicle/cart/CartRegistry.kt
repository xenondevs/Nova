package xyz.xenondevs.nova.world.vehicle.cart

import xyz.xenondevs.nova.world.vehicle.cart.MinecartType
import net.kyori.adventure.key.Key

/**
 * The registered [MinecartType]s, and the names of everything the pack holds for them.
 *
 * Like [xyz.xenondevs.nova.world.vehicle.vessel.VesselRegistry], every name is a function of the look's id, computed the same
 * way by the pack task and by the runtime, because Nova caches a built pack.
 *
 * Besides the custom types there is one **vanilla look**, `minecraft:minecart`: the vanilla texture
 * (`entity/minecart/minecart`) is made transparent in the pack, since the client draws every minecart with the texture of
 * its entity type and cannot be told otherwise, so a genuine minecart is drawn by displays too, with a copy of its
 * texture. It is only in use when a custom type is.
 */
internal object CartRegistry {

    const val NAMESPACE = "nova"

    /** The look of genuine minecarts. */
    val VANILLA: Key = Key.key("minecraft", "minecart")

    /** The vanilla texture, which the pack makes transparent and every custom texture is shaped after. */
    val VANILLA_TEXTURE: Key = Key.key("minecraft", "entity/minecart/minecart")

    private val types = LinkedHashMap<Key, MinecartType>()

    fun register(type: MinecartType) {
        require(type.id !in types) { "a minecart type ${type.id.asString()} is already registered" }
        require(type.id.namespace() != "minecraft") { "${type.id.asString()}: the minecraft namespace is reserved" }
        types[type.id] = type
    }

    operator fun get(id: Key): MinecartType? = types[id]

    fun all(): Collection<MinecartType> = types.values

    fun isEmpty(): Boolean = types.isEmpty()

    /** Every look the pack holds, with the texture it is drawn from: the vanilla one first. */
    fun looks(): List<Pair<Key, Key>> =
        listOf(VANILLA to VANILLA_TEXTURE) + types.values.map { it.id to it.texture }

    /** Where a look's texture is copied to, in the block atlas: `nova:block/cart/<ns>/<name>`. */
    fun texture(look: Key): Key = Key.key(NAMESPACE, "block/cart/${look.namespace()}/${look.value()}")

    /** The item model (`item_model` component) of a look's body: `nova:cart/<ns>/<name>`. */
    fun itemModel(look: Key): Key = Key.key(NAMESPACE, "cart/${look.namespace()}/${look.value()}")

    /** The model file behind [itemModel]: `nova:item/cart/...`. */
    fun model(look: Key): Key = Key.key(NAMESPACE, "item/" + itemModel(look).value())
}
