package xyz.xenondevs.nova.resources.builder.task

import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.layout.entity.EntityVariantLayout
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists

/**
 * Generates and resolves texture assets for data-driven registries.
 */
class RegistryAssetTask(private val builder: ResourcePackBuilder) : PackTask {
    
    override val stage = BuildStage.PRE_WORLD
    
    companion object {
        
        private val entityVariantGenerators = HashMap<Pair<Key, Key>, (ResourcePackBuilder) -> EntityVariantLayout>()
        private val assetGenerators = HashMap<Pair<Key, Key>, (ResourcePackBuilder) -> Key>()
        
        internal fun queueEntityVariant(registry: Key, entry: Key, makeLayout: (ResourcePackBuilder) -> EntityVariantLayout) {
            entityVariantGenerators[registry to entry] = makeLayout
        }
        
        internal fun queueAssetGeneration(registry: Key, entry: Key, generate: (ResourcePackBuilder) -> Key) {
            assetGenerators[registry to entry] = generate
        }
        
        internal fun <A : ResourceType.PngFile, B : ResourceType.PngFile> resolvePairedAsset(
            builder: ResourcePackBuilder,
            category: String,
            entryKey: Key,
            first: ResourcePath<A>,
            second: ResourcePath<B>
        ): Key {
            if (first.namespace == second.namespace && first.path == second.path)
                return first
            
            val sharedKey = Key.key("nova", "generated/$category/${entryKey.namespace()}/${entryKey.value()}")
            copyTexture(builder, first, ResourcePath.of(first.type, sharedKey))
            copyTexture(builder, second, ResourcePath.of(second.type, sharedKey))
            return sharedKey
        }
        
        private fun <T : ResourceType.PngFile> copyTexture(
            builder: ResourcePackBuilder,
            source: ResourcePath<T>,
            destination: ResourcePath<T>
        ) {
            val sourceFile = builder.findOrThrow(source)
            val destFile = builder.resolve(destination)
            destFile.parent.createDirectories()
            sourceFile.copyTo(destFile, overwrite = true)
            
            if (source.type is ResourceType.HasMcMeta) {
                @Suppress("UNCHECKED_CAST")
                val metaSource = source as ResourcePath<ResourceType.HasMcMeta>
                
                @Suppress("UNCHECKED_CAST")
                val metaDest = destination as ResourcePath<ResourceType.HasMcMeta>
                val sourceMetaFile = builder.resolveMeta(metaSource).takeIf { it.exists() }
                    ?: builder.resolveVanillaMeta(metaSource).takeIf { it.exists() }
                if (sourceMetaFile != null) {
                    val destMetaFile = builder.resolveMeta(metaDest)
                    sourceMetaFile.copyTo(destMetaFile, overwrite = true)
                }
            }
        }
        
    }
    
    override suspend fun run() {
        ResourceLookups.entityVariantAssetsLookup.set(
            entityVariantGenerators.mapValues { [_, makeLayout] -> makeLayout(builder) }
        )
        ResourceLookups.registryAssetsLookup.set(
            assetGenerators.mapValues { [_, generate] -> generate(builder) }
        )
    }
    
}
