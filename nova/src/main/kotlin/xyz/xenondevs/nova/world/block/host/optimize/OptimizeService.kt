package xyz.xenondevs.nova.world.block.host.optimize

import xyz.xenondevs.nova.world.item.logic.DropGuard
import xyz.xenondevs.nova.resources.builder.task.ModelFaceCulling
import xyz.xenondevs.nova.config.OptimizeConfig
import xyz.xenondevs.nova.LOGGER

/**
 * Lifecycle coordinator for the optimization layer: adaptive client view distance,
 * custom item drop guards, and world-setting audit/apply helpers.
 */
object OptimizeService {

    fun start() {
        if (OptimizeConfig.enabled.get()) {
            ClientView.start()
            DropGuard.start()
            LOGGER.info("Host engine: ${summary()}")
            if (OptimizeConfig.worldApply.get()) WorldAudit.apply()
        }
    }

    fun stop() {
        ClientView.stop()
        ClientView.restoreAll()
        DropGuard.stop()
    }

    /** Reloads configuration values and restarts optimization controllers. */
    fun reload(): List<String> {
        ClientView.stop()
        DropGuard.stop()
        val lines = ArrayList<String>()
        if (OptimizeConfig.enabled.get()) {
            ClientView.start()
            DropGuard.start()
            lines += WorldAudit.apply()
        } else {
            ClientView.restoreAll()
        }
        lines += summary()
        return lines
    }

    fun reloadComponents(): List<net.kyori.adventure.text.Component> {
        ClientView.stop()
        DropGuard.stop()
        val lines = ArrayList<net.kyori.adventure.text.Component>()
        if (OptimizeConfig.enabled.get()) {
            ClientView.start()
            DropGuard.start()
            lines += WorldAudit.applyComponents()
        } else {
            ClientView.restoreAll()
        }
        lines += summaryComponent()
        return lines
    }

    /** One-line summary of the active optimization configuration. */
    fun summary(): String {
        if (!OptimizeConfig.enabled.get()) return "optimize: disabled"
        return "optimize: enabled (interval ${OptimizeConfig.intervalTicks.get()} ticks" +
            ", client view ${if (OptimizeConfig.clientViewEnabled.get()) "on (${OptimizeConfig.clientViewSource.get()})" else "off"}" +
            ", adaptive budget ${if (OptimizeConfig.adaptiveEnabled.get()) "on" else "off"}" +
            ", world audit ${if (OptimizeConfig.worldAudit.get()) "on" else "off"}" +
            ", world apply ${if (OptimizeConfig.worldApply.get()) "ON" else "off"})"
    }

    fun summaryComponent(): net.kyori.adventure.text.Component {
        if (!OptimizeConfig.enabled.get()) {
            return net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.optimize.disabled",
                net.kyori.adventure.text.format.NamedTextColor.RED
            )
        }
        fun flag(on: Boolean) = net.kyori.adventure.text.Component.translatable(
            if (on) "command.nova.host_blocks.optimize.flag.on" else "command.nova.host_blocks.optimize.flag.off",
            if (on) net.kyori.adventure.text.format.NamedTextColor.GREEN else net.kyori.adventure.text.format.NamedTextColor.RED
        )
        val cv = if (OptimizeConfig.clientViewEnabled.get()) {
            net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.optimize.flag.on_source",
                net.kyori.adventure.text.format.NamedTextColor.GREEN,
                net.kyori.adventure.text.Component.text(OptimizeConfig.clientViewSource.get(), net.kyori.adventure.text.format.NamedTextColor.AQUA)
            )
        } else flag(false)
        return net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.optimize.summary",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(OptimizeConfig.intervalTicks.get(), net.kyori.adventure.text.format.NamedTextColor.AQUA),
            cv,
            flag(OptimizeConfig.adaptiveEnabled.get()),
            flag(OptimizeConfig.worldAudit.get()),
            flag(OptimizeConfig.worldApply.get())
        )
    }

    fun report(): List<String> =
        listOf(summary()) + ClientView.report() + DropGuard.report() +
            (ModelFaceCulling.lastStats?.toString() ?: "face culling: no pack build in this session yet")

    fun reportComponents(): List<net.kyori.adventure.text.Component> =
        listOf(summaryComponent()) + ClientView.reportComponents() + DropGuard.reportComponents() +
            (ModelFaceCulling.lastStats?.toComponent() ?: net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.optimize.face_culling.none",
                net.kyori.adventure.text.format.NamedTextColor.GRAY
            ))

    fun census(): List<String> =
        listOf("player view distances (Nova PacketEntity):") + ClientView.census() + DropGuard.census()

    fun censusComponents(): List<net.kyori.adventure.text.Component> =
        listOf(
            net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.optimize.census.header",
                net.kyori.adventure.text.format.NamedTextColor.GRAY
            )
        ) + ClientView.censusComponents() + DropGuard.censusComponents()
}
