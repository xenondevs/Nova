package xyz.xenondevs.nova.resources.builder.layout

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.registry.RegistryElementBuilderDsl
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder

/**
 * A layout builder for decorated pot pattern textures.
 */
@RegistryElementBuilderDsl
class DecoratedPotPatternLayoutBuilder internal constructor(
    private val entryKey: Key,
    val resourcePackBuilder: ResourcePackBuilder
) {
    
    private var texture: ResourcePath<ResourceType.DecoratedPotTexture> =
        ResourcePath.of(ResourceType.DecoratedPotTexture, entryKey)
    
    /**
     * Uses the decorated pot pattern texture at [texture] (`assets/<namespace>/textures/entity/decorated_pot/<path>.png`).
     * Defaults to the entry's key.
     */
    fun texture(texture: ResourcePath<ResourceType.DecoratedPotTexture>) {
        this.texture = texture
    }
    
    /**
     * Uses the decorated pot pattern texture at [texture] (`assets/<namespace>/textures/entity/decorated_pot/<path>.png`).
     * Defaults to the entry's key.
     */
    fun texture(texture: String) {
        this.texture = ResourcePath.of(ResourceType.DecoratedPotTexture, texture, entryKey.namespace())
    }
    
    internal fun build(): ResourcePath<ResourceType.DecoratedPotTexture> = texture
    
}
