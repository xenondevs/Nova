package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.ui.menu.creative.CreativeTabs
import xyz.xenondevs.nova.world.block.event.CustomBlockBreakEvent
import xyz.xenondevs.nova.world.block.event.CustomBlockPlaceEvent
import xyz.xenondevs.nova.registry.EngineRegistry
import xyz.xenondevs.nova.ui.Toasts
import xyz.xenondevs.nova.world.generation.WorldGen
import org.bukkit.block.BlockType
import xyz.xenondevs.nova.world.block.host.model.BlockStateMap

/**
 * Public entry point of Nova's host-block engine for addons.
 *
 * ## What it gives you
 *
 *  - [registry] - [EngineRegistry]: custom blocks on real vanilla hosts ([BlockShape]), items,
 *    the creative menu.
 *  - [blocks] - [CustomBlocks]: ask what is at a position, place, remove, refresh.
 *  - [creative], [toasts], [worldGen], [mobs] and the spear/trident behaviours (boats: [EngineRegistry.boat]).
 *  - Bukkit events: [CustomBlockPlaceEvent], [CustomBlockBreakEvent].
 */
object HostBlocks {

    /** The vanilla blocks that are hosts of at least one registered custom block. */
    @JvmStatic
    val hosts: Set<BlockType> get() = BlockRegistry.hostMaterials()

    private val registries = java.util.IdentityHashMap<xyz.xenondevs.nova.addon.Addon, EngineRegistry>()

    /**
     * The namespace-aware registration front end for [addon]. One registry per addon: asking twice (also through
     * the [EngineRegistrar] extensions, `addon.block(...)`) returns the same one, so [EngineRegistry.items] sees everything.
     */
    @JvmStatic
    @Synchronized
    fun registry(addon: xyz.xenondevs.nova.addon.Addon): EngineRegistry = registries.getOrPut(addon) { EngineRegistry(addon) }

    /** Runtime queries and edits of custom blocks. */
    @JvmStatic
    val blocks: CustomBlocks get() = CustomBlocks

    /** Per-addon creative tabs and the menu that shows them. */
    @JvmStatic
    val creative: CreativeTabs get() = CreativeTabs

    /** Advancement-style toast notifications. */
    @JvmStatic
    val toasts: Toasts get() = Toasts

    /** World generation helpers for Nova blocks. */
    @JvmStatic
    val worldGen: WorldGen get() = WorldGen

    /**
     * The vanilla blockstate parts a host resolves to for a set of properties.
     *
     * Keys and values use vanilla's own spelling (`facing=north`, `half=top`, `north=low`),
     * because the definitions are parsed straight out of the game's own blockstate files.
     * Empty until the first pack build has run.
     */
    @JvmStatic
    fun vanillaPartsOf(host: BlockType, properties: Map<String, String>): List<BlockStateMap.Part> =
        BlockStateMap.partsFor(host.key.value(), properties)
}
