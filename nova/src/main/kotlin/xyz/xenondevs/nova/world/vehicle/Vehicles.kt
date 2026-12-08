package xyz.xenondevs.nova.world.vehicle

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.world.vehicle.cart.CartRegistry
import xyz.xenondevs.nova.world.vehicle.cart.MinecartType
import xyz.xenondevs.nova.world.vehicle.vessel.VesselRegistry
import xyz.xenondevs.nova.world.vehicle.vessel.VesselType

/** DSL builder behind [Vehicles.boat] and [Vehicles.raft]. */
class VesselSpecBuilder internal constructor(
    private val namespace: String,
    private val name: String,
    private val raft: Boolean
) {
    /** Boat/raft body texture (`assets/textures/<value>.png`). Defaults to `entity/boat/<name>` / `entity/raft/<name>`. */
    var texture: String? = null

    /** Optional chest boat/raft texture (`assets/textures/<value>.png`). `null` means no chest variant. */
    var chestTexture: String? = null

    /** Custom container title when opening this boat's chest (`null` resolves to the item's/container's translatable name). */
    var chestTitle: Component? = null

    /** Uniform visual scale factor (`1f` by default). */
    var displayScale: Float = 1f

    fun texture(path: String) { texture = path }
    fun chestTexture(path: String) { chestTexture = path }

    internal fun build(): VesselType {
        require(displayScale > 0f) { "$namespace:$name: displayScale must be positive" }
        val rawTex = texture ?: if (raft) "entity/raft/$name" else "entity/boat/$name"
        val texKey = if (':' in rawTex) Key.key(rawTex) else Key.key(namespace, rawTex)
        val chestKey = chestTexture?.let { if (':' in it) Key.key(it) else Key.key(namespace, it) }
        return VesselType(Key.key(namespace, name), raft, texKey, chestKey, chestTitle, displayScale)
    }
}

/** DSL builder behind [Vehicles.minecart]. */
class CartSpecBuilder internal constructor(
    private val namespace: String,
    private val name: String
) {
    /** Minecart body texture (`assets/textures/<value>.png`). Defaults to `entity/minecart/<name>`. */
    var texture: String? = null

    /** Uniform visual scale factor (`1f` by default). */
    var displayScale: Float = 1f

    /** Optional max rail speed override (`null` keeps vanilla `0.4`). */
    var maxSpeed: Double? = null

    /** Optional slow-when-empty override (`null` keeps vanilla `true`). */
    var slowWhenEmpty: Boolean? = null

    /** Optional custom container title if placed as a chest minecart. */
    var chestTitle: Component? = null

    fun texture(path: String) { texture = path }

    internal fun build(): MinecartType {
        require(displayScale > 0f) { "$namespace:$name: displayScale must be positive" }
        maxSpeed?.let { require(it > 0.0) { "$namespace:$name: maxSpeed must be positive" } }
        val rawTex = texture ?: "entity/minecart/$name"
        val texKey = if (':' in rawTex) Key.key(rawTex) else Key.key(namespace, rawTex)
        return MinecartType(Key.key(namespace, name), texKey, displayScale, maxSpeed, slowWhenEmpty, chestTitle)
    }
}

/**
 * Registration of custom boats, rafts and minecarts: vanilla vehicles whose look is drawn from the addon's texture.
 */
object Vehicles {

    /**
     * Registers a custom boat of [addon]: the vanilla boat model with the given texture, `entity/boat/<name>.png` (128x64)
     * of the addon's textures. [chestTexture] is the chest boat's, e.g. `entity/chest_boat/maple` (128x128), or `null`
     * for no chest variant.
     */
    @JvmOverloads
    fun boat(
        addon: Addon,
        name: String,
        texture: String,
        chestTexture: String? = null,
        chestTitle: Component? = null,
        displayScale: Float = 1f
    ): VesselType = vessel(addon, name, false) {
        this.texture = texture
        this.chestTexture = chestTexture
        this.chestTitle = chestTitle
        this.displayScale = displayScale
    }

    /** Registers a custom boat of [addon] configured via [VesselSpecBuilder]. */
    fun boat(addon: Addon, name: String, configure: VesselSpecBuilder.() -> Unit = {}): VesselType =
        vessel(addon, name, false, configure)

    /**
     * Registers a custom raft of [addon]: the bamboo raft model with the given texture. Everything said at [boat] applies;
     * the textures follow `entity/boat/bamboo.png` (128x64) and `entity/chest_boat/bamboo.png` (128x128).
     */
    @JvmOverloads
    fun raft(
        addon: Addon,
        name: String,
        texture: String,
        chestTexture: String? = null,
        chestTitle: Component? = null,
        displayScale: Float = 1f
    ): VesselType = vessel(addon, name, true) {
        this.texture = texture
        this.chestTexture = chestTexture
        this.chestTitle = chestTitle
        this.displayScale = displayScale
    }

    /** Registers a custom raft of [addon] configured via [VesselSpecBuilder]. */
    fun raft(addon: Addon, name: String, configure: VesselSpecBuilder.() -> Unit = {}): VesselType =
        vessel(addon, name, true, configure)

    private fun vessel(addon: Addon, name: String, raft: Boolean, configure: VesselSpecBuilder.() -> Unit): VesselType {
        val type = VesselSpecBuilder(addon.namespace(), name, raft).apply(configure).build()
        VesselRegistry.register(type)
        return type
    }

    /**
     * Registers a custom minecart of [addon]: the vanilla minecart model with the given texture, a real vanilla minecart
     * in every other respect ([MinecartType]). Place it with an item that has the
     * [MinecartItem][xyz.xenondevs.nova.world.item.behavior.MinecartItem] behavior.
     */
    @JvmOverloads
    fun minecart(
        addon: Addon,
        name: String,
        texture: String,
        displayScale: Float = 1f,
        maxSpeed: Double? = null,
        slowWhenEmpty: Boolean? = null,
        chestTitle: Component? = null
    ): MinecartType = minecart(addon, name) {
        this.texture = texture
        this.displayScale = displayScale
        this.maxSpeed = maxSpeed
        this.slowWhenEmpty = slowWhenEmpty
        this.chestTitle = chestTitle
    }

    /** Registers a custom minecart of [addon] configured via [CartSpecBuilder]. */
    fun minecart(addon: Addon, name: String, configure: CartSpecBuilder.() -> Unit = {}): MinecartType {
        val type = CartSpecBuilder(addon.namespace(), name).apply(configure).build()
        CartRegistry.register(type)
        return type
    }
}
