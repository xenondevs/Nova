package xyz.xenondevs.nova.registry

import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.text.Component
import net.minecraft.core.HolderGetter
import net.minecraft.world.entity.decoration.painting.PaintingVariant
import org.bukkit.Art
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.resources.builder.layout.PaintingVariantLayoutBuilder
import xyz.xenondevs.nova.resources.builder.task.RegistryAssetTask
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.component.adventure.toNMSComponent
import xyz.xenondevs.nova.util.toIdentifier
import java.util.*

internal class PaintingVariantBuilderImpl(
    override val entry: RegistryEntry.Paper<Art>
) : RegistryElementBuilder.Vanilla<Art, PaintingVariant>, PaintingVariantBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<Art>>>
        field = mutableProvider(emptySet())
    
    private var width: Int = 1
    private var height: Int = 1
    private var title: Component? = null
    private var author: Component? = null
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<Art>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun width(width: Int) {
        require(width in 1..16) { "Painting width must be between 1 and 16, was $width" }
        this.width = width
    }
    
    override fun height(height: Int) {
        require(height in 1..16) { "Painting height must be between 1 and 16, was $height" }
        this.height = height
    }
    
    override fun texture(texture: PaintingVariantLayoutBuilder.() -> Unit) {
        RegistryAssetTask.queueAssetGeneration(RegistryKey.PAINTING_VARIANT.key(), entry.key) {
            PaintingVariantLayoutBuilder(entry.key, it).apply(texture).build()
        }
    }
    
    override fun title(title: Component) {
        this.title = title
    }
    
    override fun author(author: Component) {
        this.author = author
    }
    
    override fun build(lookup: HolderGetter.Provider): PaintingVariant {
        val assetId = ResourceLookups.registryAssets[RegistryKey.PAINTING_VARIANT.key() to entry.key] ?: entry.key
        return PaintingVariant(
            width,
            height,
            assetId.toIdentifier(),
            Optional.ofNullable(title?.toNMSComponent()),
            Optional.ofNullable(author?.toNMSComponent())
        )
    }
    
}
