package xyz.xenondevs.nova.world.block.host

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import xyz.xenondevs.nova.config.OptimizeConfig
import xyz.xenondevs.nova.world.block.host.optimize.OptimizeService
import xyz.xenondevs.nova.world.block.host.optimize.WorldAudit
import xyz.xenondevs.nova.world.block.host.display.DisplayManager
import xyz.xenondevs.nova.world.block.host.display.Pieces
import xyz.xenondevs.nova.world.block.host.model.VanillaStates
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import xyz.xenondevs.nova.world.block.host.world.GravityListener
import xyz.xenondevs.nova.world.block.host.world.TrappedChests
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.block.novaBlock
import xyz.xenondevs.nova.world.fluid.Fluids

/** Diagnostic helpers backing `/nova debug hostBlocks ...`. */
internal object HostDebug {

    fun list(): List<Component> =
        CustomBlocks.all().sortedBy { it.id.asString() }.map {
            if (it.isNovaBlock) {
                Component.translatable(
                    "command.nova.host_blocks.list.entry_nova",
                    NamedTextColor.GRAY,
                    Component.text(it.id.asString(), NamedTextColor.AQUA),
                    Component.text(it.shape.name, NamedTextColor.WHITE)
                )
            } else {
                Component.translatable(
                    "command.nova.host_blocks.list.entry",
                    NamedTextColor.GRAY,
                    Component.text(it.id.asString(), NamedTextColor.AQUA),
                    Component.text(it.shape.name, NamedTextColor.WHITE)
                )
            }
        }

    fun stats(): List<Component> = listOf(
        Component.translatable(
            "command.nova.host_blocks.stats.blocks",
            NamedTextColor.GRAY,
            Component.text(BlockRegistry.all().size, NamedTextColor.AQUA),
            Component.text(BlockRegistry.allNova().size, NamedTextColor.AQUA)
        ),
        Component.translatable(
            "command.nova.host_blocks.stats.cells",
            NamedTextColor.GRAY,
            Component.text(BlockStore.count(), NamedTextColor.AQUA)
        ),
        Component.translatable(
            "command.nova.host_blocks.stats.display_groups",
            NamedTextColor.GRAY,
            Component.text(DisplayManager.groupCount(), NamedTextColor.AQUA)
        ),
        Component.translatable(
            "command.nova.host_blocks.stats.falling",
            NamedTextColor.GRAY,
            Component.text(GravityListener.count(), NamedTextColor.AQUA)
        ),
        Component.translatable(
            "command.nova.host_blocks.stats.chests",
            NamedTextColor.GRAY,
            Component.text(TrappedChests.count(), NamedTextColor.AQUA)
        ),
        Component.translatable(
            "command.nova.host_blocks.stats.fluids",
            NamedTextColor.GRAY,
            Component.text(Fluids.count(), NamedTextColor.AQUA)
        )
    )

    fun checkSync(): List<Component> = DisplayManager.outOfSync().let { bad ->
        listOf(
            Component.translatable(
                "command.nova.host_blocks.check_sync.summary",
                NamedTextColor.GRAY,
                Component.text(DisplayManager.groupCount(), NamedTextColor.AQUA),
                Component.text(bad.size, if (bad.isEmpty()) NamedTextColor.GREEN else NamedTextColor.RED)
            )
        ) + bad.take(10).map { Component.text(it, NamedTextColor.YELLOW) }
    }

    fun checkModels(): List<Component> = Audit.reportComponents(Audit.run())

    fun info(sender: CommandSender, x: Int, y: Int, z: Int): List<Component> {
        val world: World = (sender as? Player)?.world ?: org.bukkit.Bukkit.getWorlds().first()
        return info(world, x, y, z)
    }

    fun info(world: World, x: Int, y: Int, z: Int): List<Component> =
        info(world.getBlockAt(x, y, z))

    fun info(block: Block): List<Component> {
        val entry = BlockStore[block]
        if (entry == null) {
            val fluid = Fluids[block]
            if (fluid != null) {
                val [type, level] = fluid
                return listOf(
                    Component.translatable(
                        "command.nova.host_blocks.info.fluid",
                        NamedTextColor.GRAY,
                        Component.text(type.id.asString(), NamedTextColor.AQUA),
                        Component.text(level, NamedTextColor.AQUA),
                        Component.text(type.vanillaParticles.toString(), NamedTextColor.WHITE)
                    )
                )
            }
            val blockData = block.blockData
            if (blockData is xyz.xenondevs.nova.world.block.NovaBlockState) {
                return listOf(
                    Component.translatable(
                        "command.nova.host_blocks.info.nova_block",
                        NamedTextColor.GRAY,
                        Component.text(blockData.novaBlock.key.asString(), NamedTextColor.AQUA),
                        Component.text(blockData.asString, NamedTextColor.WHITE)
                    )
                )
            }
            return listOf(
                Component.translatable(
                    "command.nova.host_blocks.info.none",
                    NamedTextColor.RED,
                    Component.text("${block.blockType.key().asString()} (${block.x}, ${block.y}, ${block.z})", NamedTextColor.AQUA)
                )
            )
        }
        val state = VanillaStates.of(block)
        val pieces = Pieces.custom(entry.spec, block.blockType, state, entry.age)
        val drawn = DisplayManager.drawnPieces(block)
        val expected = pieces.joinToString("") { "${it.item.asString()}:${it.xRot}:${it.yRot}," }
        val modelsText = if (pieces.isEmpty()) {
            Component.translatable("command.nova.host_blocks.info.models_empty", NamedTextColor.RED)
        } else {
            Component.text(pieces.joinToString { "${it.item.asString()}(x${it.xRot},y${it.yRot})" }, NamedTextColor.WHITE)
        }
        return listOf(
            Component.translatable(
                "command.nova.host_blocks.info.header",
                NamedTextColor.GRAY,
                Component.text(entry.spec.id.asString(), NamedTextColor.AQUA),
                Component.text(entry.age, NamedTextColor.AQUA),
                Component.text("${block.blockData.asString} @ (${block.x}, ${block.y}, ${block.z})", NamedTextColor.WHITE)
            ),
            Component.translatable("command.nova.host_blocks.info.models", NamedTextColor.GRAY, modelsText),
            Component.translatable(
                "command.nova.host_blocks.info.drawn",
                NamedTextColor.GRAY,
                if (drawn != null) Component.text(drawn, NamedTextColor.WHITE)
                else Component.translatable("command.nova.host_blocks.info.drawn_nothing", NamedTextColor.RED)
            ),
            Component.translatable(
                "command.nova.host_blocks.info.in_sync",
                NamedTextColor.GRAY,
                Component.text((drawn == expected).toString(), if (drawn == expected) NamedTextColor.GREEN else NamedTextColor.RED)
            )
        )
    }

    fun worldAudit(): List<Component> =
        if (OptimizeConfig.worldAudit.get()) WorldAudit.auditComponents()
        else listOf(Component.translatable("command.nova.host_blocks.world_audit.disabled", NamedTextColor.RED))

    fun performance(): List<Component> = OptimizeService.reportComponents()

    fun playerViews(): List<Component> = OptimizeService.censusComponents()

    fun worldAdvice(): List<Component> = WorldAudit.adviceComponents()

    fun reload(): List<Component> = OptimizeService.reloadComponents()
}
