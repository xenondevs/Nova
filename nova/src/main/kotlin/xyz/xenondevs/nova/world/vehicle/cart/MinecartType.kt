package xyz.xenondevs.nova.world.vehicle.cart

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component

/**
 * A custom minecart: its own texture on the vanilla minecart model, with optional physics/display overrides.
 *
 * Registered with [EngineRegistry.minecart] and placed by an item whose behaviour is
 * [xyz.xenondevs.nova.world.item.behavior.MinecartItem]. The entity is a real vanilla `minecart`, so rails, speed,
 * slopes, powered and detector rails, riding, collisions, breaking and drops are vanilla's own unless overridden;
 * the look of its body is drawn by the engine ([xyz.xenondevs.nova.world.vehicle.cart.Carts]). The texture follows
 * vanilla's `entity/minecart/minecart.png`: 64x32, or any multiple of it.
 *
 * @property id `<addon>:<name>`, stored in every minecart of this type
 * @property displayScale uniform visual scale (`1f` by default)
 * @property maxSpeed optional max rail speed override (`null` uses vanilla `0.4`)
 * @property slowWhenEmpty optional slow-when-empty override (`null` uses vanilla `true`)
 * @property chestTitle optional custom container title if used on a storage minecart
 */
class MinecartType internal constructor(
    val id: Key,
    internal val texture: Key,
    val displayScale: Float = 1f,
    val maxSpeed: Double? = null,
    val slowWhenEmpty: Boolean? = null,
    val chestTitle: Component? = null
) {
    override fun toString(): String = "MinecartType(${id.asString()})"
}
