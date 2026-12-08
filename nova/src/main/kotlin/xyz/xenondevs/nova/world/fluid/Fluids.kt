package xyz.xenondevs.nova.world.fluid

import xyz.xenondevs.nova.LOGGER
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.kyori.adventure.key.Key
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.RegistrationInfo
import net.minecraft.core.Registry
import net.minecraft.core.WritableRegistry
import net.minecraft.core.registries.Registries
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.util.ARGB
import net.minecraft.world.attribute.EnvironmentAttributeMap
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeGenerationSettings
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.biome.BiomeSpecialEffects
import net.minecraft.world.level.biome.MobSpawnSettings
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockType
import org.bukkit.block.data.Levelled
import org.bukkit.craftbukkit.CraftChunk
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.block.CraftBlock
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Display
import org.bukkit.entity.LivingEntity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.FluidLevelChangeEvent
import org.bukkit.event.block.SpongeAbsorbEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.inventory.ItemType
import org.bukkit.persistence.PersistentDataType
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.util.runTaskTimer
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipFile
import javax.imageio.ImageIO

/**
 * Runtime engine for custom biome-tinted fluids backed by real vanilla `BlockType.WATER`.
 *
 * Each custom fluid registers a fallback [Biome] plus source-biome-matched variants (preserving every
 * source biome's climate, grass/foliage colors, sky, fog, particles and weather while overriding only
 * `waterColor` + `WATER_FOG_COLOR`). When a fluid cell occupies `(x, y, z)`, the engine tints the
 * exact Voronoi biome quart cells sampled around it in the chunk (saving the original biome key in
 * the chunk's PDC) and sends [ClientboundChunksBiomesPacket] to nearby players. When every custom
 * fluid cell in that `4x4x4` quart cell drains or is scooped up, the original biome is restored.
 *
 * Vanilla `BlockType.WATER` provides native swimming, bubbles, underwater overlay, boat buoyancy, and water
 * sounds; this engine prevents cross-contamination with vanilla water, enforces [FluidType.spread] &
 * [FluidType.flowTicks], handles custom buckets, and applies custom [FluidType.drag], [FluidType.buoyancy],
 * [FluidType.damage], and [FluidType.extinguishes].
 */
object Fluids : Listener {

    /** Fallback biome water RGB (vanilla plains water). */
    internal const val DEFAULT_WATER_COLOR: Int = 0x3F76E4

    private val PDC_CELLS = NamespacedKey("nova", "fluids")
    private val PDC_BIOMES = NamespacedKey("nova", "fluid_biomes")
    private val PDC_MAGIC = byteArrayOf(0x4E, 0x41, 0x46, 0x32) // "NAF2"
    private val HORIZONTAL_FACES = arrayOf(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)

    private val types = LinkedHashMap<Key, FluidType>()
    private val typesByBiome = HashMap<Identifier, FluidType>()
    private val allFluidBiomeIds = HashSet<Identifier>()
    private val variantBiomes = HashMap<Key, HashMap<Identifier, ResourceKey<Biome>>>()
    private val worldZoomSeeds = HashMap<UUID, Long>()
    private val buckets = HashMap<Key, RegistryEntry.Paper<ItemType>>()

    private val chunks = HashMap<ChunkKey, ChunkFluids>()
    private val dirtyBiomes = LinkedHashSet<ChunkKey>()

    private var tickCounter: Long = 0L
    private var started: Boolean = false
    private var task: org.bukkit.scheduler.BukkitTask? = null

    private data class ChunkKey(val worldId: UUID, val x: Int, val z: Int)

    private data class QuartRef(val cx: Int, val cz: Int, val qk: Long)

    private data class BiomeVisualSignature(
        val climate: Biome.ClimateSettings,
        val effects: BiomeSpecialEffects,
        val attributes: EnvironmentAttributeMap
    )

    private class ChunkFluids(val world: World, val cx: Int, val cz: Int) {
        val cells = Long2ObjectOpenHashMap<FluidType>()
        val cellQuarts = Long2ObjectOpenHashMap<List<QuartRef>>()
        val directQuarts = HashMap<Long, Int>()
        val quartCounts = HashMap<Long, Int>()
        val originalBiomes = HashMap<Long, String>()
        val lastFlowTick = Long2LongOpenHashMap().apply { defaultReturnValue(-1L) }
        val allowedFlowTick = Long2LongOpenHashMap().apply { defaultReturnValue(-1L) }
        val scheduledFlowTick = Long2LongOpenHashMap().apply { defaultReturnValue(-1L) }
        var dirty: Boolean = false
    }

    // -- registration -------------------------------------------------------------------------------------

    internal fun register(type: FluidType) {
        check(type.id !in types) { "duplicate fluid id ${type.id.asString()}" }
        types[type.id] = type
        type.biomeKey?.let {
            val id = it.identifier()
            allFluidBiomeIds += id
            typesByBiome[id] = type
        }
    }

    fun registerBucket(type: FluidType, item: RegistryEntry.Paper<ItemType>) {
        buckets[type.id] = item
    }

    internal fun bucketOf(type: FluidType): RegistryEntry.Paper<ItemType>? = buckets[type.id]

    /**
     * Registers the custom fluid [name] of [addon], configured by [configure]: a biome with the fluid's water and fog
     * colors (plus source-biome-matched variants built before the biome registry freezes), and the physics of the fluid.
     */
    fun register(addon: Addon, name: String, configure: FluidSpecBuilder.() -> Unit = {}): FluidType {
        val spec = FluidSpecBuilder(Key.key(addon.namespace(), name)).apply(configure)
        val preview = spec.build()
        val waterRgb = (preview.color ?: sampleTextureRgb(addon, preview.texture) ?: DEFAULT_WATER_COLOR) and 0xFFFFFF
        val fogRgb = (preview.fogColor ?: darkenRgb(waterRgb, 0.45)) and 0xFFFFFF
        val biomeKey = addon.biome("fluid_$name") {
            hasPrecipitation(false)
            temperature(0.8f)
            downfall(0.4f)
            setAttribute(
                EnvironmentAttributes.SKY_COLOR,
                ARGB.vector3fFromRGB24(
                    net.minecraft.data.worldgen.biome.OverworldBiomes.calculateSkyColor(0.8f)
                )
            )
            setAttribute(
                EnvironmentAttributes.WATER_FOG_COLOR,
                ARGB.vector3fFromRGB24(fogRgb)
            )
            specialEffects(
                BiomeSpecialEffects.Builder()
                    .waterColor(waterRgb)
                    .build()
            )
            mobSpawnSettings(MobSpawnSettings.EMPTY)
            generationSettings(BiomeGenerationSettings.EMPTY)
        }
        val type = spec.build(biomeKey, waterRgb, fogRgb)
        register(type)
        return type
    }

