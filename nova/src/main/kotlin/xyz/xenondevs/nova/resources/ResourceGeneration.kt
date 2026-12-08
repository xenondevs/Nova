package xyz.xenondevs.nova.resources

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.NOVA_VERSION
import xyz.xenondevs.nova.addon.AddonBootstrapper
import xyz.xenondevs.nova.addon.version
import xyz.xenondevs.nova.config.MAIN_CONFIG
import xyz.xenondevs.nova.config.PermanentStorage
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.integration.HooksLoader
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.resources.upload.AutoUploadManager
import xyz.xenondevs.nova.ui.overlay.guitexture.DefaultGuiTextures
import xyz.xenondevs.nova.util.data.update
import xyz.xenondevs.nova.world.block.DefaultBlocks
import xyz.xenondevs.nova.world.item.DefaultBlockOverlays
import xyz.xenondevs.nova.world.item.DefaultGuiItems
import xyz.xenondevs.nova.world.item.DefaultItems
import java.security.MessageDigest
import java.util.*

/**
 * Handles resource pack generation on startup.
 * Decides whether the resource pack needs to be regenerated and splits the generation into two parts: PreWorld and PostWorld (async)
 */
internal object ResourceGeneration {
    
    private const val FORCE_REBUILD_FLAG = "NovaForceRegenerateResourcePack"
    private const val PACK_SCHEMA_VERSION = 3
    const val RESOURCES_HASH = "resources_hash"
    
    private lateinit var resourcesHash: String
    private val activeBuilders = ArrayList<ResourcePackBuilder>()
    
    object PreWorld {
        
        @InternalInit(
            stage = BOOTSTRAP,
            dispatcher = ASYNC,
            runAfter = [
                DefaultItems::class,
                DefaultGuiItems::class,
                DefaultBlocks::class,
                DefaultBlockOverlays::class,
                DefaultGuiTextures::class,
            ]
        )
        private suspend fun preWorld() {
            resourcesHash = calculateResourcesHash()
            val needsHostWaila = (!xyz.xenondevs.nova.world.block.host.BlockRegistry.isEmpty() || !xyz.xenondevs.nova.world.fluid.Fluids.isEmpty()) &&
                !xyz.xenondevs.nova.resources.builder.task.WailaIcons.hasFile()
            if (System.getProperty(FORCE_REBUILD_FLAG) != null
                || PermanentStorage.retrieve<String>(RESOURCES_HASH) != resourcesHash
                || !ResourceLookups.hasAll()
                || needsHostWaila
            ) {
                // Build resource pack
                LOGGER.info("Building resource pack(s)")
                coroutineScope {
                    for ([_, config] in ResourcePackBuilder.configurations) {
                        val builder = config.create()
                        activeBuilders += builder
                        launch { builder.buildPackPreWorld() }
                    }
                }
                LOGGER.info("Pre-world resource pack building done")
            }
        }
        
    }
    
    object PostWorld {
        
        @InternalInit(
            stage = POST_WORLD,
            dispatcher = ASYNC,
            runAfter = [HooksLoader::class]
        )
        private suspend fun postWorld() {
            if (activeBuilders.isNotEmpty()) {
                LOGGER.info("Continuing to build resource pack(s)")
                coroutineScope {
                    for (builder in activeBuilders) {
                        launch {
                            val bin = builder.buildPackPostWorld()
                            AutoUploadManager.uploadPack(builder.id, bin)
                            AutoCopier.copyToDestinations(builder.id, bin)
                            builder.postBuildHooks.forEach { it() }
                        }
                    }
                }
                
                activeBuilders.clear()
                PermanentStorage.store(RESOURCES_HASH, resourcesHash)
            } else {
                // load here at the latest to ensure initialization failure on broken lookups
                ResourceLookups.loadAll()
            }
        }
        
    }
    
    /**
     * Invalidates the stored resources hash, forcing a pack-rebuild on the next server start.
     */
    fun invalidateResourcesHash() {
        PermanentStorage.remove(RESOURCES_HASH)
    }
    
    /**
     * Calculates a hash based on the version and name of Nova and all addons
     * and the resource_pack config section.
     */
    private fun calculateResourcesHash(): String {
        val digest = MessageDigest.getInstance("MD5")
        digest.update("schema:$PACK_SCHEMA_VERSION".toByteArray())
        
        // Nova version & jar metadata
        digest.update(NOVA_VERSION.toString().toByteArray())
        hashFileMetadata(digest, xyz.xenondevs.nova.NOVA_JAR)
        
        // Addon versions & jar metadata
        for (addon in AddonBootstrapper.addons) {
            digest.update(addon.namespace().toByteArray())
            digest.update(addon.version.toByteArray())
            hashFileMetadata(digest, addon.file)
        }
        
        // resource_pack config section
        digest.update(MAIN_CONFIG.get().jsonObject["resource_pack"].hashCode())
        
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun hashFileMetadata(digest: MessageDigest, path: java.nio.file.Path) {
        runCatching {
            if (java.nio.file.Files.isRegularFile(path)) {
                digest.update(java.nio.file.Files.size(path).toString().toByteArray())
                digest.update(java.nio.file.Files.getLastModifiedTime(path).toMillis().toString().toByteArray())
            }
        }
    }
    
}