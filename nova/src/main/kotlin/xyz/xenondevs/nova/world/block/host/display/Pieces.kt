package xyz.xenondevs.nova.world.block.host.display

import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.model.BlockStateMap
import xyz.xenondevs.nova.world.block.host.model.ModelNames
import xyz.xenondevs.nova.resources.builder.task.HostLookup
import net.kyori.adventure.key.Key
import org.bukkit.block.BlockType

/**
 * One model of a display: which item definition to show and how to turn it.
 *
 * @property item  the item-model key the display's `item_model` component points at
 * @property xRot  rotation about X in blockstate degrees (clockwise, as in vanilla files)
 * @property yRot  rotation about Y in blockstate degrees
 */
data class Piece(val item: Key, val xRot: Int, val yRot: Int)

/**
 * A model a block can show: its key, the part that asked for it (`null` for the base model),
 * the host it was asked on, and the growth age.
 */
data class Wanted(val model: Key, val part: BlockStateMap.Part?, val host: BlockType, val age: Int)

/**
 * Turns "this host block in this state" into the list of models that draw it.
 *
 * This is the single piece of translation logic between the world and the pack:
 * the vanilla blockstate file picks the parts (variant or multipart, with `when`
 * conditions), [ModelNames] maps each vanilla model name onto the addon's own, and
 * [DisplayIds] names the item definition the pack task wrote for it. The pack task
 * calls [customModelsOf] for the same inputs, so both sides always agree.
 */
object Pieces {

    /** Pieces for a vanilla block nobody owns (the host drawn as itself). */
    fun mirror(host: BlockType, state: Map<String, String>): List<Piece> =
        BlockStateMap.partsFor(host.key.value(), state).mapNotNull { part ->
            val model = DisplayIds.vanillaModel(part)
            if (DisplayIds.needsBake(part)) {
                val baked = DisplayIds.bakedModel(model, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot))
                val bakedItem = DisplayIds.mirrorItem(baked)
                if (HostLookup.hasItem(bakedItem.asString())) return@mapNotNull Piece(bakedItem, 0, 0)
            }
            val item = DisplayIds.mirrorItem(model)
            if (!HostLookup.hasItem(item.asString())) null
            else Piece(item, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot))
        }

    /**
     * Pieces for a block of [spec] sitting on [host] in [state]. [age] is the growth age of a crop.
     */
    fun custom(spec: BlockSpec, host: BlockType, state: Map<String, String>, age: Int): List<Piece> {
        val all = BlockStateMap.partsFor(host.key.value(), state)
        val parts = if (spec.stacked) all.takeLast(1) else all
        if (parts.isEmpty()) return fallback(spec, age)
        val out = ArrayList<Piece>(parts.size)
        for (part in parts) {
            val piece = resolve(spec, host, part, age)
            if (piece != null) out += piece
        }
        return out.ifEmpty { fallback(spec, age) }
    }

    private fun fallback(spec: BlockSpec, age: Int): List<Piece> {
        val key = DisplayIds.customItem(modelKey(spec, spec.modelName, age))
        return if (HostLookup.hasItem(key.asString())) listOf(Piece(key, 0, 0)) else emptyList()
    }

    /**
     * True when the pack has the very model [part] asks for. [resolve] falls back to the base model when it does
     * not, which draws *something* but not the right shape: [xyz.xenondevs.nova.world.block.host.Audit] counts those.
     */
    fun hasExactModel(spec: BlockSpec, host: BlockType, part: BlockStateMap.Part, age: Int): Boolean {
        val name = ModelNames.rename(part.model, host.key.value(), baseName(spec, host))
        val model = modelKey(spec, name, age)
        val key = if (DisplayIds.needsBake(part))
            DisplayIds.customItem(DisplayIds.bakedModel(model, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot)))
        else DisplayIds.customItem(model)
        return HostLookup.hasItem(key.asString())
    }

    private fun resolve(spec: BlockSpec, host: BlockType, part: BlockStateMap.Part, age: Int): Piece? {
        val name = ModelNames.rename(part.model, host.key.value(), baseName(spec, host))
        val model = modelKey(spec, name, age)
        if (DisplayIds.needsBake(part)) {
            val baked = DisplayIds.bakedModel(model, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot))
            val item = DisplayIds.customItem(baked)
            if (HostLookup.hasItem(item.asString())) return Piece(item, 0, 0)
        }
        val item = DisplayIds.customItem(model)
        if (HostLookup.hasItem(item.asString())) return Piece(item, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot))
        // The addon did not author this variant: draw its base model instead.
        val base = DisplayIds.customItem(modelKey(spec, baseName(spec, host), age))
        return if (HostLookup.hasItem(base.asString()))
            Piece(base, DisplayIds.norm(part.xRot), DisplayIds.norm(part.yRot)) else null
    }

    /** The base name of [spec]'s models on [host] (see [ModelNames.baseFor]). */
    fun baseName(spec: BlockSpec, host: BlockType): String =
        ModelNames.baseFor(spec.modelName, spec.hostPlaced.first().key.value(), host.key.value())

    fun modelKey(spec: BlockSpec, name: String, age: Int): Key =
        Key.key(spec.model.namespace(), "block/" + if (spec.crop != null) "${name}_stage_$age" else name)

    /**
     * Every model a block can draw, for the pack task: the models of every part of every host
     * (and of every growth stage).
     * The same model may appear with several parts: a part that is uv-locked is baked per rotation.
     */
    fun customModelsOf(spec: BlockSpec, stages: Int): Set<Wanted> {
        val out = LinkedHashSet<Wanted>()
        val ages = if (spec.crop != null) 0 until stages.coerceAtLeast(1) else 0..0
        for (host in spec.hostPlaced) {
            val parts = BlockStateMap.allParts(host.key.value())
            for (age in ages) {
                out += Wanted(modelKey(spec, baseName(spec, host), age), null, host, age)
                for (part in parts) {
                    val name = ModelNames.rename(part.model, host.key.value(), baseName(spec, host))
                    out += Wanted(modelKey(spec, name, age), part, host, age)
                }
            }
        }
        return out
    }
}
