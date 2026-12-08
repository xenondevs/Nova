package xyz.xenondevs.nova.resources.builder

import com.google.common.jimfs.Configuration
import com.google.common.jimfs.Jimfs
import io.papermc.paper.ServerBuildInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.key.Key
import net.minecraft.SharedConstants
import net.minecraft.server.packs.PackType
import org.slf4j.Logger
import xyz.xenondevs.commons.reflection.simpleNestedName
import xyz.xenondevs.downloader.ExtractionMode
import xyz.xenondevs.downloader.MinecraftAssetsDownloader
import xyz.xenondevs.nova.DATA_FOLDER
import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.NOVA_JAR
import xyz.xenondevs.nova.addon.AddonBootstrapper
import xyz.xenondevs.nova.config.MAIN_CONFIG
import xyz.xenondevs.nova.config.PermanentStorage
import xyz.xenondevs.nova.config.entry
import xyz.xenondevs.nova.resources.AutoCopier
import xyz.xenondevs.nova.resources.ResourcePackManager
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourceFilter.Type
import xyz.xenondevs.nova.resources.builder.task.AtlasTask
import xyz.xenondevs.nova.resources.builder.task.BlockModelTask
import xyz.xenondevs.nova.resources.builder.task.BlockStateContent
import xyz.xenondevs.nova.resources.builder.task.BossBarOverlayTask
import xyz.xenondevs.nova.resources.builder.task.BuildStage
import xyz.xenondevs.nova.resources.builder.task.CharSizeCalculator
import xyz.xenondevs.nova.resources.builder.task.EntityVariantTask
import xyz.xenondevs.nova.resources.builder.task.EquipmentTask
import xyz.xenondevs.nova.resources.builder.task.ExtractTask
import xyz.xenondevs.nova.resources.builder.task.FontContent
import xyz.xenondevs.nova.resources.builder.task.GuiTextureTask
import xyz.xenondevs.nova.resources.builder.task.ItemModelContent
import xyz.xenondevs.nova.resources.builder.task.LanguageContent
import xyz.xenondevs.nova.resources.builder.task.ModelContent
import xyz.xenondevs.nova.resources.builder.task.MoveCharactersTask
import xyz.xenondevs.nova.resources.builder.task.MovedFontContent
import xyz.xenondevs.nova.resources.builder.task.NoHandAnimationTask
import xyz.xenondevs.nova.resources.builder.task.PackBuildData
import xyz.xenondevs.nova.resources.builder.task.PackMcMetaTask
import xyz.xenondevs.nova.resources.builder.task.PackTask
import xyz.xenondevs.nova.resources.builder.task.SoundOverridesContent
import xyz.xenondevs.nova.resources.builder.task.TextureContent
import xyz.xenondevs.nova.resources.builder.task.TextureIconContent
import xyz.xenondevs.nova.resources.builder.task.TooltipStyleTask
import xyz.xenondevs.nova.resources.builder.task.CartPackTask
import xyz.xenondevs.nova.resources.builder.task.VanillaBlockModelOverrideTask
import xyz.xenondevs.nova.resources.builder.task.VesselPackTask
import xyz.xenondevs.nova.resources.builder.task.WailaOverlayTextureTask
import xyz.xenondevs.nova.resources.builder.task.WailaTask
import xyz.xenondevs.nova.resources.builder.task.basepack.BasePacks
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.resources.upload.AutoUploadManager
import xyz.xenondevs.nova.util.data.readJson
import xyz.xenondevs.nova.util.data.writeImage
import xyz.xenondevs.nova.util.data.writeJson
import java.awt.image.BufferedImage
import java.nio.file.FileSystem
import java.nio.file.FileSystems
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.time.Duration
import kotlin.time.DurationUnit.SECONDS
import kotlin.time.measureTime

private val EXTRACTION_MODE by MAIN_CONFIG.entry<String>("resource_pack", "generation", "minecraft_assets_source").map {
    when (it.lowercase()) {
        "github" -> ExtractionMode.GITHUB
        "mojang" -> ExtractionMode.MOJANG_ALL
        else -> throw IllegalArgumentException("Invalid minecraft_assets_source (must be \"github\" or \"mojang\")")
    }
}

private val SKIP_PACK_TASKS: Set<String> by MAIN_CONFIG.entry<HashSet<String>>("debug", "skip_pack_tasks")
private val ASSET_PACK_OVERRIDES: Map<String, Path> by MAIN_CONFIG.entry<Map<String, String>>("debug", "asset_pack_overrides")
    .map { it.mapValues { [_, path] -> Path.of(path) } }

