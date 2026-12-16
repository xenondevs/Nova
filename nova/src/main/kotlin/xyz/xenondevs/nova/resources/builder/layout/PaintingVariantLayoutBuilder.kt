package xyz.xenondevs.nova.resources.builder.layout

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.registry.RegistryElementBuilderDsl
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder

/**
 * A layout builder for painting variant textures.
 */
@RegistryElementBuilderDsl
class PaintingVariantLayoutBuilder internal constructor(
    private val entryKey: Key,
    val resourcePackBuilder: ResourcePackBuilder
) {
    
    private var texture: ResourcePath<ResourceType.PaintingTexture> =
        ResourcePath.of(ResourceType.PaintingTexture, entryKey)
    
    /**
     * Uses the painting texture at [texture] (`assets/<namespace>/textures/painting/<path>.png`).
     * Defaults to the entry's key.
     */
    fun texture(texture: ResourcePath<ResourceType.PaintingTexture>) {
        this.texture = texture
    }
    
    /**
     * Uses the painting texture at [texture] (`assets/<namespace>/textures/painting/<path>.png`).
     * Defaults to the entry's key.
     */
    fun texture(texture: String) {
        this.texture = ResourcePath.of(ResourceType.PaintingTexture, texture, entryKey.namespace())
    }
    
    internal fun build(): ResourcePath<ResourceType.PaintingTexture> = texture
    
}
