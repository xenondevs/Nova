package xyz.xenondevs.nova.ui.waila

import xyz.xenondevs.nova.world.block.host.world.TrappedChests
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.registry.NovaRegistrar
import xyz.xenondevs.nova.registry.RegistryLoader
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.block.data.BlockData
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.registry.NovaRegistries
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.registry.emptyRegistryEntrySet
import xyz.xenondevs.nova.registry.registryEntrySetOf
import xyz.xenondevs.nova.resources.builder.task.WailaIcons

/**
 * Makes Nova see a host-backed custom block as what it is, not as its host.
 *
 * The full cubes are Nova blocks and need none of this. Every other shape is a vanilla host with an identity in
 * [BlockStore], which Nova cannot know about; this tells it in the two places a player meets a block's identity:
 *
 *  - **WAILA**: a [WailaInfoProvider] for every host type in use. On a custom cell it shows the block's name, its
 *    icon (`<namespace>:<name>`, rendered by [xyz.xenondevs.nova.resources.builder.task.WailaIconTask]) and its addon, and keeps
 *    the tool line of the provider Nova would have used (the host decides hardness and tools, so that line is
 *    exact). On a genuine vanilla block of a host type it hands over to that provider unchanged.
 *  - **pick block** (middle click): the custom item instead of the host's, the way vanilla's
 *    `ServerGamePacketListenerImpl.tryPickItem` gives a block's clone item.
 */
internal object Recognition : Listener {

    private lateinit var self: RegistryEntry.Nova<WailaInfoProvider<BlockData>>
    private var fluidSelf: RegistryEntry.Nova<WailaInfoProvider<BlockData>>? = null

    object Registration {

        @InternalInit(stage = InternalInitStage.BOOTSTRAP, runBefore = [RegistryLoader::class])
        fun register() {
            self = NovaRegistrar.wailaInfoProvider<BlockData>("engine_blocks") {
                // runs when Nova builds its registries, after every addon registered its blocks
                priority = Int.MAX_VALUE
                val hosts = BlockRegistry.hostKeys().map { TypedKey.create(RegistryKey.BLOCK, it) }
                blocks = if (hosts.isEmpty()) emptyRegistryEntrySet(RegistryKey.BLOCK) else registryEntrySetOf(hosts)
                infoProvider(::info)
            }
            // a fluid cell uses BlockType.WATER; custom cells report the custom fluid name & fill, vanilla water delegates
            fluidSelf = NovaRegistrar.wailaInfoProvider<BlockData>("engine_fluids") {
                priority = Int.MAX_VALUE
                blocks = registryEntrySetOf(
                    io.papermc.paper.registry.keys.BlockTypeKeys.WATER
                )
                infoProvider(::fluidInfo)
            }
        }
    }

    // -- WAILA --------------------------------------------------------------------------------------------

    private fun info(player: Player, block: Block, state: BlockData): WailaInfo {
        val base = fallback(state.blockType)?.getInfo(player, block, state)
            ?: DefaultWailaInfoProviders.DEFAULT.get().getInfo(player, block, state)
        val spec = BlockStore[block]?.spec ?: return base
        return custom(spec, base)
    }

    /** A fluid cell: the fluid's name with how full the cell is; delegates vanilla water to its default provider. */
    private fun fluidInfo(player: Player, block: Block, state: BlockData): WailaInfo {
        val fluid = xyz.xenondevs.nova.world.fluid.Fluids[block]
            ?: return fallback(state.blockType)?.getInfo(player, block, state)
            ?: DefaultWailaInfoProviders.DEFAULT.get().getInfo(player, block, state)
        val [type, waterLevel] = fluid
        val percent = when {
            waterLevel == 0 || waterLevel >= 8 -> 100
            else -> ((type.sourceLevel - waterLevel).coerceAtLeast(1) * 100) / type.sourceLevel
        }
        val name = Component.translatable(
            "waila.nova.host.fluid",
            NamedTextColor.GRAY,
            type.resolvedName.colorIfAbsent(NamedTextColor.AQUA),
            Component.text(percent)
        )
        val lines = listOf(
            WailaLine(name, WailaLine.Alignment.LEFT),
            WailaLine(addonLine(type.id.namespace()), WailaLine.Alignment.LEFT)
        )
        val icon = WailaIcons.charOf(WailaIcons.fluidIcon(type.id))
        return WailaInfo(icon, lines)
    }

    /** The provider Nova would use for [type] without this one. */
    @Suppress("UNCHECKED_CAST")
    private fun fallback(type: BlockType?): WailaInfoProvider<BlockData>? {
        if (type == null) return null
        val own = self.get()
        val fluidOwn = fluidSelf?.get()
        return NovaRegistries.WAILA_INFO_PROVIDER.entrySet.get()
            .filter { it !== own && it !== fluidOwn && type in it.blocks.get() }
            .maxByOrNull { it.priority } as WailaInfoProvider<BlockData>?
    }

    /** [base] with the custom block's name, icon and addon. */
    private fun custom(spec: BlockSpec, base: WailaInfo): WailaInfo {
        val lines = base.lines.toMutableList()
        if (lines.isNotEmpty()) {
            // Nova's first line is "<name> <tool icons>": keep the tool part
            val first = lines[0]
            val rest = first.text.children().drop(1)
            lines[0] = first.copy(text = Component.text().append(nameOf(spec)).append(rest).build())
        }
        if (lines.size >= 2) {
            lines[lines.size - 1] = lines.last().copy(text = addonLine(spec))
        }
        val icon = WailaIcons.charOf(spec.id) ?: base.icon
        return WailaInfo(icon, lines)
    }

    private fun nameOf(spec: BlockSpec): Component = spec.createItemStack().effectiveName()

    /** Nova's last line: the namespace, capitalized, blue and italic. */
    private fun addonLine(spec: BlockSpec): Component = addonLine(spec.id.namespace())

    private fun addonLine(namespace: String): Component =
        Component.text()
            .append(
                Component.text(
                    namespace.replace('_', ' ').replace('-', ' ')
                        .split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } },
                    NamedTextColor.BLUE,
                    TextDecoration.ITALIC
                )
            )
            .shadowColor(ShadowColor.none())
            .build()

    // -- pick block ---------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun picked(event: io.papermc.paper.event.player.PlayerPickBlockEvent) {
        val stack = BlockStore[event.block]?.spec?.createItemStack()
            ?: TrappedChests.pickStack(event.block) ?: return
        event.isCancelled = true
        pick(event.player, stack, event.targetSlot)
    }

    /**
     * `ServerGamePacketListenerImpl.tryPickItem` with [stack] as the picked item: select it when it is in the
     * hotbar, swap it in from the inventory, or (creative) add it.
     */
    fun pick(player: Player, stack: ItemStack, targetSlot: Int) {
        val handle = (player as org.bukkit.craftbukkit.entity.CraftPlayer).handle
        val nms = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack)
        val inventory = handle.inventory
        val slot = inventory.findSlotMatchingItem(nms)
        if (slot != -1) {
            if (net.minecraft.world.entity.player.Inventory.isHotbarSlot(slot)) inventory.setSelectedSlot(slot)
            else inventory.pickSlot(slot, targetSlot)
        } else if (handle.hasInfiniteMaterials()) {
            inventory.addAndPickItem(nms, targetSlot)
        } else return
        handle.connection.send(net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(inventory.selectedSlot))
        handle.inventoryMenu.broadcastChanges()
    }
}