    /**
     * Clones every loaded source biome per registered fluid right before `Registries.BIOME` freezes, copying the
     * source biome's exact climate, grass/foliage/dry-foliage colors, sky/fog/environment attributes and weather while
     * replacing only `waterColor` and `WATER_FOG_COLOR`. Visual duplicates are collapsed into shared biome keys.
     */
    @JvmStatic
    @JvmName("onBiomeRegistryPreFreeze")
    internal fun onBiomeRegistryPreFreeze(registry: WritableRegistry<Biome>) {
        if (types.isEmpty()) return
        val sources = registry.listElements()
            .filter { it.isBound && it.key().identifier() !in allFluidBiomeIds }
            .toList()
            .sortedBy { it.key().identifier().toString() }
        if (sources.isEmpty()) return

        for (type in types.values) {
            if (type.biomeKey == null) continue
            val bySignature = HashMap<BiomeVisualSignature, ResourceKey<Biome>>()
            val bySource = HashMap<Identifier, ResourceKey<Biome>>(sources.size)
            for (holder in sources) {
                val origKey = holder.key()
                val origBiome = holder.value()
                val cs = origBiome.climateSettings
                val se = origBiome.specialEffects
                val clonedEffects = BiomeSpecialEffects(
                    type.waterRgb,
                    se.foliageColorOverride(),
                    se.dryFoliageColorOverride(),
                    se.grassColorOverride(),
                    se.grassColorModifier()
                )
                val clonedAttrs = EnvironmentAttributeMap.builder()
                    .putAll(origBiome.attributes)
                    .set(EnvironmentAttributes.WATER_FOG_COLOR, ARGB.vector3fFromRGB24(type.fogRgb))
                    .build()
                val sig = BiomeVisualSignature(cs, clonedEffects, clonedAttrs)
                val variantKey = bySignature.getOrPut(sig) {
                    val srcId = origKey.identifier()
                    val safePath = "fluid_${type.id.value()}__${sanitizePath(srcId.namespace)}__${sanitizePath(srcId.path)}"
                    val rk = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(type.id.namespace(), safePath))
                    if (!registry.containsKey(rk.identifier())) {
                        val clonedBiome = Biome.BiomeBuilder()
                            .hasPrecipitation(cs.hasPrecipitation())
                            .temperature(cs.temperature())
                            .temperatureAdjustment(cs.temperatureModifier())
                            .downfall(cs.downfall())
                            .putAttributes(clonedAttrs)
                            .specialEffects(clonedEffects)
                            .mobSpawnSettings(MobSpawnSettings.EMPTY)
                            .generationSettings(BiomeGenerationSettings.EMPTY)
                            .build()
                        registry.register(rk, clonedBiome, RegistrationInfo.BUILT_IN)
                    }
                    allFluidBiomeIds += rk.identifier()
                    typesByBiome[rk.identifier()] = type
                    rk
                }
                bySource[origKey.identifier()] = variantKey
            }
            variantBiomes[type.id] = bySource
        }
    }

    private fun sanitizePath(raw: String): String =
        raw.replace('/', '_').replace('.', '_').lowercase()

    fun isEmpty(): Boolean = types.isEmpty()

    fun all(): Collection<FluidType> = types.values

    fun type(id: Key): FluidType? = types[id]

