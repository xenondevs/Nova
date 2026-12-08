package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.world.block.host.display.Pieces
import xyz.xenondevs.nova.world.block.host.model.BlockStateMap
import xyz.xenondevs.nova.world.block.host.model.VanillaStates
import org.bukkit.craftbukkit.block.data.CraftBlockData

/**
 * `/nova debug hostBlocks checkModels`: walks **every blockstate of every host** of every registered block and
 * checks that the pack can draw it.
 *
 * For each state it asks the vanilla blockstate file which parts apply, resolves them to the pack's item
 * definitions exactly like the live display does ([Pieces.custom]) and reports
 *  - (informational) states for which the blockstate file selects no part at all: vanilla draws nothing there
 *    either, e.g. a wall without posts or sides, which the game never produces,
 *  - states where fewer pieces than parts can be drawn (a model missing from the pack),
 *  - parts whose rotation is not a multiple of 90 degrees.
 *
 * Running it after a pack build is the cheap way to prove that stairs, doors, trapdoors, buttons and
 * every other rotated state have a model; the rotation *direction* is covered by the unit tests of
 * [xyz.xenondevs.nova.world.block.host.display.Rotations].
 */
internal object Audit {

    class Result(val host: String, val owner: String, val states: Int, val noPart: List<String>, val missing: List<String>, val oddAngles: Int, val wrong: List<String> = emptyList()) {
        val ok: Boolean get() = missing.isEmpty() && oddAngles == 0 && wrong.isEmpty()
    }

    fun run(): List<Result> {
        val results = ArrayList<Result>()
        for (spec in BlockRegistry.all().sortedBy { it.id.asString() }) {
            // a visible-host shape (a chest) draws nothing: the host itself is the display, there is no model to check
            if (spec.shape.visibleHost) continue
            for (host in spec.hostPlaced) {
                val states = (host.createBlockData() as CraftBlockData).state.block.stateDefinition.possibleStates
                val noPart = ArrayList<String>()
                val missing = ArrayList<String>()
                val wrong = ArrayList<String>()
                var odd = 0
                for (state in states) {
                    val map = VanillaStates.ofNms(state)
                    val parts = BlockStateMap.partsFor(host.key.value(), map)
                    val label = map.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
                    if (parts.isEmpty()) {
                        // vanilla draws nothing for this state either; there is nothing to mirror
                        noPart += label
                        continue
                    }
                    odd += parts.count { it.xRot.toInt() % 90 != 0 || it.yRot.toInt() % 90 != 0 }
                    val wanted = if (spec.stacked) 1 else parts.size
                    if (Pieces.custom(spec, host, map, 0).size < wanted) missing += label
                    val shown = if (spec.stacked) parts.takeLast(1) else parts
                    val inexact = shown.filter { !Pieces.hasExactModel(spec, host, it, 0) }
                    if (inexact.isNotEmpty())
                        wrong += label + " -> " + inexact.joinToString("+") { "${it.model}(x${it.xRot.toInt()} y${it.yRot.toInt()})" }
                }
                results += Result(host.key.value(), spec.id.asString(), states.size, noPart, missing, odd, wrong)
            }
        }
        return results
    }

    fun report(results: List<Result>): List<String> {
        val lines = ArrayList<String>()
        for (r in results) {
            val flag = if (r.ok) "ok  " else "FAIL"
            lines += "$flag ${r.owner} on ${r.host}: ${r.states} state(s), ${r.noPart.size} empty, ${r.missing.size} without model, ${r.oddAngles} odd angle(s), ${r.wrong.size} drawn with the wrong model (fallback)"
            r.noPart.take(3).forEach { lines += "      empty in vanilla: $it" }
            r.missing.take(3).forEach { lines += "      no model: $it" }
            r.wrong.take(6).forEach { lines += "      fallback: $it" }
        }
        val bad = results.count { !it.ok }
        lines += "audit: ${results.size} host(s) checked, ${results.sumOf { it.states }} state(s), $bad with problems"
        return lines
    }

    fun reportComponents(results: List<Result>): List<net.kyori.adventure.text.Component> {
        val lines = ArrayList<net.kyori.adventure.text.Component>()
        for (r in results) {
            val statusKey = if (r.ok) "command.nova.host_blocks.audit.status.ok" else "command.nova.host_blocks.audit.status.fail"
            val statusColor = if (r.ok) net.kyori.adventure.text.format.NamedTextColor.GREEN else net.kyori.adventure.text.format.NamedTextColor.RED
            lines += net.kyori.adventure.text.Component.translatable(
                "command.nova.host_blocks.audit.entry",
                net.kyori.adventure.text.format.NamedTextColor.GRAY,
                net.kyori.adventure.text.Component.translatable(statusKey, statusColor),
                net.kyori.adventure.text.Component.text(r.owner, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(r.host, net.kyori.adventure.text.format.NamedTextColor.WHITE),
                net.kyori.adventure.text.Component.text(r.states, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(r.noPart.size, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(r.missing.size, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(r.oddAngles, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                net.kyori.adventure.text.Component.text(r.wrong.size, net.kyori.adventure.text.format.NamedTextColor.AQUA)
            )
            r.noPart.take(3).forEach {
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.audit.empty_in_vanilla",
                    net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY,
                    net.kyori.adventure.text.Component.text(it)
                )
            }
            r.missing.take(3).forEach {
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.audit.no_model",
                    net.kyori.adventure.text.format.NamedTextColor.RED,
                    net.kyori.adventure.text.Component.text(it)
                )
            }
            r.wrong.take(6).forEach {
                lines += net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.audit.fallback",
                    net.kyori.adventure.text.format.NamedTextColor.YELLOW,
                    net.kyori.adventure.text.Component.text(it)
                )
            }
        }
        val bad = results.count { !it.ok }
        lines += net.kyori.adventure.text.Component.translatable(
            "command.nova.host_blocks.audit.summary",
            net.kyori.adventure.text.format.NamedTextColor.GRAY,
            net.kyori.adventure.text.Component.text(results.size, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(results.sumOf { it.states }, net.kyori.adventure.text.format.NamedTextColor.AQUA),
            net.kyori.adventure.text.Component.text(bad, if (bad == 0) net.kyori.adventure.text.format.NamedTextColor.GREEN else net.kyori.adventure.text.format.NamedTextColor.RED)
        )
        return lines
    }
}
