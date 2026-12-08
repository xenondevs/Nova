package xyz.xenondevs.nova.registry

import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.BlockSpecBuilder
import xyz.xenondevs.nova.ui.menu.creative.CreativeTabs
import xyz.xenondevs.nova.world.item.modelFrom
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.world.item.behavior.ItemBehaviorHolder
import xyz.xenondevs.nova.resources.builder.layout.item.ConditionItemModelProperty
import xyz.xenondevs.nova.resources.builder.layout.item.DisplayContext
import xyz.xenondevs.nova.resources.builder.layout.item.SelectItemModelProperty
import xyz.xenondevs.nova.resources.builder.model.ModelBuilder

private typealias ItemModelSelectorScopeBuilder = xyz.xenondevs.nova.resources.builder.layout.item.ItemModelSelectorScope.() -> ModelBuilder

/**
 * Registration front end of the engine: the "core" other addons build content on.
 *
 * ## The namespace is always the caller's
 *
 * Everything registered through here is keyed with **your** addon's id.
 * `EngineRegistry(MyAddon).block("ruby_stairs", BlockShape.STAIRS)` registers the block
 * `myaddon:ruby_stairs`, its placing item `myaddon:ruby_stairs`, and looks its models up under
 * `assets/models/block/ruby_stairs*` of *your* addon. The host engine ships no content.
 *
 * ## What a block is
 *
 * A custom block is a real vanilla block (the host of its [BlockShape]) with an identity
 * recorded in the chunk. The game places it, updates it and breaks it; the engine draws the
 * models. There is no behaviour class per block and nothing to implement: choose a shape,
 * author the models, done.
 *
 * The full cubes ([BlockShape.SOLID], [BlockShape.PILLAR], [BlockShape.FALLING]) are registered
 * as real Nova blocks instead ([BlockShape.isNovaBlock]): same call, same models and drops, plus
 * the block properties a host would have given them (`strength`, `tool`, `sounds`, ...).
 *
 * ```kotlin
 * object MyAddon : Addon()
 *
 * @Init(stage = InitStage.PRE_PACK)
 * object MyBlocks {
 *     private val engine = EngineRegistry(MyAddon)
 *
 *     val RUBY_STAIRS = engine.block("ruby_stairs", BlockShape.STAIRS)
 *     val RUBY_CROP   = engine.block("ruby_crop", BlockShape.PLANT) { crop(growthSeconds = 90.0) }
 * }
 * ```
 *
 * Models for a stairs block named `ruby_stairs` are `ruby_stairs`, `ruby_stairs_inner` and
 * `ruby_stairs_outer`, vanilla's own names with the block name swapped in. A crop adds
 * `ruby_crop_stage_0`, `ruby_crop_stage_1`, ... and the stage count follows the files.
 */
class EngineRegistry(private val addon: Addon) {

    private val registeredItems = ArrayList<RegistryEntry.Paper<ItemType>>()

    /**
     * Registers a custom block and the item that places it, using [shape]'s default host (or an overridden [BlockSpecBuilder.baseBlock]).
     */
    @JvmOverloads
    fun block(
        name: String,
        shape: BlockShape,
        itemModel: String? = null,
        sprite: Boolean = false,
        configure: BlockSpecBuilder.() -> Unit = {}
    ): BlockSpec {
        val id = Key.key(addon.namespace(), name)
        val builder = BlockSpecBuilder(id, shape).apply(configure)
        return registerBlock(name, builder, itemModel, sprite)
    }

    /**
     * Registers a custom block backed directly by [baseBlock] (e.g. `BlockType.STONE_STAIRS`, `BlockType.OAK_SLAB`),
     * inferring the [BlockShape] from [baseBlock].
     */
    @JvmOverloads
    fun block(
        name: String,
        baseBlock: org.bukkit.block.BlockType,
        itemModel: String? = null,
        sprite: Boolean = false,
        configure: BlockSpecBuilder.() -> Unit = {}
    ): BlockSpec {
        val id = Key.key(addon.namespace(), name)
        val builder = BlockSpecBuilder(id, explicitShape = null, initialBaseBlockKey = baseBlock.key).apply(configure)
        return registerBlock(name, builder, itemModel, sprite)
    }