internal fun darkenRgb(rgb: Int, factor: Double): Int = FluidMath.darkenRgb(rgb, factor)

    /** Reads the fluid texture PNG from [addon] and computes its average opaque RGB, if available. */
    internal fun sampleTextureRgb(addon: Addon, texture: Key): Int? {
        val candidates = listOf(
            "assets/${texture.namespace()}/textures/${texture.value()}.png",
            "assets/textures/${texture.value()}.png"
        )
        for (path in candidates) {
            addon.javaClass.classLoader.getResourceAsStream(path)?.use { stream ->
                val img = runCatching { ImageIO.read(stream) }.getOrNull() ?: return@use
                return FluidMath.averageOpaqueRgb(img)
            }
        }
        val file = runCatching { addon.file }.getOrNull() ?: return null
        if (Files.isRegularFile(file)) {
            runCatching {
                ZipFile(file.toFile()).use { zip ->
                    for (path in candidates) {
                        val entry = zip.getEntry(path) ?: continue
                        zip.getInputStream(entry).use { stream ->
                            val img = ImageIO.read(stream) ?: continue
                            return FluidMath.averageOpaqueRgb(img)
                        }
                    }
                }
            }
        }
        return null
    }

    // -- public API ---------------------------------------------------------------------------------------

    /** How many custom fluid cells are currently loaded. */
    fun count(): Int = chunks.values.sumOf { it.cells.size }

    /**
     * Returns `(fluidType, waterLevel)` at [block] (`waterLevel`: `0` = source, `1..7` = flowing, `8..15` = falling),
     * or `null` if [block] is not a custom fluid cell (including vanilla water).
     */
    private fun isWaterBlock(block: Block): Boolean {
        val type = block.blockType
        return type == BlockType.WATER ||
            (block.blockData as? org.bukkit.block.data.Waterlogged)?.isWaterlogged == true ||
            type == BlockType.KELP ||
            type == BlockType.KELP_PLANT ||
            type == BlockType.SEAGRASS ||
            type == BlockType.TALL_SEAGRASS ||
            type == BlockType.BUBBLE_COLUMN
    }

    operator fun get(block: Block): Pair<FluidType, Int>? {
        val state = chunkIfLoaded(block.chunk) ?: return null
        val type = state.cells.get(FluidMath.packBlock(block.x, block.y, block.z)) ?: return null
        if (!isWaterBlock(block)) return null
        val level = (block.blockData as? Levelled)?.level ?: 0
        return type to level
    }

    /** True when [block] is tracked as a custom fluid cell, whatever block stands there now. */
    private fun isTracked(block: Block): Boolean =
        chunkIfLoaded(block.chunk)?.cells?.get(FluidMath.packBlock(block.x, block.y, block.z)) != null

    /** True when pouring a bucket onto [block] replaces or waterlogs [block] directly instead of placing beside it. */
    internal fun mayEnter(block: Block, type: FluidType? = null): Boolean =
        block.isEmpty || block.isReplaceable ||
            ((type == null || type.waterloggable) && block.blockData is org.bukkit.block.data.Waterlogged)

    /** Places a full source (`level = 0`) of [type] at [block], waterlogging it if applicable. */
    fun place(block: Block, type: FluidType): Boolean {
        val data = block.blockData
        if (data is org.bukkit.block.data.Waterlogged) {
            if (!type.waterloggable) return false
            if (!data.isWaterlogged) {
                data.isWaterlogged = true
                block.setBlockData(data, true)
            }
            trackCell(block, type, tickCounter)
            return true
        }
        if (block.blockType != BlockType.WATER && !mayEnter(block, type)) return false
        val levelled = BlockType.WATER.createBlockData().apply { level = 0 }
        block.setBlockData(levelled, true)
        trackCell(block, type, tickCounter)
        return true
    }

    /** Removes a custom fluid cell at [block] back to air (or un-waterlogs it), restoring the chunk biome if its quart cell becomes empty. */
    fun remove(block: Block): Boolean {
        if (get(block) == null) return false
        val data = block.blockData
        if (data is org.bukkit.block.data.Waterlogged && data.isWaterlogged) {
            data.isWaterlogged = false
            block.setBlockData(data, true)
        } else {
            block.setBlockData(BlockType.AIR.createBlockData(), true)
        }
        untrackCell(block)
        return true
    }

    // -- lifecycle ----------------------------------------------------------------------------------------

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    internal fun start() {
        if (types.isEmpty() || started) return
        started = true
        val nova = Bukkit.getPluginManager().getPlugin("Nova") ?: error("Nova plugin is not loaded")
        Bukkit.getPluginManager().registerEvents(this, nova)
        task = runTaskTimer(1L, 1L) {
            tick(++tickCounter)
            if (tickCounter % 100L == 0L)
                flush()
        }
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) {
                loadAndReconcile(chunk)
            }
        }
        LOGGER.info("fluids: ${types.size} custom fluid(s) active (biome-tinted water)")
    }

    internal fun tick(ticks: Long) {
        if (!started) return
        tickCounter = ticks
        applyPhysics(ticks)
        if (ticks % 20L == 0L) sweepStale()
        flushBiomePackets()
    }

    internal fun flush() {
        for (state in chunks.values) {
            if (!state.dirty) continue
            writePdc(state.world.getChunkAt(state.cx, state.cz), state)
            state.dirty = false
        }
    }

    @DisableFun
    internal fun stop() {
        if (!started) return
        started = false
        task?.cancel()
        task = null
        HandlerList.unregisterAll(this)
        flush()
        chunks.clear()
        dirtyBiomes.clear()
        worldZoomSeeds.clear()
        fireBefore.clear()
        entitiesInFluid.clear()
    }

    // -- events -------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockFromTo(event: BlockFromToEvent) {
        val from = event.block
        val to = event.toBlock
        val fromCell = get(from)
        val toCell = get(to)

        if (fromCell == null) {
            // Vanilla water (including waterlogged blocks) cannot overwrite or mix with custom fluid cells.
            if (isWaterBlock(from)) {
                if (toCell != null) {
                    event.isCancelled = true
                    return
                }
                // Restore any padding quarts at `to` so vanilla water stays vanilla-colored.
                clearPaddingAt(to)
            }
            return
        }

        val [fromType, fromLevel] = fromCell

        // Never merge into vanilla water, vanilla-waterlogged blocks, underwater plants, or a different custom fluid.
        if (isWaterBlock(to) && (toCell == null || toCell.first != fromType)) {
            event.isCancelled = true
            return
        }

        // Respect fluid's waterloggable setting if target is a waterloggable block.
        if (!fromType.waterloggable && to.blockData is org.bukkit.block.data.Waterlogged) {
            event.isCancelled = true
            return
        }

        // Enforce horizontal spread reach.
        if (event.face != BlockFace.DOWN && fromLevel in 1..7 && fromLevel >= fromType.spread) {
            event.isCancelled = true
            return
        }

        // Enforce slower flowTicks if configured > vanilla water (5 ticks).
        val period = fromType.flowTicks.toLong()
        if (period > 5L) {
            val now = tickCounter
            val fromState = ensureChunk(from.chunk)
            val fromKey = FluidMath.packBlock(from.x, from.y, from.z)
            if (fromState.allowedFlowTick.get(fromKey) != now) {
                val last = fromState.lastFlowTick.get(fromKey)
                val elapsed = if (last < 0L) period else now - last
                if (elapsed < period) {
                    val remaining = (period - elapsed).toInt().coerceAtLeast(1)
                    if (fromState.scheduledFlowTick.get(fromKey) != now) {
                        fromState.scheduledFlowTick.put(fromKey, now)
                        val level = (from.world as CraftWorld).handle
                        val pos = BlockPos(from.x, from.y, from.z)
                        val fluid = (from as CraftBlock).blockState.fluidState.type
                        level.scheduleTick(pos, fluid, remaining)
                    }
                    event.isCancelled = true
                    return
                }
                fromState.allowedFlowTick.put(fromKey, now)
                fromState.lastFlowTick.put(fromKey, now)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockFromToCommit(event: BlockFromToEvent) {
        val fromCell = get(event.block) ?: return
        trackCell(event.toBlock, fromCell.first, tickCounter)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFluidLevelChange(event: FluidLevelChangeEvent) {
        val block = event.block
        val current = get(block)
        val newData = event.newData
        val newLevelled = newData as? Levelled

        if (current == null) {
            // Vanilla water block: prevent custom fluids from feeding vanilla infinite sources or falling waterfalls.
            if (newLevelled == null || newData.blockType != BlockType.WATER) return
            if (newLevelled.level == 0) {
                var vanillaSources = 0
                for (face in HORIZONTAL_FACES) {
                    val n = block.getRelative(face)
                    if (isWaterBlock(n) && get(n) == null) {
                        val lvl = (n.blockData as? Levelled)?.level ?: 0
                        if (lvl == 0) vanillaSources++
                    }
                }
                if (vanillaSources < 2) {
                    event.isCancelled = true
                    return
                }
            }
            if (newLevelled.level >= 8 && get(block.getRelative(BlockFace.UP)) != null) {
                event.isCancelled = true
            }
            return
        }

        val [type, oldLevel] = current
        if (newData.blockType != BlockType.WATER) return
        if (newLevelled == null) return

        // Prevent falling water state triggered by vanilla water or a different custom fluid directly above.
        if (newLevelled.level >= 8 && oldLevel < 8) {
            val above = block.getRelative(BlockFace.UP)
            val aboveFluid = get(above)
            if (isWaterBlock(above) && aboveFluid?.first != type) {
                event.isCancelled = true
                return
            }
        }

        // Prevent vanilla infinite source duplication unless >= 2 horizontal neighbors are sources of the SAME custom fluid.
        if (oldLevel != 0 && newLevelled.level == 0) {
            var sameSources = 0
            for (face in HORIZONTAL_FACES) {
                val neighbor = get(block.getRelative(face)) ?: continue
                if (neighbor.first == type && neighbor.second == 0) sameSources++
            }
            if (sameSources < 2) {
                event.isCancelled = true
                return
            }
        }

        // Prevent vanilla level exceeding fluid spread; decaying flow (or falling waterfall whose source vanished) vanishes like vanilla.
        if (newLevelled.level in 1..7 && newLevelled.level > type.spread) {
            if (newLevelled.level > oldLevel || oldLevel >= 8) {
                event.newData = BlockType.AIR.createBlockData()
            } else {
                event.isCancelled = true
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onFluidLevelChangeCommit(event: FluidLevelChangeEvent) {
        val block = event.block
        val data = event.newData
        if (isTracked(block) && data.blockType != BlockType.WATER && (data as? org.bukkit.block.data.Waterlogged)?.isWaterlogged != true) {
            untrackCell(block)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBucketFill(event: PlayerBucketFillEvent) {
        val block = event.block
        val cell = get(block) ?: return
        val type = cell.first
        val bucketEntry = buckets[type.id]
        if (bucketEntry != null) {
            event.itemStack = bucketEntry.get().createItemStack(1)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBucketFillCommit(event: PlayerBucketFillEvent) {
        val block = event.block
        if (isTracked(block)) untrackCell(block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBucketEmpty(event: PlayerBucketEmptyEvent) {
        val block = event.block
        if (isTracked(block)) {
            // Vanilla water/lava bucket overwriting a custom fluid cell -> untrack custom cell cleanly.
            untrackCell(block)
        }
        if (event.player.inventory.getItem(event.hand).itemType == ItemType.WATER_BUCKET) {
            clearPaddingAt(block)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val block = event.blockPlaced
        if (isTracked(block) && !isWaterBlock(block)) {
            untrackCell(block)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockForm(event: BlockFormEvent) {
        val block = event.block
        if (isTracked(block) && event.newState.blockData.blockType != BlockType.WATER) {
            untrackCell(block)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockFade(event: BlockFadeEvent) {
        val block = event.block
        if (isTracked(block) && event.newState.blockData.blockType != BlockType.WATER) {
            untrackCell(block)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSpongeAbsorb(event: SpongeAbsorbEvent) {
        for (state in event.blocks) {
            val block = state.block
            if (isTracked(block)) untrackCell(block)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        val head = event.block.getRelative(event.direction)
        if (isTracked(head)) untrackCell(head)
        for (moved in event.blocks) {
            val dst = moved.getRelative(event.direction)
            if (isTracked(dst)) untrackCell(dst)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        val head = event.block.getRelative(event.direction)
        if (isTracked(head)) untrackCell(head)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onChunkLoad(event: ChunkLoadEvent) {
        loadAndReconcile(event.chunk)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onChunkUnload(event: ChunkUnloadEvent) {
        val key = ChunkKey(event.world.uid, event.chunk.x, event.chunk.z)
        dirtyBiomes.remove(key)
        val state = chunks.remove(key) ?: return
        val it = state.cellQuarts.values.iterator()
        while (it.hasNext()) {
            for (ref in it.next()) {
                if (ref.cx == state.cx && ref.cz == state.cz) continue
                val neighbor = chunks[ChunkKey(event.world.uid, ref.cx, ref.cz)] ?: continue
                val left = (neighbor.quartCounts[ref.qk] ?: 1) - 1
                if (left <= 0) neighbor.quartCounts.remove(ref.qk) else neighbor.quartCounts[ref.qk] = left
            }
        }
        if (state.dirty) writePdc(event.chunk, state)
    }

    // -- physics ------------------------------------------------------------------------------------------

    /** Fire ticks of the entities seen last tick, so a fluid that does not extinguish can give the fire back. */
    private var fireBefore = HashMap<UUID, Int>()
    /** Entities currently standing inside a custom fluid, so entry triggers [FluidParticles.splash]. */
    private var entitiesInFluid = HashSet<UUID>()
    /** Entities currently inside vanilla water or a `vanillaParticles = true` fluid when pack suppression is active. */
    private var entitiesInDefaultWater = HashSet<UUID>()

    private fun applyPhysics(ticks: Long) {
        val keepsFire = types.values.any { !it.extinguishes }
        val hasSuppressedFluid = types.values.any { !it.vanillaParticles }
        val fireNow = HashMap<UUID, Int>()
        val inFluidNow = HashSet<UUID>()
        val inDefaultWaterNow = HashSet<UUID>()
        val rand = java.util.concurrent.ThreadLocalRandom.current()
        for (state in chunks.values) {
            if (state.cells.isEmpty() || !state.world.isChunkLoaded(state.cx, state.cz)) continue
            // only the entities of chunks that hold fluid, not every entity of the world
            for (entity in state.world.getChunkAt(state.cx, state.cz).entities) {
                if (entity.isDead || !entity.isValid) continue
                val loc = entity.location
                val x = Math.floor(loc.x).toInt()
                val y = Math.floor(loc.y).toInt()
                val z = Math.floor(loc.z).toInt()
                if (x shr 4 != state.cx || z shr 4 != state.cz) continue
                val type = cellType(state, x, y, z) ?: cellType(state, x, y + 1, z)
                if (type == null) {
                    if (keepsFire && entity.fireTicks > 0) fireNow[entity.uniqueId] = entity.fireTicks
                    continue
                }
                inFluidNow += entity.uniqueId

                // Entry splash particles
                if (entity.uniqueId !in entitiesInFluid) {
                    type.particles.splash?.let { splash ->
                        spawnFluidParticle(state.world, splash, loc.x, y + 1.0, loc.z)
                    }
                }

                // Swim particles when moving inside the fluid
                type.particles.swim?.let { swim ->
                    val v = entity.velocity
                    if (v.x * v.x + v.y * v.y + v.z * v.z > 0.002 && rand.nextDouble() < swim.chance) {
                        spawnFluidParticle(state.world, swim, loc.x, loc.y + 0.4, loc.z)
                    }
                }

                // Extra thickness (vanilla water already applies ~0.8 horizontal drag).
                if (type.drag < 0.8) {
                    val mult = (type.drag / 0.8).coerceIn(0.05, 1.0)
                    val v = entity.velocity
                    entity.velocity = v.setX(v.x * mult).setZ(v.z * mult)
                }

                // Extra buoyancy or downward pull.
                if (type.buoyancy != 0.0) {
                    val v = entity.velocity
                    entity.velocity = v.setY(v.y + type.buoyancy)
                }

                // Vanilla water puts every fire out; a fluid that does not extinguish gives it back.
                if (!type.extinguishes) {
                    val before = fireBefore[entity.uniqueId] ?: 0
                    if (entity.fireTicks <= 0 && before > 1) entity.fireTicks = before - 1
                    if (entity.fireTicks > 0) fireNow[entity.uniqueId] = entity.fireTicks
                }

                // Molten/acid damage once per second.
                if (type.damage > 0.0 && ticks % 20L == 0L && entity is LivingEntity) {
                    val dt = type.damageTypeKey?.let {
                        io.papermc.paper.registry.RegistryAccess.registryAccess()
                            .getRegistry(io.papermc.paper.registry.RegistryKey.DAMAGE_TYPE)
                            .get(it)
                    }
                    if (dt != null) {
                        entity.damage(type.damage, org.bukkit.damage.DamageSource.builder(dt).build())
                    } else {
                        entity.damage(type.damage)
                    }
                }
            }
        }
        if (hasSuppressedFluid) {
            for (player in Bukkit.getOnlinePlayers()) {
                if (player.isDead || !player.isValid) continue
                val loc = player.location
                val x = Math.floor(loc.x).toInt()
                val y = Math.floor(loc.y).toInt()
                val z = Math.floor(loc.z).toInt()
                val feet = player.world.getBlockAt(x, y, z)
                val body = player.world.getBlockAt(x, y + 1, z)
                val feetWater = isWaterBlock(feet)
                val bodyWater = isWaterBlock(body)
                if (!feetWater && !bodyWater) continue
                val customFluid = get(feet)?.first ?: get(body)?.first
                if (customFluid == null || customFluid.vanillaParticles) {
                    inDefaultWaterNow += player.uniqueId
                    if (player.uniqueId !in entitiesInDefaultWater) {
                        player.world.spawnParticle(org.bukkit.Particle.BUBBLE_POP, loc.x, y + 1.0, loc.z, 10, 0.3, 0.15, 0.3, 0.05)
                        player.world.spawnParticle(org.bukkit.Particle.FALLING_WATER, loc.x, y + 1.0, loc.z, 8, 0.25, 0.15, 0.25, 0.02)
                    } else {
                        val v = player.velocity
                        if (v.x * v.x + v.y * v.y + v.z * v.z > 0.002 && rand.nextDouble() < 0.35) {
                            player.world.spawnParticle(org.bukkit.Particle.BUBBLE_POP, loc.x, loc.y + 0.4, loc.z, 2, 0.25, 0.2, 0.25, 0.02)
                        }
                    }
                }
            }
        }
        fireBefore = fireNow
        entitiesInFluid = inFluidNow
        entitiesInDefaultWater = inDefaultWaterNow
        tickParticles(rand)
    }

    private fun tickParticles(rand: java.util.concurrent.ThreadLocalRandom) {
        if (types.values.none { it.particles.hasAny }) return
        val players = Bukkit.getOnlinePlayers()
        if (players.isEmpty()) return

        // Underwater particles around submerged players
        for (player in players) {
            val eye = player.eyeLocation
            val eyeBlock = eye.block
            val eyeCell = get(eyeBlock)?.first ?: continue
            val uw = eyeCell.particles.underwater ?: continue
            if (rand.nextDouble() < uw.chance) {
                spawnFluidParticle(player.world, uw, eye.x, eye.y, eye.z, viewer = player)
            }
        }

        // Ambient and drip particles from nearby loaded fluid cells
        for (state in chunks.values) {
            if (state.cells.isEmpty() || !state.world.isChunkLoaded(state.cx, state.cz)) continue
            val centerBx = (state.cx shl 4) + 8
            val centerBz = (state.cz shl 4) + 8
            val hasViewer = state.world.players.any { p ->
                val dx = p.location.x - centerBx
                val dz = p.location.z - centerBz
                dx * dx + dz * dz <= 40.0 * 40.0
            }
            if (!hasViewer) continue

            val baseX = state.cx shl 4
            val baseZ = state.cz shl 4
            val entries = state.cells.long2ObjectEntrySet()
            var emitted = 0
            val it = entries.fastIterator()
            while (it.hasNext() && emitted < 16) {
                val e = it.next()
                val type = e.value
                val ambient = type.particles.ambient
                val drip = type.particles.drip
                if (ambient == null && drip == null) continue
                val bk = e.longKey
                val wx = baseX + FluidMath.unpackLocalX(bk)
                val wy = FluidMath.unpackY(bk)
                val wz = baseZ + FluidMath.unpackLocalZ(bk)

                if (ambient != null && rand.nextDouble() < ambient.chance) {
                    val above = state.world.getBlockAt(wx, wy + 1, wz)
                    if (above.isEmpty || isWaterBlock(above)) {
                        spawnFluidParticle(state.world, ambient, wx + 0.5, wy + 0.92, wz + 0.5)
                        emitted++
                    }
                }
                if (drip != null && rand.nextDouble() < drip.chance) {
                    val under = state.world.getBlockAt(wx, wy - 1, wz)
                    if (!under.isEmpty && !isWaterBlock(under) && state.world.getBlockAt(wx, wy - 2, wz).isEmpty) {
                        spawnFluidParticle(state.world, drip, wx + 0.5, wy - 1.05, wz + 0.5)
                        emitted++
                    }
                }
            }
        }
    }

    private fun spawnFluidParticle(
        world: World,
        spec: FluidParticle,
        x: Double,
        y: Double,
        z: Double,
        viewer: org.bukkit.entity.Player? = null
    ) {
        if (spec.count <= 0) return
        val data = spec.data()
        if (viewer != null) {
            viewer.spawnParticle(spec.particle, x, y, z, spec.count, spec.offsetX, spec.offsetY, spec.offsetZ, spec.speed, data)
        } else {
            world.spawnParticle(spec.particle, x, y, z, spec.count, spec.offsetX, spec.offsetY, spec.offsetZ, spec.speed, data)
        }
    }

    /** The custom fluid at a world position of [state]'s chunk, or null (vanilla water and everything else). */
    private fun cellType(state: ChunkFluids, x: Int, y: Int, z: Int): FluidType? {
        val type = state.cells.get(FluidMath.packBlock(x, y, z)) ?: return null
        return if (isWaterBlock(state.world.getBlockAt(x, y, z))) type else null
    }

    // -- cell & biome tracking ----------------------------------------------------------------------------

    /** Untracks cells whose water vanished without an event (decay, commands, other plugins). */
    private fun sweepStale() {
        for (state in chunks.values.toList()) {
            if (state.cells.isEmpty()) continue
            val stale = ArrayList<Block>()
            for (bk in state.cells.keys) {
                val b = state.world.getBlockAt((state.cx shl 4) + FluidMath.unpackLocalX(bk), FluidMath.unpackY(bk), (state.cz shl 4) + FluidMath.unpackLocalZ(bk))
                if (!isWaterBlock(b)) stale += b
            }
            stale.forEach { untrackCell(it) }
        }
    }

    private fun ensureChunk(chunk: Chunk): ChunkFluids {
        val key = ChunkKey(chunk.world.uid, chunk.x, chunk.z)
        return chunks.getOrPut(key) { ChunkFluids(chunk.world, chunk.x, chunk.z) }
    }

    private fun chunkIfLoaded(chunk: Chunk): ChunkFluids? =
        chunks[ChunkKey(chunk.world.uid, chunk.x, chunk.z)]

    private fun clearPaddingAt(block: Block) {
        val world = block.world
        val zoomSeed = worldZoomSeeds.getOrPut(world.uid) { BiomeManager.obfuscateSeed(world.seed) }
        val minQy = QuartPos.fromBlock(world.minHeight)
        val maxQy = QuartPos.fromBlock(world.maxHeight - 1)
        val q = IntArray(3)
        val seen = HashSet<QuartRef>(8)

        for (nx in (block.x - 2)..(block.x + 2)) {
            for (nz in (block.z - 2)..(block.z + 2)) {
                FluidMath.voronoiQuart(zoomSeed, nx, block.y, nz, q)
                val qx = q[0]
                val qy = q[1].coerceIn(minQy, maxQy)
                val qz = q[2]
                val cx = qx shr 2
                val cz = qz shr 2
                if (!world.isChunkLoaded(cx, cz)) continue
                val ref = QuartRef(cx, cz, FluidMath.packQuart(qx shl 2, qy shl 2, qz shl 2))
                if (!seen.add(ref)) continue
                val chunk = world.getChunkAt(cx, cz)
                val state = chunkIfLoaded(chunk) ?: continue
                if ((state.directQuarts[ref.qk] ?: 0) == 0 && state.originalBiomes.containsKey(ref.qk)) {
                    state.quartCounts.remove(ref.qk)
                    val wx = (cx shl 4) + FluidMath.quartLocalX(ref.qk) * 4
                    val wy = FluidMath.quartY(ref.qk) * 4
                    val wz = (cz shl 4) + FluidMath.quartLocalZ(ref.qk) * 4
                    restoreQuartBiome(chunk, state, wx, wy, wz, ref.qk)
                }
            }
        }
    }

    private fun quartHasVanillaWater(world: World, cx: Int, cz: Int, qk: Long): Boolean {
        val state = chunkIfLoaded(world.getChunkAt(cx, cz))
        val bx = (cx shl 4) + FluidMath.quartLocalX(qk) * 4
        val by = FluidMath.quartY(qk) * 4
        val bz = (cz shl 4) + FluidMath.quartLocalZ(qk) * 4
        val minY = world.minHeight
        val maxY = world.maxHeight
        for (dy in 0..3) {
            val y = by + dy
            if (y < minY || y >= maxY) continue
            for (dx in 0..3) {
                val x = bx + dx
                for (dz in 0..3) {
                    val z = bz + dz
                    val b = world.getBlockAt(x, y, z)
                    if (isWaterBlock(b) && state?.cells?.containsKey(FluidMath.packBlock(x, y, z)) != true) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun targetQuartsFor(world: World, x: Int, y: Int, z: Int): List<QuartRef> {
        val zoomSeed = worldZoomSeeds.getOrPut(world.uid) { BiomeManager.obfuscateSeed(world.seed) }
        val minQy = QuartPos.fromBlock(world.minHeight)
        val maxQy = QuartPos.fromBlock(world.maxHeight - 1)
        val out = ArrayList<QuartRef>(6)
        val seen = HashSet<QuartRef>(8)
        val q = IntArray(3)

        // Exact Voronoi quart of this cell itself: always included so the custom fluid keeps its own tint.
        FluidMath.voronoiQuart(zoomSeed, x, y, z, q)
        val centerCx = q[0] shr 2
        val centerCz = q[2] shr 2
        val centerRef = if (world.isChunkLoaded(centerCx, centerCz)) {
            QuartRef(centerCx, centerCz, FluidMath.packQuart(q[0] shl 2, q[1].coerceIn(minQy, maxQy) shl 2, q[2] shl 2))
        } else null
        val ownRef = QuartRef(x shr 4, z shr 4, FluidMath.packQuart(x, y, z))

        // Exact Mojang Voronoi quart per block in the 5x5 horizontal Biome Blend neighborhood at y.
        for (nx in (x - 2)..(x + 2)) {
            for (nz in (z - 2)..(z + 2)) {
                FluidMath.voronoiQuart(zoomSeed, nx, y, nz, q)
                val qx = q[0]
                val qy = q[1].coerceIn(minQy, maxQy)
                val qz = q[2]
                val cx = qx shr 2
                val cz = qz shr 2
                if (!world.isChunkLoaded(cx, cz)) continue
                val ref = QuartRef(cx, cz, FluidMath.packQuart(qx shl 2, qy shl 2, qz shl 2))
                if (!seen.add(ref)) continue
                val isDirect = ref == centerRef || ref == ownRef || (chunkIfLoaded(world.getChunkAt(cx, cz))?.directQuarts?.get(ref.qk) ?: 0) > 0
                if (isDirect || !quartHasVanillaWater(world, cx, cz, ref.qk)) {
                    out += ref
                }
            }
        }
        return out
    }

    private fun trackCell(block: Block, type: FluidType, nowTick: Long) {
        val chunk = block.chunk
        val state = ensureChunk(chunk)
        val bk = FluidMath.packBlock(block.x, block.y, block.z)
        val prev = state.cells.put(bk, type)
        state.lastFlowTick.put(bk, nowTick)
        state.dirty = true

        val ownQk = FluidMath.packQuart(block.x, block.y, block.z)
        if (prev == null) {
            state.directQuarts[ownQk] = (state.directQuarts[ownQk] ?: 0) + 1
            val refs = targetQuartsFor(block.world, block.x, block.y, block.z)
            state.cellQuarts.put(bk, refs)
            for (ref in refs) {
                val targetChunk = if (ref.cx == chunk.x && ref.cz == chunk.z) chunk else block.world.getChunkAt(ref.cx, ref.cz)
                val targetState = ensureChunk(targetChunk)
                targetState.quartCounts[ref.qk] = (targetState.quartCounts[ref.qk] ?: 0) + 1
                val wx = (ref.cx shl 4) + FluidMath.quartLocalX(ref.qk) * 4
                val wy = FluidMath.quartY(ref.qk) * 4
                val wz = (ref.cz shl 4) + FluidMath.quartLocalZ(ref.qk) * 4
                applyBiomeToQuart(targetChunk, targetState, wx, wy, wz, ref.qk, type)
            }
        } else {
            val refs = state.cellQuarts.get(bk) ?: emptyList()
            for (ref in refs) {
                val targetChunk = if (ref.cx == chunk.x && ref.cz == chunk.z) chunk else if (block.world.isChunkLoaded(ref.cx, ref.cz)) block.world.getChunkAt(ref.cx, ref.cz) else continue
                val targetState = ensureChunk(targetChunk)
                val wx = (ref.cx shl 4) + FluidMath.quartLocalX(ref.qk) * 4
                val wy = FluidMath.quartY(ref.qk) * 4
                val wz = (ref.cz shl 4) + FluidMath.quartLocalZ(ref.qk) * 4
                applyBiomeToQuart(targetChunk, targetState, wx, wy, wz, ref.qk, type)
            }
        }
    }

    private fun untrackCell(block: Block) {
        val chunk = block.chunk
        val state = chunkIfLoaded(chunk) ?: return
        val bk = FluidMath.packBlock(block.x, block.y, block.z)
        if (state.cells.remove(bk) == null) return
        state.lastFlowTick.remove(bk)
        state.allowedFlowTick.remove(bk)
        state.scheduledFlowTick.remove(bk)
        state.dirty = true

        val ownQk = FluidMath.packQuart(block.x, block.y, block.z)
        val directLeft = (state.directQuarts[ownQk] ?: 1) - 1
        if (directLeft <= 0) state.directQuarts.remove(ownQk) else state.directQuarts[ownQk] = directLeft

        val refs = state.cellQuarts.remove(bk) ?: emptyList()
        for (ref in refs) {
            if (!block.world.isChunkLoaded(ref.cx, ref.cz)) continue
            val targetChunk = if (ref.cx == chunk.x && ref.cz == chunk.z) chunk else block.world.getChunkAt(ref.cx, ref.cz)
            val targetState = chunkIfLoaded(targetChunk) ?: continue
            val remaining = (targetState.quartCounts[ref.qk] ?: 1) - 1
            val wx = (ref.cx shl 4) + FluidMath.quartLocalX(ref.qk) * 4
            val wy = FluidMath.quartY(ref.qk) * 4
            val wz = (ref.cz shl 4) + FluidMath.quartLocalZ(ref.qk) * 4
            if (remaining <= 0) {
                targetState.quartCounts.remove(ref.qk)
                restoreQuartBiome(targetChunk, targetState, wx, wy, wz, ref.qk)
            } else {
                targetState.quartCounts[ref.qk] = remaining
                val anyRemainingType = findAnyTypeInQuart(targetState, ref.qk)
                if (anyRemainingType != null) {
                    applyBiomeToQuart(targetChunk, targetState, wx, wy, wz, ref.qk, anyRemainingType)
                }
            }
        }
    }

    private fun findAnyTypeInQuart(state: ChunkFluids, qk: Long): FluidType? {
        val it = state.cells.long2ObjectEntrySet().fastIterator()
        while (it.hasNext()) {
            val entry = it.next()
            val p = entry.longKey
            val lx = FluidMath.unpackLocalX(p)
            val ly = FluidMath.unpackY(p)
            val lz = FluidMath.unpackLocalZ(p)
            if (FluidMath.packQuart(lx, ly, lz) == qk) return entry.value
        }
        return null
    }

    private fun biomeRegistry(): Registry<Biome>? {
        val server = MinecraftServer.getServer()
        return server.registryAccess().lookup(Registries.BIOME).orElse(null)
    }

    private fun levelChunk(chunk: Chunk): LevelChunk? =
        (chunk as? CraftChunk)?.getHandle(ChunkStatus.FULL) as? LevelChunk

    private fun applyBiomeToQuart(
        chunk: Chunk,
        state: ChunkFluids,
        x: Int,
        y: Int,
        z: Int,
        qk: Long,
        type: FluidType
    ) {
        val registry = biomeRegistry() ?: return
        val lc = levelChunk(chunk) ?: return
        val qx = QuartPos.fromBlock(x)
        val qy = QuartPos.fromBlock(y)
        val qz = QuartPos.fromBlock(z)

        val currentHolder = lc.getNoiseBiome(qx, qy, qz)
        val currentId = currentHolder.unwrapKey().orElse(null)?.identifier()

        if (qk !in state.originalBiomes && currentId != null && currentId !in allFluidBiomeIds) {
            state.originalBiomes[qk] = currentId.toString()
            state.dirty = true
        }

        val origId = state.originalBiomes[qk]?.let { Identifier.tryParse(it) }
            ?: currentId?.takeIf { it !in allFluidBiomeIds }
        val targetKey: ResourceKey<Biome> = (origId?.let { variantBiomes[type.id]?.get(it) } ?: type.biomeKey) ?: return
        val targetHolder: Holder<Biome> = registry.get(targetKey).orElse(null) ?: return

        if (currentId != targetKey.identifier()) {
            lc.setNoiseBiome(qx, qy, qz, targetHolder)
            lc.markUnsaved()
            dirtyBiomes += ChunkKey(chunk.world.uid, chunk.x, chunk.z)
        }
    }

    private fun restoreQuartBiome(
        chunk: Chunk,
        state: ChunkFluids,
        x: Int,
        y: Int,
        z: Int,
        qk: Long
    ) {
        val origIdStr = state.originalBiomes.remove(qk) ?: return
        state.dirty = true
        val origId = Identifier.tryParse(origIdStr) ?: return
        val registry = biomeRegistry() ?: return
        val origHolder: Holder<Biome> = registry.get(origId).orElse(null) ?: return
        val lc = levelChunk(chunk) ?: return
        val qx = QuartPos.fromBlock(x)
        val qy = QuartPos.fromBlock(y)
        val qz = QuartPos.fromBlock(z)
        lc.setNoiseBiome(qx, qy, qz, origHolder)
        lc.markUnsaved()
        dirtyBiomes += ChunkKey(chunk.world.uid, chunk.x, chunk.z)
    }

    private fun flushBiomePackets() {
        if (dirtyBiomes.isEmpty()) return
        val keys = ArrayList(dirtyBiomes)
        dirtyBiomes.clear()
        val byWorld = HashMap<UUID, MutableList<Pair<Chunk, LevelChunk>>>()
        for (ck in keys) {
            val world = Bukkit.getWorld(ck.worldId) ?: continue
            if (!world.isChunkLoaded(ck.x, ck.z)) continue
            val chunk = world.getChunkAt(ck.x, ck.z)
            val lc = levelChunk(chunk) ?: continue
            byWorld.getOrPut(ck.worldId) { ArrayList() } += chunk to lc
        }
        for (list in byWorld.values) {
            for ([chunk, lc] in list) {
                val viewers = chunk.playersSeeingChunk
                if (viewers.isEmpty()) continue
                val packet = ClientboundChunksBiomesPacket.forChunks(listOf(lc))
                for (player in viewers) {
                    (player as? CraftPlayer)?.handle?.connection?.send(packet)
                }
            }
        }
    }

    // -- chunk PDC & reconciliation -----------------------------------------------------------------------

    private fun loadAndReconcile(chunk: Chunk) {

        val state = readPdc(chunk)
        if (state == null || (state.cells.isEmpty() && state.originalBiomes.isEmpty())) return

        chunks[ChunkKey(chunk.world.uid, chunk.x, chunk.z)] = state

        val baseX = chunk.x shl 4
        val baseZ = chunk.z shl 4
        val toRemove = ArrayList<Long>()
        val it = state.cells.long2ObjectEntrySet().fastIterator()
        while (it.hasNext()) {
            val entry = it.next()
            val p = entry.longKey
            val wx = baseX + FluidMath.unpackLocalX(p)
            val wy = FluidMath.unpackY(p)
            val wz = baseZ + FluidMath.unpackLocalZ(p)
            val blk = chunk.world.getBlockAt(wx, wy, wz)
            if (!isWaterBlock(blk)) {
                toRemove += p
            }
        }
        for (p in toRemove) {
            state.cells.remove(p)
            state.dirty = true
        }

        // Rebuild directQuarts, cellQuarts & quartCounts and re-apply or restore biomes.
        state.directQuarts.clear()
        state.cellQuarts.clear()
        state.quartCounts.clear()
        val liveQuarts = HashMap<Long, FluidType>()
        val iter = state.cells.long2ObjectEntrySet().fastIterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val p = entry.longKey
            val lx = FluidMath.unpackLocalX(p)
            val ly = FluidMath.unpackY(p)
            val lz = FluidMath.unpackLocalZ(p)
            val wx = baseX + lx
            val wz = baseZ + lz
            val qk = FluidMath.packQuart(wx, ly, wz)
            state.directQuarts[qk] = (state.directQuarts[qk] ?: 0) + 1
            val refs = targetQuartsFor(chunk.world, wx, ly, wz)
            state.cellQuarts.put(p, refs)
            for (ref in refs) {
                val targetChunk = if (ref.cx == chunk.x && ref.cz == chunk.z) chunk else chunk.world.getChunkAt(ref.cx, ref.cz)
                val targetState = ensureChunk(targetChunk)
                targetState.quartCounts[ref.qk] = (targetState.quartCounts[ref.qk] ?: 0) + 1
                if (ref.cx == chunk.x && ref.cz == chunk.z) {
                    liveQuarts.putIfAbsent(ref.qk, entry.value)
                } else {
                    val rx = (ref.cx shl 4) + FluidMath.quartLocalX(ref.qk) * 4
                    val ry = FluidMath.quartY(ref.qk) * 4
                    val rz = (ref.cz shl 4) + FluidMath.quartLocalZ(ref.qk) * 4
                    applyBiomeToQuart(targetChunk, targetState, rx, ry, rz, ref.qk, entry.value)
                }
            }
        }

        val orphanQuarts = state.originalBiomes.keys.filter { it !in state.quartCounts }
        for (qk in orphanQuarts) {
            val wx = baseX + FluidMath.quartLocalX(qk) * 4
            val wy = FluidMath.quartY(qk) * 4
            val wz = baseZ + FluidMath.quartLocalZ(qk) * 4
            restoreQuartBiome(chunk, state, wx, wy, wz, qk)
        }

        for ([qk, type] in liveQuarts) {
            val wx = baseX + FluidMath.quartLocalX(qk) * 4
            val wy = FluidMath.quartY(qk) * 4
            val wz = baseZ + FluidMath.quartLocalZ(qk) * 4
            applyBiomeToQuart(chunk, state, wx, wy, wz, qk, type)
        }
    }

    private fun readPdc(chunk: Chunk): ChunkFluids? {
        val pdc = chunk.persistentDataContainer
        val cellBytes = pdc.get(PDC_CELLS, PersistentDataType.BYTE_ARRAY)
        val biomeBytes = pdc.get(PDC_BIOMES, PersistentDataType.BYTE_ARRAY)
        if (cellBytes == null && biomeBytes == null) return null

        val state = ChunkFluids(chunk.world, chunk.x, chunk.z)

        if (cellBytes != null && cellBytes.size >= 8) {
            DataInputStream(ByteArrayInputStream(cellBytes)).use { inp ->
                val magic = ByteArray(4)
                inp.readFully(magic)
                if (magic.contentEquals(PDC_MAGIC)) {
                    val count = inp.readInt()
                    repeat(count) {
                        val packed = inp.readLong()
                        val idStr = inp.readUTF()
                        val key = runCatching { Key.key(idStr) }.getOrNull()
                        val type = key?.let { types[it] }
                        if (type != null) {
                            state.cells.put(packed, type)
                        } else {
                            state.dirty = true
                        }
                    }
                } else {
                    // Legacy pre-refactor STRUCTURE_VOID save -> discard cleanly.
                    state.dirty = true
                }
            }
        }

        if (biomeBytes != null && biomeBytes.size >= 8) {
            DataInputStream(ByteArrayInputStream(biomeBytes)).use { inp ->
                val magic = ByteArray(4)
                inp.readFully(magic)
                if (magic.contentEquals(PDC_MAGIC)) {
                    val count = inp.readInt()
                    repeat(count) {
                        val qk = inp.readLong()
                        val bio = inp.readUTF()
                        state.originalBiomes[qk] = bio
                    }
                }
            }
        }

        return state
    }

    private fun writePdc(chunk: Chunk, state: ChunkFluids) {
        val pdc = chunk.persistentDataContainer
        if (state.cells.isEmpty()) {
            pdc.remove(PDC_CELLS)
        } else {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { data ->
                data.write(PDC_MAGIC)
                data.writeInt(state.cells.size)
                val it = state.cells.long2ObjectEntrySet().fastIterator()
                while (it.hasNext()) {
                    val e = it.next()
                    data.writeLong(e.longKey)
                    data.writeUTF(e.value.id.asString())
                }
            }
            pdc.set(PDC_CELLS, PersistentDataType.BYTE_ARRAY, out.toByteArray())
        }

        if (state.originalBiomes.isEmpty()) {
            pdc.remove(PDC_BIOMES)
        } else {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { data ->
                data.write(PDC_MAGIC)
                data.writeInt(state.originalBiomes.size)
                for ([qk, bio] in state.originalBiomes) {
                    data.writeLong(qk)
                    data.writeUTF(bio)
                }
            }
            pdc.set(PDC_BIOMES, PersistentDataType.BYTE_ARRAY, out.toByteArray())
        }
    }
}
