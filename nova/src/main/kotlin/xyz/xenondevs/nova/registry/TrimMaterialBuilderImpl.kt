package xyz.xenondevs.nova.registry

import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import net.minecraft.core.HolderGetter
import org.bukkit.inventory.meta.trim.TrimMaterial
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.layout.TrimMaterialLayoutBuilder
import xyz.xenondevs.nova.resources.builder.task.RegistryAssetTask
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.component.adventure.toNMSComponent
import xyz.xenondevs.nova.util.toIdentifier
import net.minecraft.world.item.equipment.trim.TrimMaterial as MojangTrimMaterial

internal class TrimMaterialBuilderImpl(
    override val entry: RegistryEntry.Paper<TrimMaterial>
) : RegistryElementBuilder.Vanilla<TrimMaterial, MojangTrimMaterial>, TrimMaterialBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<TrimMaterial>>>
        field = mutableProvider(emptySet())
    
    private val defaultPalette = ResourcePath(ResourceType.PaletteTexture, entry.key.namespace(), "trim/${entry.key.value()}")
    private var name: Component = Component.translatable("trim_material.${entry.key.namespace()}.${entry.key.value()}")
    private var style: Style = Style.empty()
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<TrimMaterial>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun texture(texture: TrimMaterialLayoutBuilder.() -> Unit) {
        RegistryAssetTask.queueAssetGeneration(RegistryKey.TRIM_MATERIAL.key(), entry.key) {
            TrimMaterialLayoutBuilder(entry.key, it).apply(texture).build()
        }
    }
    
    override fun name(name: Component) {
        this.name = name
    }
    
    override fun style(style: Style) {
        this.style = style
    }
    
    override fun build(lookup: HolderGetter.Provider): MojangTrimMaterial {
        val paletteId = ResourceLookups.registryAssets[RegistryKey.TRIM_MATERIAL.key() to entry.key] ?: defaultPalette
        return MojangTrimMaterial(paletteId.toIdentifier(), name.applyFallbackStyle(style).toNMSComponent())
    }
    
}