    /**
     * Registers a custom block backed directly by [baseBlock] (e.g. `BlockTypeKeys.STONE_STAIRS`),
     * inferring the [BlockShape] safely during `PRE_PACK` before registries boot.
     */
    @JvmOverloads
    fun block(
        name: String,
        baseBlock: io.papermc.paper.registry.TypedKey<org.bukkit.block.BlockType>,
        itemModel: String? = null,
        sprite: Boolean = false,
        configure: BlockSpecBuilder.() -> Unit = {}
    ): BlockSpec {
        val id = Key.key(addon.namespace(), name)
        val builder = BlockSpecBuilder(id, explicitShape = null, initialBaseBlockKey = baseBlock.key()).apply(configure)
        return registerBlock(name, builder, itemModel, sprite)
    }

    /**
     * Registers a custom block whose [BlockSpecBuilder.baseBlock] or [BlockSpecBuilder.shape] is configured inside [configure].
     */
    fun block(
        name: String,
        itemModel: String? = null,
        sprite: Boolean = false,
        configure: BlockSpecBuilder.() -> Unit
    ): BlockSpec {
        val id = Key.key(addon.namespace(), name)
        val builder = BlockSpecBuilder(id).apply(configure)
        return registerBlock(name, builder, itemModel, sprite)
    }

    private fun registerBlock(
        name: String,
        builder: BlockSpecBuilder,
        itemModel: String?,
        sprite: Boolean
    ): BlockSpec {
        val spec = builder.build()
        val shape = spec.shape
        if (shape.isNovaBlock) {
            val item = xyz.xenondevs.nova.world.block.host.nova.NovaCubes.register(addon, spec, builder.resolvedItemName ?: name, itemModel, sprite)
            registeredItems += item
            if (!spec.hidden) CreativeTabs.register(addon, item)
            return spec
        }
        val chest = shape == BlockShape.CHEST && itemModel == null && !sprite
        val modelPath = if (chest) null else itemModel ?: if (sprite || spec.crop != null) null else spec.model.value()
        val item = addon.item(builder.resolvedItemName ?: name) {
            hidden(spec.hidden)
            if (chest) modelDefinition {
                model = chestSpecialModel {
                    val tex = spec.chestTexture ?: Key.key("minecraft", defaultChestTextureName(spec))
                    texture = xyz.xenondevs.nova.resources.ResourcePath(xyz.xenondevs.nova.resources.ResourceType.ChestTexture, tex.namespace(), tex.value())
                }
            }
            else if (modelPath != null) modelDefinition { model = buildModel { getModel(modelPath) } }
            spec.itemConfigure?.invoke(this)
        }
        registeredItems += item
        BlockRegistry.register(spec, item)
        val ns = addon.namespace()
        xyz.xenondevs.nova.resources.builder.task.WailaIcons.register(
            spec.id,
            if (chest) xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.Chest(spec)
            else if (modelPath != null) xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.ModelPath(if (':' in modelPath) Key.key(modelPath) else Key.key(ns, modelPath))
            else xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.Sprite(Key.key(ns, "item/${builder.resolvedItemName ?: name}"))
        )
        if (!spec.hidden) CreativeTabs.register(addon, item)
        return spec
    }

    private fun defaultChestTextureName(spec: BlockSpec): String = when (spec.hostItemKey?.value()) {
        "trapped_chest" -> "trapped"
        "copper_chest" -> "copper"
        "exposed_copper_chest" -> "copper_exposed"
        "weathered_copper_chest" -> "copper_weathered"
        "oxidized_copper_chest" -> "copper_oxidized"
        else -> "normal"
    }

    /**
     * Registers an item in **your** namespace and, unless [hidden], lists it in
     * the creative menu under your addon's own tab.
     */
    @JvmOverloads
    fun item(
        name: String,
        vararg behaviors: ItemBehaviorHolder,
        displayName: Component? = null,
        hidden: Boolean = false,
        configure: NovaItemBuilder.() -> Unit = {}
    ): RegistryEntry.Paper<ItemType> = addon.item(name) {
        behaviors(*behaviors)
        displayName?.let { name(it) }
        hidden(hidden)
        configure()
    }.also { entry ->
        registeredItems += entry
        if (!hidden) CreativeTabs.register(addon, entry)
    }

