package xyz.xenondevs.nova.world.block.host.nova

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.Rotations
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.Axis
import org.bukkit.Color
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.BlockData
import org.bukkit.craftbukkit.block.data.CraftBlockData
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.world.block.NoteBlockInstrument
import xyz.xenondevs.nova.world.block.sound.SoundGroup
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockBreak
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.layout.block.BackingStateCategory
import xyz.xenondevs.nova.resources.builder.layout.block.BlockModelSelectorScope
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.model.ModelBuilder
import xyz.xenondevs.nova.world.block.NovaBlockState
import xyz.xenondevs.nova.world.block.behavior.BlockBehavior
import xyz.xenondevs.nova.world.block.behavior.BlockBehaviorHolder
import xyz.xenondevs.nova.world.block.behavior.Gravity
import xyz.xenondevs.nova.world.block.state.property.DefaultBlockStateProperties

/**
 * The full-cube shapes ([BlockShape.isNovaBlock]) as real Nova blocks.
 *
 * Everything the host-backed engine does for a cube is said here once, in Nova's own terms:
 *
 *  - **model**: Nova backs the block with a mushroom block state (turning blocks) or a note block state (the others); the model is the addon's
 *    `block/<name>` if it ships one, otherwise generated from the vanilla parent of the shape with the
 *    spec's textures (`cube_all`, `cube_column`, `template_glazed_terracotta`), exactly as the engine
 *    generates the models of a host-backed block. A pillar turns with its axis like a vanilla log.
 *  - **properties**: [BlockSpec.Physical] (hardness, tool, sounds, ...), what a host used to lend.
 *  - **drops** ([SpecDrops]): the block itself, or [BlockSpec.drops], silk touch and experience like an ore.
 *  - **gravity**: Nova's own [Gravity]; [Solidifies] adds concrete powder.
 *
 * Worlds saved while these blocks were host-backed are converted by [NovaMigration].
 */
internal object NovaCubes {

