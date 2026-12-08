package xyz.xenondevs.nova.world.generation

import net.minecraft.core.Holder
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.BlockTags
import net.minecraft.tags.TagKey
import net.minecraft.util.valueproviders.UniformInt
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.VerticalAnchor
import net.minecraft.world.level.levelgen.feature.BlockReplacement
import net.minecraft.world.level.levelgen.feature.OreFeature
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider
import net.minecraft.world.level.levelgen.heightproviders.TrapezoidHeight
import net.minecraft.world.level.levelgen.heightproviders.UniformHeight
import net.minecraft.world.level.levelgen.placement.BiomeFilter
import net.minecraft.world.level.levelgen.placement.CountPlacement
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement
import net.minecraft.world.level.levelgen.placement.InSquarePlacement
import net.minecraft.world.level.levelgen.placement.OffsetPlacement
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import net.minecraft.world.level.levelgen.placement.PlacementModifier
import net.minecraft.world.level.levelgen.placement.RarityFilter
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest
import org.bukkit.block.BlockType
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.util.nmsBlock

/**
 * Ergonomic world generation for custom blocks.
 *
 * In 26.3 vanilla merged `ConfiguredFeature` into `Feature` itself, and Nova's
 * `Registrar` exposes the matching surface (`placedFeature`, `biomeInjection`,
 * `registerFeature`, ...). A Nova block is a real registered block now, so no
 * wrapper state is needed: the block's own default state goes straight into
 * vanilla's `OreFeature` / `SimpleBlockFeature`, and the generation shape,
 * clustering and air-exposure discarding stay vanilla's own code.
 *
 * ## Order of registration
 *
 * Features are built inside `Registrar.placedFeature { }`, which Nova runs just
 * before the placed-feature registry freezes -- after every block has been
 * registered. That is why the block's state can be read there, and why these
 * functions take the block's registry entry rather than a state.
 */
object WorldGen {

    /** The block's default state, for use inside a feature builder. */
    fun state(block: RegistryEntry.Paper<BlockType>): BlockState = block.get().nmsBlock.defaultBlockState()

    /** A rule test matching [block], for use as an ore's replacement target. */
    fun matching(block: RegistryEntry.Paper<BlockType>): RuleTest = BlockMatchTest(block.get().nmsBlock)

    /** Stone-like blocks -- the usual overworld ore target. */
    val STONE_ORE_TARGET: RuleTest = TagMatchTest(BlockTags.STONE_ORE_REPLACEABLES)

    /** Deepslate -- the deep overworld ore target. */
    val DEEPSLATE_ORE_TARGET: RuleTest = TagMatchTest(BlockTags.DEEPSLATE_ORE_REPLACEABLES)

    /** Netherrack, for nether ores. */
    val NETHER_ORE_TARGET: RuleTest = TagMatchTest(BlockTags.BASE_STONE_NETHER)

    /**
     * Registers a custom block as an ore and injects it into [biomes].
     *
     * The numbers mirror how vanilla tunes its own ores:
     *
     * - [veinSize] is the *maximum* blocks in a vein (iron 9, gold 4-8, diamond 8).
     * - [veinsPerChunk] is how many attempts are made per chunk.
     * - [rarity], when set, means "one attempt every N chunks on average".
     * - [minY]/[maxY] are absolute world heights (vanilla `uniform` range).
     * - [discardOnAirExposure] is the chance a vein block is skipped when it
     *   would touch air (0.5 for diamond/gold, 0 for coal/iron).
     *
     * @return the placed feature key, if further injections are wanted.
     */
    @JvmOverloads
    fun registerOre(
        addon: Addon,
        name: String,
        block: RegistryEntry.Paper<BlockType>,
        veinSize: Int,
        veinsPerChunk: Int = 1,
        minY: Int = -64,
        maxY: Int = 64,
        rarity: Int? = null,
        discardOnAirExposure: Float = 0f,
        target: RuleTest = STONE_ORE_TARGET,
        biomes: Array<out TagKey<Biome>> = arrayOf(BiomeTags.OVERWORLD)
    ): ResourceKey<PlacedFeature> {
        require(veinSize > 0) { "veinSize must be positive" }
        require(veinsPerChunk > 0) { "veinsPerChunk must be positive" }
        require(minY <= maxY) { "minY ($minY) must not exceed maxY ($maxY)" }
        require(discardOnAirExposure in 0f..1f) { "discardOnAirExposure must be within 0..1" }

        val placedKey = addon.placedFeature(name) {
            val feature = OreFeature(
                listOf(BlockReplacement(target, state(block))),
                veinSize,
                discardOnAirExposure
            )
            PlacedFeature(
                Holder.direct(feature),
                buildList<PlacementModifier> {
                    // Rarity first: it decides whether the chunk gets any attempt at
                    // all, and only then is the count applied -- vanilla's ordering.
                    rarity?.let { add(RarityFilter.onAverageOnceEvery(it)) }
                    add(CountPlacement.of(veinsPerChunk))
                    add(InSquarePlacement.spread())
                    add(Heights.uniform(minY, maxY))
                    add(BiomeFilter.biome())
                }
            )
        }

        addon.biomeInjection(name) {
            biomes(*biomes)
            features(GenerationStep.Decoration.UNDERGROUND_ORES, placedKey)
        }

        return placedKey
    }

