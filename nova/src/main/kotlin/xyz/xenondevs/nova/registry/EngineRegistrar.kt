@file:JvmName("EngineRegistrar")

package xyz.xenondevs.nova.registry

import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.BlockSpecBuilder
import xyz.xenondevs.nova.world.block.host.HostBlocks
import net.kyori.adventure.text.Component
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.world.item.behavior.ItemBehaviorHolder

/**
 * The engine's registration functions, shaped the way Nova's own are: they hang off the [Addon] and read like
 * `addon.item(...)` and `addon.block(...)`, inside the same `@Init(stage = InitStage.PRE_PACK)` object.
 *
 * ```kotlin
 * import xyz.xenondevs.nova.registry.*
 * import xyz.xenondevs.nova.world.block.host.BlockShape
 *
 * @Init(stage = InitStage.PRE_PACK)
 * object MyBlocks {
 *     val RUBY_STAIRS = MyAddon.block("ruby_stairs", BlockShape.STAIRS)
 *     val MAPLE       = MyAddon.boat("maple_boat", "entity/boat/maple", "entity/chest_boat/maple")
 *     val CART        = MyAddon.minecart("ruby_minecart", "entity/minecart/ruby")
 *     val ACID        = MyAddon.fluid("acid") { texture("block/acid"); color = 0x55E048 }
 * }
 * ```
 *
 * Every function is the [EngineRegistry] member of the same name, called on the addon's own registry
 * ([HostBlocks.registry], one per addon), so the two styles can be mixed freely and everything lands in the same
 * namespace and the same creative tab. Nova's own `Addon.item(name) { }` stays Nova's: use [engine] (`MyAddon.engine.item(...)`)
 * for an item that should also be listed in the creative tab and take the engine's behaviours.
 */

/** The engine's [EngineRegistry] for this addon, the same object whichever way you reach it. */
val Addon.engine: EngineRegistry get() = HostBlocks.registry(this)

/** @see EngineRegistry.block */
@JvmOverloads
fun Addon.block(
    name: String,
    shape: BlockShape,
    itemModel: String? = null,
    sprite: Boolean = false,
    configure: BlockSpecBuilder.() -> Unit = {}
): BlockSpec = engine.block(name, shape, itemModel, sprite, configure)

/** @see EngineRegistry.block */
@JvmOverloads
fun Addon.block(
    name: String,
    baseBlock: org.bukkit.block.BlockType,
    itemModel: String? = null,
    sprite: Boolean = false,
    configure: BlockSpecBuilder.() -> Unit = {}
): BlockSpec = engine.block(name, baseBlock, itemModel, sprite, configure)

/** @see EngineRegistry.block */
@JvmOverloads
fun Addon.block(
    name: String,
    baseBlock: io.papermc.paper.registry.TypedKey<org.bukkit.block.BlockType>,
    itemModel: String? = null,
    sprite: Boolean = false,
    configure: BlockSpecBuilder.() -> Unit = {}
): BlockSpec = engine.block(name, baseBlock, itemModel, sprite, configure)

/** @see EngineRegistry.block */
fun Addon.block(
    name: String,
    itemModel: String? = null,
    sprite: Boolean = false,
    configure: BlockSpecBuilder.() -> Unit
): BlockSpec = engine.block(name, itemModel, sprite, configure)

/** @see EngineRegistry.tree */
@JvmOverloads
fun Addon.tree(
    sapling: BlockSpec,
    log: BlockSpec,
    leaves: io.papermc.paper.registry.TypedKey<org.bukkit.block.BlockType>,
    type: org.bukkit.TreeType = org.bukkit.TreeType.TREE
) = engine.tree(sapling, log, leaves, type)

/** @see EngineRegistry.tree */
@JvmOverloads
fun Addon.tree(
    sapling: BlockSpec,
    log: BlockSpec,
    leaves: org.bukkit.block.BlockType,
    type: org.bukkit.TreeType = org.bukkit.TreeType.TREE
) = engine.tree(sapling, log, leaves, type)

/** @see EngineRegistry.heldItem */
fun Addon.heldItem(
    name: String,
    vararg behaviors: ItemBehaviorHolder,
    inHandParent: String? = null,
    inHandModel: String? = null,
    throwingModel: String? = null,
    displayName: Component? = null,
    hidden: Boolean = false,
    configure: NovaItemBuilder.() -> Unit = {}
): RegistryEntry.Paper<ItemType> =
    engine.heldItem(name, *behaviors, inHandParent = inHandParent, inHandModel = inHandModel, throwingModel = throwingModel,
        displayName = displayName, hidden = hidden, configure = configure)

/** @see EngineRegistry.creativeTab */
@JvmOverloads
fun Addon.creativeTab(icon: ItemStack? = null, title: Component? = null) = engine.creativeTab(icon, title)

/** @see EngineRegistry.showInCreative */
fun Addon.showInCreative(item: RegistryEntry.Paper<ItemType>) = engine.showInCreative(item)

/** @see EngineRegistry.boat */
@JvmOverloads
fun Addon.boat(
    name: String,
    texture: String,
    chestTexture: String? = null,
    chestTitle: Component? = null,
    displayScale: Float = 1f
): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
    engine.boat(name, texture, chestTexture, chestTitle, displayScale)

/** @see EngineRegistry.boat */
fun Addon.boat(
    name: String,
    configure: xyz.xenondevs.nova.world.vehicle.VesselSpecBuilder.() -> Unit = {}
): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
    engine.boat(name, configure)

/** @see EngineRegistry.raft */
@JvmOverloads
fun Addon.raft(
    name: String,
    texture: String,
    chestTexture: String? = null,
    chestTitle: Component? = null,
    displayScale: Float = 1f
): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
    engine.raft(name, texture, chestTexture, chestTitle, displayScale)

/** @see EngineRegistry.raft */
fun Addon.raft(
    name: String,
    configure: xyz.xenondevs.nova.world.vehicle.VesselSpecBuilder.() -> Unit = {}
): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
    engine.raft(name, configure)

/** @see EngineRegistry.minecart */
@JvmOverloads
fun Addon.minecart(
    name: String,
    texture: String,
    displayScale: Float = 1f,
    maxSpeed: Double? = null,
    slowWhenEmpty: Boolean? = null,
    chestTitle: Component? = null
): xyz.xenondevs.nova.world.vehicle.cart.MinecartType =
    engine.minecart(name, texture, displayScale, maxSpeed, slowWhenEmpty, chestTitle)

/** @see EngineRegistry.minecart */
fun Addon.minecart(
    name: String,
    configure: xyz.xenondevs.nova.world.vehicle.CartSpecBuilder.() -> Unit = {}
): xyz.xenondevs.nova.world.vehicle.cart.MinecartType =
    engine.minecart(name, configure)

/** @see EngineRegistry.fluid */
fun Addon.fluid(
    name: String,
    configure: xyz.xenondevs.nova.world.fluid.FluidSpecBuilder.() -> Unit = {}
): xyz.xenondevs.nova.world.fluid.FluidType =
    engine.fluid(name, configure)