    /** Registers the Nova block of [spec] and its item; returns the item. */
    fun register(addon: Addon, spec: BlockSpec, itemName: String, itemModel: String?, sprite: Boolean): RegistryEntry.Paper<ItemType> {
        val physical = requireNotNull(spec.physical) { "${spec.id.asString()}: no block properties" }
        BlockRegistry.registerNova(spec)
        val particleItem = addon.item("particle_$itemName") { hidden(true) }
        lateinit var item: RegistryEntry.Paper<ItemType>
        val block = addon.block(spec.id.value()) {
            // the engine's blocks are named by their item ("item.<ns>.<name>"); WAILA shows the block's name
            name(Component.translatable("item.${addon.namespace()}.$itemName"))
            // a block that turns (a pillar's axis, a horizontal facing) is backed by a mushroom block state, one that
            // does not turn by a note block state
            val rotates = spec.shape == BlockShape.PILLAR || physical.horizontalFacing
            val category = when (physical.statePool) {
                xyz.xenondevs.nova.world.block.host.StatePool.MUSHROOM -> BackingStateCategory.MUSHROOM_BLOCK
                xyz.xenondevs.nova.world.block.host.StatePool.NOTE -> BackingStateCategory.NOTE_BLOCK
                xyz.xenondevs.nova.world.block.host.StatePool.AUTO -> if (rotates) BackingStateCategory.MUSHROOM_BLOCK else BackingStateCategory.NOTE_BLOCK
            }
            stateBacked(category) { blockModel(spec) }
            breakable(
                hardness = physical.hardness,
                toolCategories = physical.tools,
                toolTier = physical.tier,
                requiresToolForDrops = physical.requiresTool,
                hitParticles = particleItem,
                showBreakAnimation = physical.showBreakAnimation
            )
            explosionResistance(physical.resistance)
            // the builder cannot read these classes without the game booted, so the spec keeps them unset
            // when the addon did not name them and they resolve here, on registration
            sounds(physical.sounds ?: if (spec.shape == BlockShape.FALLING) SoundGroup.SAND else SoundGroup.WOOD)
            noteBlockInstrument(physical.instrument
                ?: if (spec.shape == BlockShape.FALLING) NoteBlockInstrument.SNARE_DRUM else NoteBlockInstrument.BASS_GUITAR)
            pistonReaction(physical.pistonReaction)
            if (physical.light > 0) lightEmission(physical.light)
            if (physical.igniteOdds > 0 || physical.burnOdds > 0 || physical.ignitedByLava)
                flammable(physical.igniteOdds, physical.burnOdds, physical.ignitedByLava)
            mapColor(Color.fromRGB(net.minecraft.world.level.material.MapColor.byId(physical.mapColor).col and 0xFFFFFF))
            when {
                spec.shape == BlockShape.PILLAR -> stateProperties(DefaultBlockStateProperties.AXIS)
                physical.horizontalFacing -> stateProperties(DefaultBlockStateProperties.FACING_HORIZONTAL)
            }
            val behaviors = ArrayList<BlockBehaviorHolder>()
            behaviors += SpecDrops(spec)
            if (spec.shape == BlockShape.FALLING) behaviors += Gravity()
            spec.solidifiesInto?.let { behaviors += Solidifies(spec.id, it) }
            behaviors(*behaviors.toTypedArray())
        }
        item = addon.item(block, itemName) {
            hidden(spec.hidden)
            modelDefinition {
                model = buildModel {
                    when {
                        itemModel != null -> getModel(itemModel)
                        sprite -> defaultModel
                        // vanilla's block items show the block's own (unturned) model
                        else -> baseModel(spec) { modelContent[it] }
                    }
                }
            }
            spec.itemConfigure?.invoke(this)
        }
        spec.item = item
        spec.block = block
        val ns = addon.namespace()
        xyz.xenondevs.nova.resources.builder.task.WailaIcons.register(spec.id, when {
            itemModel != null -> xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.ModelPath(qualify(ns, itemModel))
            sprite -> xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.Sprite(Key.key(ns, "item/$itemName"))
            else -> xyz.xenondevs.nova.resources.builder.task.WailaIcons.Source.Cube(spec)
        })
        particleItems[spec.id] = particleItem
        return item
    }

    internal val particleItems = HashMap<Key, RegistryEntry.Paper<ItemType>>()

    private fun qualify(namespace: String, path: String): Key = if (':' in path) Key.key(path) else Key.key(namespace, path)

    // -- models -----------------------------------------------------------------------------------------

    /** How far glazed terracotta's blockstate turns the model for a facing: south 0, west 90, north 180, east 270. */
    internal fun turn(face: BlockFace): Int = when (face) {
        BlockFace.WEST -> 90
        BlockFace.NORTH -> 180
        BlockFace.EAST -> 270
        else -> 0
    }

    private fun BlockModelSelectorScope.blockModel(spec: BlockSpec): ModelBuilder {
        val base = baseModel(spec) { modelContent[it] }
        return when {
            // vanilla logs: axis=x is x=90 y=90, axis=z is x=90, without uvlock; Nova's rotated() turns the same way
            spec.shape == BlockShape.PILLAR -> base.rotated()
            spec.physical?.horizontalFacing == true -> {
                // vanilla glazed terracotta: facing=south unrotated, west y=90, north y=180, east y=270; a model that
                // looks another way (orientable: north) is turned by the difference
                val origin = spec.physical.facingOrigin
                val y = Math.floorMod(turn(getPropertyValueOrThrow(DefaultBlockStateProperties.FACING_HORIZONTAL)) - turn(origin), 360)
                if (y == 0) base else base.rotateY(Rotations.novaY(y))
            }
            else -> base
        }
    }

