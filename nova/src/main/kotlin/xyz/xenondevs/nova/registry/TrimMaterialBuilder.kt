package xyz.xenondevs.nova.registry

import org.bukkit.inventory.meta.trim.TrimMaterial
import xyz.xenondevs.nova.resources.builder.layout.TrimMaterialLayoutBuilder

/**
 * A builder for [TrimMaterial].
 */
@RegistryElementBuilderDsl
sealed interface TrimMaterialBuilder : NameableBuilder, RegistryEntryBuilder.Paper<TrimMaterial> {
    
    /**
     * Configures the color palette texture for this trim material.
     * Defaults to `assets/<namespace>/textures/palettes/trim/<name>.png`.
     */
    fun texture(texture: TrimMaterialLayoutBuilder.() -> Unit)
    
}
