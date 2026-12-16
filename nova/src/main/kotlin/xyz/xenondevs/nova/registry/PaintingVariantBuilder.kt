package xyz.xenondevs.nova.registry

import net.kyori.adventure.text.Component
import org.bukkit.Art
import xyz.xenondevs.nova.resources.builder.layout.PaintingVariantLayoutBuilder

/**
 * A builder for [Art] (painting variants).
 */
@RegistryElementBuilderDsl
sealed interface PaintingVariantBuilder : RegistryEntryBuilder.Paper<Art> {
    
    /**
     * Sets the width of the painting in blocks (1..16).
     */
    fun width(width: Int)
    
    /**
     * Sets the height of the painting in blocks (1..16).
     */
    fun height(height: Int)
    
    /**
     * Sets the [width] and [height] of the painting in blocks (1..16).
     */
    fun size(width: Int, height: Int) {
        width(width)
        height(height)
    }
    
    /**
     * Configures the painting texture.
     * Defaults to `assets/<namespace>/textures/painting/<name>.png`.
     */
    fun texture(texture: PaintingVariantLayoutBuilder.() -> Unit)
    
    /**
     * Sets the title of the painting.
     */
    fun title(title: Component)
    
    /**
     * Sets the title of the painting using a translation key.
     */
    fun localizedTitle(translationKey: String) {
        title(Component.translatable(translationKey))
    }
    
    /**
     * Sets the author of the painting.
     */
    fun author(author: Component)
    
    /**
     * Sets the author of the painting using a translation key.
     */
    fun localizedAuthor(translationKey: String) {
        author(Component.translatable(translationKey))
    }
    
}