    /**
     * The unturned model of [spec]: the addon's own `block/<name>` when it ships one, else the vanilla parent of the
     * shape with the spec's textures. Slots the spec does not name take `all`, then `texture`, then `side`, then
     * its first texture, like the engine's generated models.
     */
    fun baseModel(spec: BlockSpec, lookup: (ResourcePath<ResourceType.Model>) -> Model?): ModelBuilder {
        val own = ResourcePath(ResourceType.Model, spec.model.namespace(), spec.model.value())
        lookup(own)?.let { return ModelBuilder(it) }
        val glazed = spec.physical?.horizontalFacing == true
        val [parent, slots] = when {
            glazed -> "block/template_glazed_terracotta" to listOf("pattern")
            spec.shape == BlockShape.PILLAR -> "block/cube_column" to listOf("end", "side")
            else -> "block/cube_all" to listOf("all")
        }
        val textures = spec.textures
        val fallback = textures["all"] ?: textures["texture"] ?: textures["side"] ?: textures.values.firstOrNull()
            ?: "${spec.id.namespace()}:block/${spec.id.value()}".also {
                LOGGER.warn("${spec.id.asString()}: no model ${spec.model.asString()} and no textures, using the texture $it")
            }
        val model = LinkedHashMap<String, Model.Texture>()
        for (slot in slots) model[slot] = Model.Texture(textures[slot] ?: fallback, spec.translucent)
        textures["particle"]?.let { model["particle"] = Model.Texture(it, spec.translucent) }
        return ModelBuilder(Model(parent = ResourcePath(ResourceType.Model, "minecraft", parent), textures = model))
    }

    // -- helpers ----------------------------------------------------------------------------------------

    /** The Nova block id of a block state, `null` for vanilla states. */
    fun keyOf(data: BlockData): Key? {
        if (data !is NovaBlockState) return null
        val nms = (data as CraftBlockData).state.block
        val id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(nms)
        return Key.key(id.namespace, id.path)
    }

    /** The Nova-backed cube whose state [data] is. */
    fun specOf(data: BlockData): BlockSpec? = keyOf(data)?.let(BlockRegistry::novaByBlock)

    /** A fresh state of the Nova block of [spec]. */
    fun stateOf(spec: BlockSpec): NovaBlockState? =
        spec.block?.get()?.createBlockData() as? NovaBlockState

    /** The state of [spec] the old host [host] stood for: a log keeps its axis. */
    fun stateFromHost(spec: BlockSpec, host: BlockData): NovaBlockState? {
        val state = stateOf(spec) ?: return null
        if (spec.shape == BlockShape.PILLAR) {
            val axis = (host as? org.bukkit.block.data.Orientable)?.axis ?: Axis.Y
            state[DefaultBlockStateProperties.AXIS] = axis
        }
        return state
    }

    // -- behaviours -------------------------------------------------------------------------------------

    /**
     * What a broken cube gives: its own item, or [BlockSpec.drops]; silk touch keeps the block when
     * [BlockSpec.silkTouchDropsSelf]; [BlockSpec.experience] drops like an ore's (harvested, no silk touch).
     * Whether the tool harvests the block at all is Nova's [BlockBreak.BLOCK_DROPS].
     */
    class SpecDrops(private val spec: BlockSpec) : BlockBehavior {

        override fun getDrops(block: Block, state: NovaBlockState, ctx: Context<BlockBreak>): List<ItemStack> {
            if (!ctx[BlockBreak.BLOCK_DROPS]) return emptyList()
            val provider = spec.drops
            if (spec.dropsSelf || provider == null || (spec.silkTouchDropsSelf && silk(ctx))) return listOf(spec.createItemStack())
            return provider(0).map { it.clone() }
        }

        override fun getExp(block: Block, state: NovaBlockState, ctx: Context<BlockBreak>): Int {
            val range = spec.experience ?: return 0
            if (!ctx[BlockBreak.BLOCK_EXP_DROPS] || silk(ctx)) return 0
            return range.random()
        }