    /**
     * Makes [sapling] (a [BlockShape.SAPLING] block) grow into a tree **exactly as a vanilla sapling does**: vanilla's
     * random-tick timing (light 9, a 1 in 7 roll, two stages), bone meal's 45 %, and the game's own tree generator
     * for [type] (shape, height, the room it needs). Every log of that tree is [log] (a full-cube pillar block, with the
     * generator's axis), every leaf the vanilla [leaves]. The crown's leaves do not decay while a [log] stands within reach of them (a custom log is not a vanilla log, so the engine does the measuring), decay as vanilla's do once it is gone, and drop [sapling] where their material would drop a vanilla sapling.
     */
    @JvmOverloads
    fun tree(sapling: BlockSpec, log: BlockSpec, leaves: io.papermc.paper.registry.TypedKey<org.bukkit.block.BlockType>, type: org.bukkit.TreeType = org.bukkit.TreeType.TREE) {
        xyz.xenondevs.nova.world.block.host.world.TreeGrower.register(sapling, log, leaves.key(), type)
    }

    @JvmOverloads
    fun tree(sapling: BlockSpec, log: BlockSpec, leaves: org.bukkit.block.BlockType, type: org.bukkit.TreeType = org.bukkit.TreeType.TREE) {
        xyz.xenondevs.nova.world.block.host.world.TreeGrower.register(sapling, log, leaves.key, type)
    }

    /**
     * Registers an item that looks different in the hand than everywhere else, like vanilla's spear
     * and trident: a flat sprite in inventories, on the ground, in item frames and **on shelves**,
     * a bigger model in the first- and third-person hand.
     *
     * The flat sprite is `textures/item/<name>.png`. The held model is either
     *  - generated from [inHandParent] with the texture `textures/item/<name>_in_hand.png`
     *    (the spear: `minecraft:item/spear_in_hand`, whose 32x32 texture the parent frames for you), or
     *  - authored by you: [inHandModel], a path below `models/` of your addon (`item/ruby_trident_in_hand`).
     *
     * With [throwingModel] the held model switches to it while the item is being used (a drawn trident).
     *
     * The item definition is a `select` on `display_context`, exactly like vanilla's — built the other
     * way round from what you might expect: the *hand* contexts name the held model and everything
     * else falls back to the flat sprite. Nova's `DisplayContext` cannot name `on_shelf`, and vanilla
     * lists `on_shelf` among the flat contexts; with the hand-first select the shelf (and any other
     * context Nova does not know) lands on the flat sprite, which is exactly vanilla's behaviour.
     */
    fun heldItem(
        name: String,
        vararg behaviors: ItemBehaviorHolder,
        inHandParent: String? = null,
        inHandModel: String? = null,
        throwingModel: String? = null,
        displayName: Component? = null,
        hidden: Boolean = false,
        configure: NovaItemBuilder.() -> Unit = {}
    ): RegistryEntry.Paper<ItemType> {
        require((inHandParent == null) != (inHandModel == null)) { "$name: give exactly one of inHandParent and inHandModel" }
        return item(name, *behaviors, displayName = displayName, hidden = hidden) {
            configure()
            modelDefinition {
                model = select(SelectItemModelProperty.DisplayContext) {
                    val held: ItemModelSelectorScopeBuilder = {
                        if (inHandParent != null) modelFrom(inHandParent, "item/${id.value()}_in_hand")
                        else getModel(inHandModel!!)
                    }
                    case[listOf(
                        DisplayContext.FIRSTPERSON_LEFTHAND, DisplayContext.FIRSTPERSON_RIGHTHAND,
                        DisplayContext.THIRDPERSON_LEFTHAND, DisplayContext.THIRDPERSON_RIGHTHAND,
                        DisplayContext.HEAD
                    )] = if (throwingModel == null) buildModel(held) else condition(ConditionItemModelProperty.UsingItem) {
                        onTrue = buildModel { getModel(throwingModel) }
                        onFalse = buildModel(held)
                    }
                    // gui, ground, fixed, on_shelf and everything else: the flat sprite
                    fallback = buildModel { defaultModel }
                }
            }
        }
    }