/**
 * Builds a resource pack based on a [ResourcePackConfiguration].
 * A [ResourcePackBuilder] is responsible for a single resource pack build session.
 */
class ResourcePackBuilder internal constructor(
    /**
     * The id of the resource pack.
     */
    val id: Key,
    /**
     * The logger for this resource pack build session.
     */
    val logger: Logger,
) {

    companion object {

        /**
         * The major resource pack format version of the current Minecraft version.
         */
        val PACK_MAJOR_VERSION: Int = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES).major

        /**
         * The minor resource pack format version of the current Minecraft version.
         */
        val PACK_MINOR_VERSION: Int = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES).minor


        /**
         * The id of the core resource pack (``nova:core``).
         */
        val CORE_PACK_ID: Key = Key.key("nova", "core")

        internal val MCASSETS_ZIP: Path = DATA_FOLDER.resolve("resource_pack/.mcassets.zip")
        private val MCASSETS_DOWNLOAD_MUTEX = Mutex()

        /**
         * The registered [ResourcePackConfigurations][ResourcePackConfiguration] by their [id][Key].
         */
        val configurations: Map<Key, ResourcePackConfiguration>
            field: MutableMap<Key, ResourcePackConfiguration> = ConcurrentHashMap()

        init {
            register(CORE_PACK_ID) {
                registerBuildData(::BasePacks)
                registerTask(BasePacks::Include)

                registerBuildData(::BlockStateContent)
                registerTask(BlockStateContent::PreLoadAll)
                registerTask(BlockStateContent::Write)

                registerBuildData(::FontContent)
                registerTask(FontContent::LoadAll)
                registerTask(FontContent::Write)

                registerBuildData(::MovedFontContent)
                registerTask(MovedFontContent::Write)

                registerBuildData(::TextureIconContent)
                registerTask(TextureIconContent::Write)

                registerBuildData(::ItemModelContent)
                registerTask(ItemModelContent::GenerateItemDefinitions)
                registerTask(ItemModelContent::Write)

                registerBuildData(::ModelContent)
                registerTask(ModelContent::LoadCustom)
                registerTask(ModelContent::Write)

                registerBuildData(::LanguageContent)
                registerTask(LanguageContent::LoadAll)
                registerTask(LanguageContent::Write)

                registerBuildData(::SoundOverridesContent)
                registerTask(SoundOverridesContent::Write)

                registerTask(::AtlasTask)
                registerTask(::BossBarOverlayTask)
                registerTask(::GuiTextureTask)
                registerTask(::MoveCharactersTask)
                registerTask(::WailaOverlayTextureTask)
                registerTask(::WailaTask)
                registerTask(::BlockModelTask)
                registerTask(::VanillaBlockModelOverrideTask)
                registerTask<ModelContent> { builder -> VesselPackTask(builder) }
                registerTask<ModelContent> { builder -> CartPackTask(builder) }
                registerTask<ModelContent> { builder -> xyz.xenondevs.nova.resources.builder.task.EnginePackTask(builder) }
                registerTask { builder: ResourcePackBuilder -> xyz.xenondevs.nova.resources.builder.task.WailaIconTask(builder) }
                registerTask<ModelContent> { builder -> xyz.xenondevs.nova.resources.builder.task.FluidIconTask(builder) }
                registerTask<ModelContent> { builder -> xyz.xenondevs.nova.resources.builder.task.ModelFaceCulling.Task(this, builder) }
                registerTask(::EntityVariantTask)
                registerTask(::EquipmentTask)
                registerTask(::ExtractTask)
                registerBuildData(::TextureContent)
                registerTask(::TooltipStyleTask)
                registerTask(::CharSizeCalculator)
                registerTask(::PackMcMetaTask)
                registerTask(::NoHandAnimationTask)

                registerResourceFilters(MAIN_CONFIG.entry<List<ResourceFilter>>("resource_pack", "generation", "resource_filters"))
                registerResourceFilters(MAIN_CONFIG.entry<Boolean>("overlay", "bossbar", "enabled").map { enabled ->
                    if (!enabled) {
                        listOf(
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, "minecraft/textures/gui/sprites/boss_bar/*"),
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, "nova/font/bossbar*"),
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, "nova/textures/font/bars/*")
                        )
                    } else emptyList()
                })
                registerResourceFilters(MAIN_CONFIG.entry<Boolean>("waila", "enabled").map { enabled ->
                    if (!enabled) {
                        listOf(
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, Regex("^[a-z0-9._-]+/textures/waila/.*$")),
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, "nova/font/waila*"),
                            ResourceFilter(ResourceFilter.Stage.ASSET_PACK, Type.BLACKLIST, "nova/textures/font/waila/*")
                        )
                    } else emptyList()
                })

                registerPostBuildHook { ResourceLookups.storeAll() }
            }
        }

        /**
         * Registers a new [ResourcePackConfiguration] with [id] and [configures][configure] it.
         * @throws IllegalArgumentException If [id] is already in use.
         */
        fun register(id: Key, configure: ResourcePackConfiguration.() -> Unit) {
            require(id !in configurations) { "Id ${id.asString()} is already in use" }
            configurations[id] = ResourcePackConfiguration(id).apply(configure)
        }

        /**
         * [Configures][configure] the existing [ResourcePackConfiguration] under [id].
         * @throws IllegalArgumentException If there is no [ResourcePackConfiguration] registered for [id].
         */
        fun configure(id: Key, configure: ResourcePackConfiguration.() -> Unit) {
            val configuration = configurations[id]
            requireNotNull(configuration) { "No ResourcePackBuilderFactory registered for id ${id.asString()}" }
            configuration.configure()
        }

        /**
         * Creates a new [ResourcePackBuilder] using the configuration under [id].
         * @throws IllegalArgumentException If there is no [ResourcePackConfiguration] registered for [id].
         */
        internal fun createBuilder(id: Key, extraListener: Audience? = null): ResourcePackBuilder {
            val configuration = configurations[id]
            requireNotNull(configuration) { "No ResourcePackBuilderFactory registered for id ${id.asString()}" }
            return configuration.create(extraListener)
        }

        /**
         * Builds and uploads the resource pack with the specified [id].
         *
         * If [sendToPlayers] is `true`, the pack will also be sent to all online players that have the pack enabled.
         *
         * If [extraListener] is not `null`, the log output of the build session will be forwarded to it.
         *
         * @throws IllegalArgumentException If there is no [ResourcePackConfiguration] registered for [id].
         */
        suspend fun build(id: Key, sendToPlayers: Boolean = true, extraListener: Audience? = null) {
            val builder = createBuilder(id, extraListener)
            val bin = builder.build()
            AutoUploadManager.uploadPack(id, bin)
            AutoCopier.copyToDestinations(id, bin)

            if (sendToPlayers)
                ResourcePackManager.handlePackUpdated(id)

            builder.postBuildHooks.forEach { it() }
        }

        private suspend fun downloadMcAssets(): Unit = MCASSETS_DOWNLOAD_MUTEX.withLock {
            val mcVersion = ServerBuildInfo.buildInfo().minecraftVersionId()
            if (!MCASSETS_ZIP.exists() || PermanentStorage.retrieve<String>("minecraft_assets_version") != mcVersion) {
                val downloader = MinecraftAssetsDownloader(
                    version = mcVersion,
                    outputFile = MCASSETS_ZIP,
                    mode = EXTRACTION_MODE,
                    logger = LOGGER
                )
                try {
                    downloader.downloadAssets()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    throw IllegalStateException(buildString {
                        append("Failed to download minecraft assets. Check your firewall settings.")
                        if (EXTRACTION_MODE == ExtractionMode.GITHUB)
                            append(" If your server can't access github.com in general, you can change \"minecraft_assets_source\" in the config to \"mojang\".")
                    }, ex)
                }
                PermanentStorage.store("minecraft_assets_version", mcVersion)

                // cleanup legacy folder
                DATA_FOLDER.resolve("resource_pack/.mcassets").toFile().deleteRecursively()
            }
        }

    }

    private lateinit var fs: FileSystem
    private val buildDir: Path
        get() = fs.rootDirectories.first()

    private lateinit var vanillaFs: FileSystem
    private val vanillaDir: Path
        get() = vanillaFs.rootDirectories.first()

    @PublishedApi
    internal lateinit var data: List<PackBuildData>
    internal lateinit var tasks: Map<BuildStage, List<PackTask>>
    internal lateinit var zipper: PackZipper
    internal lateinit var postProcessors: List<PackPostProcessor>
    internal lateinit var resourceFilters: Map<ResourceFilter.Stage, List<ResourceFilter>>
    internal lateinit var postBuildHooks: List<() -> Unit>

    private val taskTimes = HashMap<PackTask, Duration>()
    private var totalTime: Duration = Duration.ZERO

    /**
     * The [AssetPacks][AssetPack] of all addons.
     */
    lateinit var assetPacks: List<AssetPack> private set

    internal suspend fun build(): ByteArray {
        logger.info("Building resource pack ${id.asString()}")
        buildPackPreWorld()
        return buildPackPostWorld()
    }

    internal suspend fun buildPackPreWorld() {
        fs = Jimfs.newFileSystem(Configuration.unix())
        try {
            totalTime += measureTime {
                downloadMcAssets()
                vanillaFs = FileSystems.newFileSystem(MCASSETS_ZIP, mapOf("accessMode" to "readOnly"))
                logTaskOrder()
                assetPacks = loadAssetPacks()
                logger.info("Asset packs (${assetPacks.size}): ${assetPacks.joinToString(transform = AssetPack::namespace)}")
                tasks[BuildStage.PRE_WORLD]?.forEach { runTaskTimed(it) }
            }
        } catch (t: Throwable) {
            fs.close()
            if (::vanillaFs.isInitialized)
                vanillaFs.close()
            throw t
        }
    }

    internal suspend fun buildPackPostWorld(): ByteArray {
        check(fs.isOpen) { "FileSystem is closed" }
        fs.use {
            vanillaFs.use {
                var bin: ByteArray
                totalTime += measureTime {
                    tasks[BuildStage.POST_WORLD]?.forEach { runTaskTimed(it) }
                    logger.info("Packing zip...")
                    bin = zipper.createZip()
                    if (postProcessors.isNotEmpty()) {
                        logger.info("Running ${postProcessors.size} post-processor(s)...")
                        bin = postProcessors.fold(bin) { b, p -> p.process(b) }
                    }
                }
                logTaskTimes()
                return bin
            }
        }
    }

    @Suppress("RemoveExplicitTypeArguments")
    private fun loadAssetPacks(): List<AssetPack> {
        return buildList<Triple<String, Path, String>> {
            this += AddonBootstrapper.addons.map { addon -> Triple(addon.namespace(), addon.file, "assets/") }
            this += Triple("nova", NOVA_JAR, "assets/nova/")
        }.map { [namespace, file, assetsPath] ->
            val override = ASSET_PACK_OVERRIDES[namespace]
            if (override != null) {
                AssetPack(namespace, override)
            } else {
                val zip = FileSystems.newFileSystem(file)
                AssetPack(namespace, zip.getPath(assetsPath))
            }
        }
    }

    private fun logTaskOrder() {
        logger.info("Tasks (${tasks.values.sumOf(List<*>::size)}):")
        for ([stage, tasks] in tasks) {
            logger.info("  $stage (${tasks.size}):")
            for (task in tasks) {
                val skipped = task.toString() in SKIP_PACK_TASKS
                logger.info("    ${task::class.simpleNestedName}" + if (skipped) " (skipped)" else "")
            }
        }
    }

    private suspend fun runTaskTimed(task: PackTask) {
        taskTimes[task] = measureTime { task.run() }
    }

    private fun logTaskTimes() {
        logger.info("Resource pack built in ${totalTime.toString(SECONDS, 1)}:")
        taskTimes.entries.asSequence()
            .sortedByDescending { it.value }
            .take(5)
            .forEach { [task, time] -> logger.info("  ${task::class.simpleNestedName}: ${time.toString(SECONDS, 1)}") }
    }

    /**
     * Gets the resource filters for the specified [ResourceFilter.Stage].
     */
    fun getResourceFilters(stage: ResourceFilter.Stage): List<ResourceFilter> =
        resourceFilters[stage] ?: emptyList()

    /**
     * Retrieves the instantiated [PackBuildData] of the specified type.
     *
     * @throws IllegalArgumentException If no holder of the specified type is registered or hasn't been instantiated yet.
     */
    inline fun <reified T : PackBuildData> getBuildData(): T {
        val holder = data.firstOrNull { it is T }
            ?: throw IllegalArgumentException("No holder of type ${T::class.simpleName} is present")
        return holder as T
    }

    /**
     * Creates a [Lazy] that retrieves an instantiated [PackBuildData] of the specified type.
     */
    inline fun <reified T : PackBuildData> getBuildDataLazily(): Lazy<T> = lazy { getBuildData<T>() }

    /**
     * Searches for a file under [path] in both the resource pack and vanilla minecraft assets,
     * returning the [Path] if it exists or `null` if it doesn't.
     */
    fun findOrNull(path: ResourcePath<*>): Path? =
        resolve(path).takeIf(Path::exists) ?: resolveVanilla(path).takeIf(Path::exists)

    /**
     * Searches for a file under [path] in both the resource pack and vanilla minecraft assets,
     * returning the [Path] if it exists or throwing an [IllegalArgumentException] if it doesn't.
     */
    fun findOrThrow(path: ResourcePath<*>): Path =
        findOrNull(path) ?: throw IllegalArgumentException("Resource not found: ${path.filePath}")

    /**
     * Resolves the file under [path] in the vanilla minecraft assets.
     */
    fun resolveVanilla(path: ResourcePath<*>): Path =
        vanillaDir.resolve(path.filePath)

    /**
     * Resolves the corresponding `.mcmeta` file for the specified [path] in the vanilla minecraft assets.
     */
    fun resolveVanillaMeta(path: ResourcePath<ResourceType.HasMcMeta>): Path =
        vanillaDir.resolve("${path.filePath}.mcmeta")

    /**
     * Resolves the file under [path] in the vanilla minecraft assets.
     *
     * Example paths: `pack.json`, `assets/minecraft/textures/block/dirt.png`
     */
    fun resolveVanilla(path: String): Path =
        vanillaDir.resolve(path)

    /**
     * Resolves the file under [path] in the resource pack.
     */
    fun resolve(path: ResourcePath<*>): Path =
        buildDir.resolve(path.filePath)

    /**
     * Resolves the corresponding `.mcmeta` file for the specified [path].
     */
    fun resolveMeta(path: ResourcePath<ResourceType.HasMcMeta>): Path =
        buildDir.resolve("${path.filePath}.mcmeta")

    /**
     * Resolves the file under [path] in the resource pack.
     *
     * Example paths: `pack.json`, `assets/minecraft/textures/block/dirt.png`
     */
    fun resolve(path: String): Path =
        buildDir.resolve(path)

    /**
     * Deserializes the JSON content of the file under [path] in the resource pack
     * to [V] using [json], or returns `null` if the file does not exist.
     */
    inline fun <reified V> readJson(path: ResourcePath<ResourceType.JsonFile>, json: Json = Json): V? {
        val file = resolve(path)
        return if (file.exists()) file.readJson(json) else null
    }

    /**
     * Deserializes the JSON content of the file under [path] in the vanilla minecraft assets
     * to [V] using [json], or returns `null` if the file does not exist.
     */
    inline fun <reified V> readVanillaJson(path: ResourcePath<ResourceType.JsonFile>, json: Json = Json): V? {
        val file = resolveVanilla(path)
        return if (file.exists()) file.readJson(json) else null
    }

    /**
     * Deserializes the JSON content of the file under [path] in the vanilla minecraft assets.
     * to [V] using [json], or returns `null` if the file does not exist.
     * If an exception occurs during deserialization, it is logged and `null` is returned.
     */
    internal inline fun <reified V> readJsonVanillaCatching(path: ResourcePath<ResourceType.JsonFile>, json: Json = Json): V? {
        val file = resolveVanilla(path)
        if (file.exists()) {
            try {
                return file.readJson<V>(json)
            } catch (e: Exception) {
                logger.error("An exception occurred trying to parse $file", e)
            }
        }

        return null
    }

    /**
     * Serializes [value] to JSON using [json] and writes it to the file
     * under [path], creating parent directories if necessary.
     */
    inline fun <reified V> writeJson(path: ResourcePath<ResourceType.JsonFile>, value: V, json: Json = Json) {
        val file = resolve(path)
        file.parent.createDirectories()
        file.writeJson(value, json)
    }

    /**
     * Serializes [value] to JSON using [json] and writes it to the
     * corresponding `.mcmeta` file for the specified [path], creating parent directories if necessary.
     */
    inline fun <reified V> writeMeta(path: ResourcePath<ResourceType.HasMcMeta>, value: V, json: Json = Json) {
        val file = resolveMeta(path)
        file.parent.createDirectories()
        file.writeJson(value, json)
    }

    /**
     * Writes the [image] to the file under [path], creating parent directories if necessary.
     */
    fun writeImage(path: ResourcePath<ResourceType.PngFile>, image: BufferedImage) {
        val file = resolve(path)
        file.parent.createDirectories()
        file.writeImage(image, "PNG")
    }

}