    /**
     * Registers a custom block as a scattered surface patch -- the flower /
     * berry-bush / wild-crop style of generation.
     *
     * [plantsPerChunk] anchor positions per chunk, each jittered by
     * +-[xzSpread] horizontally and +-[ySpread] vertically, snapped onto the
     * motion-blocking heightmap and filtered to the injected biomes.
     *
     * @return the placed feature key, if further injections are wanted.
     */
    @JvmOverloads
    fun registerPatch(
        addon: Addon,
        name: String,
        block: RegistryEntry.Paper<BlockType>,
        plantsPerChunk: Int = 32,
        xzSpread: Int = 6,
        ySpread: Int = 2,
        step: GenerationStep.Decoration = GenerationStep.Decoration.VEGETAL_DECORATION,
        biomes: Array<out TagKey<Biome>> = arrayOf(BiomeTags.OVERWORLD)
    ): ResourceKey<PlacedFeature> {
        require(plantsPerChunk > 0) { "plantsPerChunk must be positive" }
        require(xzSpread >= 0 && ySpread >= 0) { "spread values must not be negative" }

        val placedKey = addon.placedFeature(name) {
            PlacedFeature(
                Holder.direct(SimpleBlockFeature(BlockStateProvider.of(state(block)))),
                listOf(
                    CountPlacement.of(plantsPerChunk),
                    InSquarePlacement.spread(),
                    OffsetPlacement.of(
                        UniformInt.of(-xzSpread, xzSpread),
                        UniformInt.of(-ySpread, ySpread)
                    ),
                    HeightmapPlacement.onHeightmap(Heightmap.Types.MOTION_BLOCKING),
                    BiomeFilter.biome()
                )
            )
        }

        addon.biomeInjection(name) {
            biomes(*biomes)
            features(step, placedKey)
        }

        return placedKey
    }

    /**
     * Injects an already-registered placed feature into [biomes] at [step].
     * [BiomeFilter] must be part of that feature's placement or it leaks into
     * biomes it was never injected into.
     */
    fun inject(addon: Addon, name: String, placed: ResourceKey<PlacedFeature>, step: GenerationStep.Decoration, vararg biomes: TagKey<Biome>) {
        addon.biomeInjection(name) {
            biomes(*biomes)
            features(step, placed)
        }
    }

    /** The biome tags most injections target. */
    object BiomeTags {
        val OVERWORLD: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_OVERWORLD
        val NETHER: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_NETHER
        val END: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_END
        val FOREST: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_FOREST
        val MOUNTAIN: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_MOUNTAIN
        val OCEAN: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_OCEAN
        val JUNGLE: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_JUNGLE
        val TAIGA: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_TAIGA
        val BADLANDS: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_BADLANDS
        val BEACH: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_BEACH
        val RIVER: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_RIVER
        val SAVANNA: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_SAVANNA
        val HILL: TagKey<Biome> = net.minecraft.tags.BiomeTags.IS_HILL
    }

    /** Height-distribution helpers mirroring vanilla ore placement shapes. */
    object Heights {
        /** Flat chance between [min] and [max] — vanilla iron/gold style. */
        fun uniform(min: Int, max: Int): PlacementModifier =
            HeightRangePlacement.of(UniformHeight.of(VerticalAnchor.absolute(min), VerticalAnchor.absolute(max)))

        /**
         * Chance peaks halfway between [min] and [max] — vanilla diamond and
         * emerald style; good when a band should feel concentrated.
         */
        fun triangle(min: Int, max: Int): PlacementModifier =
            HeightRangePlacement.of(TrapezoidHeight.of(VerticalAnchor.absolute(min), VerticalAnchor.absolute(max)))
    }

    /** Convenience aliases for the generation steps addons use most. */
    object Steps {
        val ORES: GenerationStep.Decoration = GenerationStep.Decoration.UNDERGROUND_ORES
        val VEGETATION: GenerationStep.Decoration = GenerationStep.Decoration.VEGETAL_DECORATION
        val SURFACE_STRUCTURES: GenerationStep.Decoration = GenerationStep.Decoration.SURFACE_STRUCTURES
        val UNDERGROUND_DECORATION: GenerationStep.Decoration = GenerationStep.Decoration.UNDERGROUND_DECORATION
        val LOCAL_MODIFICATIONS: GenerationStep.Decoration = GenerationStep.Decoration.LOCAL_MODIFICATIONS
    }
}