    /**
     * Registers the hidden item whose definition is the model drawn while a thrown
     * trident of yours is in flight, and returns it for
     * [Trident][xyz.xenondevs.nova.world.item.behavior.Trident].
     *
     * A thrown trident is shown by an `ItemDisplay`, and an `ItemDisplay` resolves
     * an *item definition*, not a model file. The definition also has to be separate
     * from the trident's own: that one is usually a `select` on `display_context`,
     * which an `ItemDisplay` would resolve to the flat 2D sprite.
     *
     * @param model model path inside your addon's assets, e.g. `item/ruby_trident_in_hand`
     */
    fun thrownModel(name: String, model: String): RegistryEntry.Paper<ItemType> =
        addon.item(name) {
            hidden(true)
            modelDefinition { this.model = buildModel { getModel(model) } }
        }.also { registeredItems += it }

    /**
     * Registers the hidden item whose model is [model] (a path below `models/` of your addon). Parts of a
     * [custom entity][entity] and anything an item display should draw are items like this one.
     */
    fun modelItem(name: String, model: String): RegistryEntry.Paper<ItemType> = thrownModel(name, model)

    /** Adds an already-registered item to your creative tab. */
    fun showInCreative(item: RegistryEntry.Paper<ItemType>) = CreativeTabs.register(addon, item)

    /** Sets the icon and display name of your addon's creative tab.
     * Defaults to the first registered item and the addon's name.
     */
    @JvmOverloads
    fun creativeTab(icon: ItemStack? = null, title: Component? = null) =
        CreativeTabs.configure(addon, icon, title)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.boat */
    @JvmOverloads
    fun boat(
        name: String,
        texture: String,
        chestTexture: String? = null,
        chestTitle: Component? = null,
        displayScale: Float = 1f
    ): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.boat(addon, name, texture, chestTexture, chestTitle, displayScale)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.boat */
    fun boat(
        name: String,
        configure: xyz.xenondevs.nova.world.vehicle.VesselSpecBuilder.() -> Unit = {}
    ): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.boat(addon, name, configure)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.raft */
    @JvmOverloads
    fun raft(
        name: String,
        texture: String,
        chestTexture: String? = null,
        chestTitle: Component? = null,
        displayScale: Float = 1f
    ): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.raft(addon, name, texture, chestTexture, chestTitle, displayScale)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.raft */
    fun raft(
        name: String,
        configure: xyz.xenondevs.nova.world.vehicle.VesselSpecBuilder.() -> Unit = {}
    ): xyz.xenondevs.nova.world.vehicle.vessel.VesselType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.raft(addon, name, configure)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.minecart */
    @JvmOverloads
    fun minecart(
        name: String,
        texture: String,
        displayScale: Float = 1f,
        maxSpeed: Double? = null,
        slowWhenEmpty: Boolean? = null,
        chestTitle: Component? = null
    ): xyz.xenondevs.nova.world.vehicle.cart.MinecartType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.minecart(addon, name, texture, displayScale, maxSpeed, slowWhenEmpty, chestTitle)

    /** @see xyz.xenondevs.nova.world.vehicle.Vehicles.minecart */
    fun minecart(
        name: String,
        configure: xyz.xenondevs.nova.world.vehicle.CartSpecBuilder.() -> Unit = {}
    ): xyz.xenondevs.nova.world.vehicle.cart.MinecartType =
        xyz.xenondevs.nova.world.vehicle.Vehicles.minecart(addon, name, configure)

    /** @see xyz.xenondevs.nova.world.fluid.Fluids.register */
    fun fluid(
        name: String,
        configure: xyz.xenondevs.nova.world.fluid.FluidSpecBuilder.() -> Unit = {}
    ): xyz.xenondevs.nova.world.fluid.FluidType =
        xyz.xenondevs.nova.world.fluid.Fluids.register(addon, name, configure)

    /** Every item registered by this addon, in registration order. */
    fun items(): List<RegistryEntry.Paper<ItemType>> = registeredItems.toList()
}