        private fun silk(ctx: Context<BlockBreak>): Boolean {
            val tool = ctx[BlockBreak.TOOL_ITEM_STACK].takeUnless { it.isEmpty } ?: ctx[BlockBreak.HELD_ITEM_STACK]
            return !tool.isEmpty && tool.containsEnchantment(Enchantment.SILK_TOUCH)
        }
    }

    /**
     * Concrete powder (`ConcretePowderBlock`): the block becomes [target] when it is placed into or against water,
     * when water comes next to it and when it lands in or against water, each time through a [BlockFormEvent] as in
     * Paper. Falling *into* water (vanilla stops concrete powder at the surface) is [NovaFallingWater]'s.
     */
    class Solidifies(private val self: Key, private val target: Key) : BlockBehavior {

        private fun solid(): NovaBlockState? {
            val spec = BlockRegistry.nova(target)
            if (spec == null) {
                LOGGER.warn("${self.asString()} solidifies into ${target.asString()}, which is not a registered full-cube block")
                return null
            }
            return stateOf(spec)
        }

        /** `getStateForPlacement`: the replaced block held water, or water touches the cell. */
        override fun handlePlace(block: Block, state: NovaBlockState, ctx: Context<xyz.xenondevs.nova.context.intention.BlockPlace>) {
            if (shouldSolidify(block, ctx[xyz.xenondevs.nova.context.intention.BlockPlace.PREVIOUS_BLOCK_STATE])) form(block)
        }

        override fun updateShape(block: Block, state: NovaBlockState, neighbor: Block, neighborState: BlockData): NovaBlockState {
            if (!touchesLiquid(block)) return state
            val solid = solid() ?: return state
            val snapshot = block.state
            snapshot.blockData = solid
            val event = org.bukkit.event.block.BlockFormEvent(block, snapshot)
            org.bukkit.Bukkit.getPluginManager().callEvent(event)
            return if (event.isCancelled) state else solid
        }

        override fun handleFallingBlockLand(block: Block, state: NovaBlockState, replacedState: BlockData, entity: org.bukkit.entity.FallingBlock) {
            if (shouldSolidify(block, replacedState)) form(block)
        }

        /** `CraftEventFactory.handleBlockFormEvent(level, pos, concrete, 3)`. */
        fun form(block: Block) {
            // placement already turned a landing block solid: nothing is left to form
            if (keyOf(block.blockData) != self) return
            val solid = solid() ?: return
            val snapshot = block.state
            snapshot.blockData = solid
            val event = org.bukkit.event.block.BlockFormEvent(block, snapshot)
            org.bukkit.Bukkit.getPluginManager().callEvent(event)
            if (!event.isCancelled) block.setBlockData(solid, true)
        }

        companion object {

            private fun shouldSolidify(block: Block, replaced: BlockData): Boolean =
                canSolidify((replaced as CraftBlockData).state) || touchesLiquid(block)

            /**
             * `ConcretePowderBlock.touchesLiquid`, quirks included: below counts only when the cell itself holds water,
             * and the face test is made against the cell's own position.
             */
            fun touchesLiquid(block: Block): Boolean {
                val level = (block.world as org.bukkit.craftbukkit.CraftWorld).handle
                val pos = net.minecraft.core.BlockPos(block.x, block.y, block.z)
                val test = pos.mutable()
                for (direction in net.minecraft.core.Direction.entries) {
                    var state = level.getBlockState(test)
                    if (direction != net.minecraft.core.Direction.DOWN || canSolidify(state)) {
                        test.setWithOffset(pos, direction)
                        state = level.getBlockState(test)
                        if (canSolidify(state) && !state.isFaceSturdy(level, pos, direction.opposite)) return true
                    }
                }
                return false
            }

            fun canSolidify(state: net.minecraft.world.level.block.state.BlockState): Boolean =
                state.fluidState.`is`(net.minecraft.tags.FluidTags.WATER)
        }
    }
}
