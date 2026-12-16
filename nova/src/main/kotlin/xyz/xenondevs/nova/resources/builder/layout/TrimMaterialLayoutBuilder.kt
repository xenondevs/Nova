package xyz.xenondevs.nova.resources.builder.layout

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.registry.RegistryElementBuilderDsl
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder

/**
 * A layout builder for armor trim material color palette textures.
 */
@RegistryElementBuilderDsl
class TrimMaterialLayoutBuilder internal constructor(
    private val entryKey: Key,
    val resourcePackBuilder: ResourcePackBuilder
) {
    
    private var texture: ResourcePath<ResourceType.PaletteTexture> =
        ResourcePath(ResourceType.PaletteTexture, entryKey.namespace(), "trim/${entryKey.value()}")
    
    /**
     * Uses the color palette texture at [texture] (`assets/<namespace>/textures/palettes/<path>.png`).
     * Defaults to `<namespace>:trim/<value>`.
     */
    fun texture(texture: ResourcePath<ResourceType.PaletteTexture>) {
        this.texture = texture
    }
    
    /**
     * Uses the color palette texture at [texture] (`assets/<namespace>/textures/palettes/<path>.png`).
     * Defaults to `<namespace>:trim/<value>`.
     */
    fun texture(texture: String) {
        this.texture = ResourcePath.of(ResourceType.PaletteTexture, texture, entryKey.namespace())
    }
    
    internal fun build(): ResourcePath<ResourceType.PaletteTexture> = texture
    
}
