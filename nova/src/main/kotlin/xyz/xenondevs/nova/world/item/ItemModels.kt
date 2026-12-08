package xyz.xenondevs.nova.world.item

import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.layout.item.ItemModelSelectorScope
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.model.ModelBuilder

/**
 * An item model that inherits a vanilla (or your own) model and swaps its textures, the way vanilla does
 * for `golden_pickaxe` (`parent: item/handheld`) or `bow_pulling_1`:
 *
 * ```kotlin
 * modelDefinition { model = buildModel { modelFrom("minecraft:item/handheld", "item/ruby_pickaxe") } }
 * ```
 *
 * The parent supplies the geometry and, above all, the display transforms: `item/handheld` holds a tool
 * the way a sword is held (a plain `item/generated` model, Nova's default, would hold it like a flat sign),
 * `item/bow` and `item/crossbow` carry the bow poses, `item/handheld_rod` the fishing rod pose.
 *
 * @param parent the parent model; a bare path is looked up in `minecraft`
 * @param layers textures of the layers, `layer0`, `layer1`, ...; a bare path is looked up in the addon of the item
 */
fun ItemModelSelectorScope.modelFrom(parent: String, vararg layers: String): ModelBuilder =
    ModelBuilder(
        Model(
            parent = ResourcePath.of(ResourceType.Model, parent, "minecraft"),
            textures = layers.withIndex().associate { [index, texture] ->
                "layer$index" to Model.Texture(if (':' in texture) texture else "${id.namespace()}:$texture")
            }
        )
    )
