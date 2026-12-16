package xyz.xenondevs.nova.registry

import io.papermc.paper.block.pot.PotPatternType
import xyz.xenondevs.nova.resources.builder.layout.DecoratedPotPatternLayoutBuilder

/**
 * A builder for [PotPatternType] (decorated pot patterns).
 */
@RegistryElementBuilderDsl
sealed interface DecoratedPotPatternBuilder : RegistryEntryBuilder.Paper<PotPatternType> {
    
    /**
     * Configures the decorated pot pattern texture.
     * Defaults to `assets/<namespace>/textures/entity/decorated_pot/<name>.png`.
     */
    fun texture(texture: DecoratedPotPatternLayoutBuilder.() -> Unit)
    
}
