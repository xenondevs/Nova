package xyz.xenondevs.nova.registry

import io.papermc.paper.block.pot.PotPatternType
import io.papermc.paper.registry.RegistryKey
import net.minecraft.core.HolderGetter
import net.minecraft.world.level.block.entity.DecoratedPotPattern
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.resources.builder.layout.DecoratedPotPatternLayoutBuilder
import xyz.xenondevs.nova.resources.builder.task.RegistryAssetTask
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.toIdentifier

internal class DecoratedPotPatternBuilderImpl(
    override val entry: RegistryEntry.Paper<PotPatternType>
) : RegistryElementBuilder.Vanilla<PotPatternType, DecoratedPotPattern>, DecoratedPotPatternBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<PotPatternType>>>
        field = mutableProvider(emptySet())
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<PotPatternType>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun texture(texture: DecoratedPotPatternLayoutBuilder.() -> Unit) {
        RegistryAssetTask.queueAssetGeneration(RegistryKey.DECORATED_POT_PATTERN.key(), entry.key) {
            DecoratedPotPatternLayoutBuilder(entry.key, it).apply(texture).build()
        }
    }
    
    override fun build(lookup: HolderGetter.Provider): DecoratedPotPattern {
        val assetId = ResourceLookups.registryAssets[RegistryKey.DECORATED_POT_PATTERN.key() to entry.key] ?: entry.key
        return DecoratedPotPattern(assetId.toIdentifier())
    }
    
}
