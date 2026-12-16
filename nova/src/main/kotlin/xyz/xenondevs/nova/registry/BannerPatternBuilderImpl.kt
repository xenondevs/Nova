package xyz.xenondevs.nova.registry

import io.papermc.paper.registry.RegistryKey
import net.minecraft.core.HolderGetter
import net.minecraft.world.level.block.entity.BannerPattern
import org.bukkit.block.banner.PatternType
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.resources.builder.layout.BannerPatternLayoutBuilder
import xyz.xenondevs.nova.resources.builder.task.RegistryAssetTask
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.toIdentifier

internal class BannerPatternBuilderImpl(
    override val entry: RegistryEntry.Paper<PatternType>
) : RegistryElementBuilder.Vanilla<PatternType, BannerPattern>, BannerPatternBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<PatternType>>>
        field = mutableProvider(emptySet())
    
    private var localizedName: String = "block.${entry.key.namespace()}.banner.${entry.key.value()}"
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<PatternType>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun texture(texture: BannerPatternLayoutBuilder.() -> Unit) {
        RegistryAssetTask.queueAssetGeneration(RegistryKey.BANNER_PATTERN.key(), entry.key) {
            val [bannerTexture, shieldTexture] = BannerPatternLayoutBuilder(entry.key, it).apply(texture).build()
            RegistryAssetTask.resolvePairedAsset(it, "banner_pattern", entry.key, bannerTexture, shieldTexture)
        }
    }
    
    override fun localizedName(localizedName: String) {
        this.localizedName = localizedName
    }
    
    override fun build(lookup: HolderGetter.Provider): BannerPattern {
        val assetId = ResourceLookups.registryAssets[RegistryKey.BANNER_PATTERN.key() to entry.key] ?: entry.key
        return BannerPattern(assetId.toIdentifier(), localizedName)
    }
    
}
