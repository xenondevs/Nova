package xyz.xenondevs.nova.registry

import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import net.minecraft.core.HolderGetter
import org.bukkit.inventory.meta.trim.TrimPattern
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.resources.builder.layout.TrimPatternLayoutBuilder
import xyz.xenondevs.nova.resources.builder.task.RegistryAssetTask
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.component.adventure.toNMSComponent
import xyz.xenondevs.nova.util.toIdentifier
import net.minecraft.world.item.equipment.trim.TrimPattern as MojangTrimPattern

internal class TrimPatternBuilderImpl(
    override val entry: RegistryEntry.Paper<TrimPattern>
) : RegistryElementBuilder.Vanilla<TrimPattern, MojangTrimPattern>, TrimPatternBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<TrimPattern>>>
        field = mutableProvider(emptySet())
    
    private var name: Component = Component.translatable("trim_pattern.${entry.key.namespace()}.${entry.key.value()}")
    private var style: Style = Style.empty()
    private var decal: Boolean = false
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<TrimPattern>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun texture(texture: TrimPatternLayoutBuilder.() -> Unit) {
        RegistryAssetTask.queueAssetGeneration(RegistryKey.TRIM_PATTERN.key(), entry.key) {
            val [humanoidTexture, humanoidLeggingsTexture] = TrimPatternLayoutBuilder(entry.key, it).apply(texture).build()
            RegistryAssetTask.resolvePairedAsset(it, "trim_pattern", entry.key, humanoidTexture, humanoidLeggingsTexture)
        }
    }
    
    override fun name(name: Component) {
        this.name = name
    }
    
    override fun style(style: Style) {
        this.style = style
    }
    
    override fun decal(decal: Boolean) {
        this.decal = decal
    }
    
    override fun build(lookup: HolderGetter.Provider): MojangTrimPattern {
        val assetId = ResourceLookups.registryAssets[RegistryKey.TRIM_PATTERN.key() to entry.key] ?: entry.key
        return MojangTrimPattern(assetId.toIdentifier(), name.applyFallbackStyle(style).toNMSComponent(), decal)
    }
    
}
