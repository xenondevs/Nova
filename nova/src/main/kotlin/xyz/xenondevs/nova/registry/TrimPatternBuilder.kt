package xyz.xenondevs.nova.registry

import org.bukkit.inventory.meta.trim.TrimPattern
import xyz.xenondevs.nova.resources.builder.layout.TrimPatternLayoutBuilder

/**
 * A builder for [TrimPattern].
 */
@RegistryElementBuilderDsl
sealed interface TrimPatternBuilder : NameableBuilder, RegistryEntryBuilder.Paper<TrimPattern> {
    
    /**
     * Configures the humanoid and humanoid leggings textures for this trim pattern. Defaults to
     * `assets/<namespace>/textures/trims/entity/humanoid/<name>.png` and
     * `assets/<namespace>/textures/trims/entity/humanoid_leggings/<name>.png`.
     */
    fun texture(texture: TrimPatternLayoutBuilder.() -> Unit)
    
    /**
     * Sets whether the trim pattern is rendered as a decal. Defaults to `false`.
     */
    fun decal(decal: Boolean)
    
}
