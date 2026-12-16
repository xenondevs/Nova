package xyz.xenondevs.nova.resources.builder.layout

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.registry.RegistryElementBuilderDsl
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder

/**
 * A layout builder for armor trim pattern textures (humanoid and humanoid leggings).
 */
@RegistryElementBuilderDsl
class TrimPatternLayoutBuilder internal constructor(
    private val entryKey: Key,
    val resourcePackBuilder: ResourcePackBuilder
) {
    
    private var humanoidTexture: ResourcePath<ResourceType.HumanoidTrimTexture> =
        ResourcePath.of(ResourceType.HumanoidTrimTexture, entryKey)
    private var humanoidLeggingsTexture: ResourcePath<ResourceType.HumanoidLeggingsTrimTexture> =
        ResourcePath.of(ResourceType.HumanoidLeggingsTrimTexture, entryKey)
    
    /**
     * Uses the humanoid trim texture at [texture] (`assets/<namespace>/textures/trims/entity/humanoid/<path>.png`).
     * Defaults to the entry's key.
     */
    fun humanoidTexture(texture: ResourcePath<ResourceType.HumanoidTrimTexture>) {
        this.humanoidTexture = texture
    }
    
    /**
     * Uses the humanoid trim texture at [texture] (`assets/<namespace>/textures/trims/entity/humanoid/<path>.png`).
     * Defaults to the entry's key.
     */
    fun humanoidTexture(texture: String) {
        this.humanoidTexture = ResourcePath.of(ResourceType.HumanoidTrimTexture, texture, entryKey.namespace())
    }
    
    /**
     * Uses the humanoid leggings trim texture at [texture] (`assets/<namespace>/textures/trims/entity/humanoid_leggings/<path>.png`).
     * Defaults to the entry's key.
     */
    fun humanoidLeggingsTexture(texture: ResourcePath<ResourceType.HumanoidLeggingsTrimTexture>) {
        this.humanoidLeggingsTexture = texture
    }
    
    /**
     * Uses the humanoid leggings trim texture at [texture] (`assets/<namespace>/textures/trims/entity/humanoid_leggings/<path>.png`).
     * Defaults to the entry's key.
     */
    fun humanoidLeggingsTexture(texture: String) {
        this.humanoidLeggingsTexture = ResourcePath.of(ResourceType.HumanoidLeggingsTrimTexture, texture, entryKey.namespace())
    }
    
    internal fun build(): Pair<ResourcePath<ResourceType.HumanoidTrimTexture>, ResourcePath<ResourceType.HumanoidLeggingsTrimTexture>> =
        humanoidTexture to humanoidLeggingsTexture
    
}
