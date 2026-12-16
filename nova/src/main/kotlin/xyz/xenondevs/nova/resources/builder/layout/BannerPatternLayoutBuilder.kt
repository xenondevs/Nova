package xyz.xenondevs.nova.resources.builder.layout

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.registry.RegistryElementBuilderDsl
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder

/**
 * A layout builder for banner pattern textures (banner and shield).
 */
@RegistryElementBuilderDsl
class BannerPatternLayoutBuilder internal constructor(
    private val entryKey: Key,
    val resourcePackBuilder: ResourcePackBuilder
) {
    
    private var bannerTexture: ResourcePath<ResourceType.BannerPatternTexture> =
        ResourcePath.of(ResourceType.BannerPatternTexture, entryKey)
    private var shieldTexture: ResourcePath<ResourceType.ShieldPatternTexture> =
        ResourcePath.of(ResourceType.ShieldPatternTexture, entryKey)
    
    /**
     * Uses the banner pattern texture at [texture] (`assets/<namespace>/textures/entity/banner/<path>.png`).
     * Defaults to the entry's key.
     */
    fun bannerTexture(texture: ResourcePath<ResourceType.BannerPatternTexture>) {
        this.bannerTexture = texture
    }
    
    /**
     * Uses the banner pattern texture at [texture] (`assets/<namespace>/textures/entity/banner/<path>.png`).
     * Defaults to the entry's key.
     */
    fun bannerTexture(texture: String) {
        this.bannerTexture = ResourcePath.of(ResourceType.BannerPatternTexture, texture, entryKey.namespace())
    }
    
    /**
     * Uses the shield pattern texture at [texture] (`assets/<namespace>/textures/entity/shield/<path>.png`).
     * Defaults to the entry's key.
     */
    fun shieldTexture(texture: ResourcePath<ResourceType.ShieldPatternTexture>) {
        this.shieldTexture = texture
    }
    
    /**
     * Uses the shield pattern texture at [texture] (`assets/<namespace>/textures/entity/shield/<path>.png`).
     * Defaults to the entry's key.
     */
    fun shieldTexture(texture: String) {
        this.shieldTexture = ResourcePath.of(ResourceType.ShieldPatternTexture, texture, entryKey.namespace())
    }
    
    internal fun build(): Pair<ResourcePath<ResourceType.BannerPatternTexture>, ResourcePath<ResourceType.ShieldPatternTexture>> =
        bannerTexture to shieldTexture
    
}
