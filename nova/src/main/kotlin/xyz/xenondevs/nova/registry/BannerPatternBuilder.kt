package xyz.xenondevs.nova.registry

import org.bukkit.block.banner.PatternType
import xyz.xenondevs.nova.resources.builder.layout.BannerPatternLayoutBuilder

/**
 * A builder for [PatternType] (banner patterns).
 */
@RegistryElementBuilderDsl
sealed interface BannerPatternBuilder : RegistryEntryBuilder.Paper<PatternType> {
    
    /**
     * Configures the banner and shield textures for this banner pattern. Defaults to
     * `assets/<namespace>/textures/entity/banner/<name>.png` and
     * `assets/<namespace>/textures/entity/shield/<name>.png`.
     */
    fun texture(texture: BannerPatternLayoutBuilder.() -> Unit)
    
    /**
     * Sets the localization key prefix for this banner pattern.
     * Minecraft appends `.<color>` to this key when rendering banner tooltips (e.g. `block.<namespace>.banner.<value>.red`).
     * Defaults to `block.<namespace>.banner.<value>`.
     */
    fun localizedName(localizedName: String)
    
}
