@file:Suppress("unused", "MemberVisibilityCanBePrivate")

package xyz.xenondevs.nova.world.block.sound

import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.sounds.SoundEvent
import net.minecraft.world.level.block.sounds.BlockSoundSet
import net.minecraft.world.level.block.sounds.BlockSoundSets
import org.bukkit.Location
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.craftbukkit.CraftSound
import org.bukkit.craftbukkit.CraftSoundGroup
import xyz.xenondevs.nova.util.REGISTRY_ACCESS
import xyz.xenondevs.nova.util.center
import xyz.xenondevs.nova.util.getValueOrThrow
import java.util.*
import kotlin.jvm.optionals.getOrNull
import org.bukkit.SoundGroup as BukkitSoundGroup

// TODO: Migrate to Bukkit's SoundGroup once Paper supports inlined sounds properly (https://github.com/PaperMC/Paper/pull/14152)
// TODO: Allow registering custom sound groups in the block_sound_set registry once Paper exposes a registry key for it

/**
 * Groups block break-, step-, place-, hit-, and fall sounds.
 *
 * A sound group is either a reference to an entry of the data-driven `minecraft:block_sound_set` registry
 * (such as the vanilla sound groups in the companion object), whose values are resolved lazily,
 * or a custom sound group that is not registered.
 */
class SoundGroup private constructor(
    internal val key: ResourceKey<BlockSoundSet>?,
    private val directSoundSet: BlockSoundSet?
) {
    
    /**
     * A [Holder] of the underlying [BlockSoundSet] if this sound group is not registered, otherwise `null`.
     */
    internal val directHolder: Holder<BlockSoundSet>? = directSoundSet?.let(Holder<BlockSoundSet>::direct)
    
    /**
     * The underlying [BlockSoundSet], resolved from the registry if this sound group is registered.
     */
    internal val nmsSoundSet: BlockSoundSet
        get() = directSoundSet ?: REGISTRY_ACCESS.getValueOrThrow(key!!)
    
    internal constructor(key: ResourceKey<BlockSoundSet>) : this(key, null)
    
    internal constructor(soundSet: BlockSoundSet) : this(null, soundSet)
    
    /**
     * Creates a sound group with the given base [volume] and [pitch] using
     * the sounds under [breakSound], [stepSound], [placeSound], [hitSound], and [fallSound].
     */
    constructor(
        volume: Float,
        pitch: Float,
        breakSound: String?,
        stepSound: String?,
        placeSound: String?,
        hitSound: String?,
        fallSound: String?
    ) : this(BlockSoundSet(
        volume,
        pitch,
        soundEventHolder(breakSound),
        soundEventHolder(stepSound),
        soundEventHolder(placeSound),
        soundEventHolder(hitSound),
        soundEventHolder(fallSound)
    ))
    
    /**
     * The base volume of this sound group.
     */
    val volume: Float
        get() = nmsSoundSet.volume
    
    /**
     * The base pitch of this sound group.
     */
    val pitch: Float
        get() = nmsSoundSet.pitch
    
    /**
     * The sound played when the block is broken, or `null` if there is none.
     */
    val breakSound: String?
        get() = nmsSoundSet.breakSound.toSoundName()
    
    /**
     * The sound played when stepping on the block, or `null` if there is none.
     */
    val stepSound: String?
        get() = nmsSoundSet.stepSound.toSoundName()
    
    /**
     * The sound played when the block is placed, or `null` if there is none.
     */
    val placeSound: String?
        get() = nmsSoundSet.placeSound.toSoundName()
    
    /**
     * The sound played while the block is being broken, or `null` if there is none.
     */
    val hitSound: String?
        get() = nmsSoundSet.hitSound.toSoundName()
    
    /**
     * The sound played when an entity lands on the block, or `null` if there is none.
     */
    val fallSound: String?
        get() = nmsSoundSet.fallSound.toSoundName()
    
    val breakVolume: Float
        get() = (volume + 1f) / 2f
    val breakPitch: Float
        get() = pitch * 0.8f
    val stepVolume: Float
        get() = volume * 0.15f
    val stepPitch: Float
        get() = pitch
    val placeVolume: Float
        get() = (volume + 1f) / 2f
    val placePitch: Float
        get() = pitch * 0.8f
    val hitVolume: Float
        get() = (volume + 1f) / 8f
    val hitPitch: Float
        get() = pitch * 0.5f
    val fallVolume: Float
        get() = volume * 0.5f
    val fallPitch: Float
        get() = pitch * 0.75f
    
    fun playBreakSound(block: Block) {
        playBreakSound(block.center)
    }
    
    fun playBreakSound(location: Location) {
        playSound(location, breakSound, breakVolume, breakPitch)
    }
    
    fun playStepSound(block: Block) {
        playStepSound(block.center)
    }
    
    fun playStepSound(location: Location) {
        playSound(location, stepSound, stepVolume, stepPitch)
    }
    
    fun playPlaceSound(block: Block) {
        playPlaceSound(block.center)
    }
    
    fun playPlaceSound(location: Location) {
        playSound(location, placeSound, placeVolume, placePitch)
    }
    
    fun playHitSound(block: Block) {
        playHitSound(block.center)
    }
    
    fun playHitSound(location: Location) {
        playSound(location, hitSound, hitVolume, hitPitch)
    }
    
    fun playFallSound(block: Block) {
        playFallSound(block.center)
    }
    
    fun playFallSound(location: Location) {
        playSound(location, fallSound, fallVolume, fallPitch)
    }
    
    private fun playSound(location: Location, sound: String?, volume: Float, pitch: Float) {
        if (sound == null)
            return
        location.world!!.playSound(location, sound, SoundCategory.BLOCKS, volume, pitch)
    }
    
    override fun equals(other: Any?): Boolean =
        other is SoundGroup && key == other.key && directSoundSet == other.directSoundSet
    
    override fun hashCode(): Int = Objects.hash(key, directSoundSet)
    
    override fun toString(): String = key?.identifier()?.toString() ?: directSoundSet.toString()
    
    companion object {
        
        /**
         * A sound group without any sounds.
         */
        val EMPTY: SoundGroup = SoundGroup(BlockSoundSet.EMPTY)
        
        //<editor-fold desc="vanilla sound groups", defaultstate="collapsed">
        val WOOD: SoundGroup = SoundGroup(BlockSoundSets.WOOD)
        val GRAVEL: SoundGroup = SoundGroup(BlockSoundSets.GRAVEL)
        val GRASS: SoundGroup = SoundGroup(BlockSoundSets.GRASS)
        val LILY_PAD: SoundGroup = SoundGroup(BlockSoundSets.LILY_PAD)
        val STONE: SoundGroup = SoundGroup(BlockSoundSets.STONE)
        val METAL: SoundGroup = SoundGroup(BlockSoundSets.METAL)
        val GLASS: SoundGroup = SoundGroup(BlockSoundSets.GLASS)
        val WOOL: SoundGroup = SoundGroup(BlockSoundSets.WOOL)
        val FIRE: SoundGroup = SoundGroup(BlockSoundSets.FIRE)
        val SAND: SoundGroup = SoundGroup(BlockSoundSets.SAND)
        val SNOW: SoundGroup = SoundGroup(BlockSoundSets.SNOW)
        val POWDER_SNOW: SoundGroup = SoundGroup(BlockSoundSets.POWDER_SNOW)
        val LADDER: SoundGroup = SoundGroup(BlockSoundSets.LADDER)
        val ANVIL: SoundGroup = SoundGroup(BlockSoundSets.ANVIL)
        val SLIME_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.SLIME_BLOCK)
        val HONEY_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.HONEY_BLOCK)
        val WET_GRASS: SoundGroup = SoundGroup(BlockSoundSets.WET_GRASS)
        val CORAL_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.CORAL_BLOCK)
        val BAMBOO: SoundGroup = SoundGroup(BlockSoundSets.BAMBOO)
        val BAMBOO_SAPLING: SoundGroup = SoundGroup(BlockSoundSets.BAMBOO_SAPLING)
        val SCAFFOLDING: SoundGroup = SoundGroup(BlockSoundSets.SCAFFOLDING)
        val SWEET_BERRY_BUSH: SoundGroup = SoundGroup(BlockSoundSets.SWEET_BERRY_BUSH)
        val CROP: SoundGroup = SoundGroup(BlockSoundSets.CROP)
        val HARD_CROP: SoundGroup = SoundGroup(BlockSoundSets.HARD_CROP)
        val VINE: SoundGroup = SoundGroup(BlockSoundSets.VINE)
        val NETHER_WART: SoundGroup = SoundGroup(BlockSoundSets.NETHER_WART)
        val LANTERN: SoundGroup = SoundGroup(BlockSoundSets.LANTERN)
        val STEM: SoundGroup = SoundGroup(BlockSoundSets.STEM)
        val NYLIUM: SoundGroup = SoundGroup(BlockSoundSets.NYLIUM)
        val FUNGUS: SoundGroup = SoundGroup(BlockSoundSets.FUNGUS)
        val ROOTS: SoundGroup = SoundGroup(BlockSoundSets.ROOTS)
        val SHROOMLIGHT: SoundGroup = SoundGroup(BlockSoundSets.SHROOMLIGHT)
        val WEEPING_VINES: SoundGroup = SoundGroup(BlockSoundSets.WEEPING_VINES)
        val SOUL_SAND: SoundGroup = SoundGroup(BlockSoundSets.SOUL_SAND)
        val SOUL_SOIL: SoundGroup = SoundGroup(BlockSoundSets.SOUL_SOIL)
        val BASALT: SoundGroup = SoundGroup(BlockSoundSets.BASALT)
        val WART_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.WART_BLOCK)
        val NETHERRACK: SoundGroup = SoundGroup(BlockSoundSets.NETHERRACK)
        val NETHER_BRICKS: SoundGroup = SoundGroup(BlockSoundSets.NETHER_BRICKS)
        val NETHER_SPROUTS: SoundGroup = SoundGroup(BlockSoundSets.NETHER_SPROUTS)
        val NETHER_ORE: SoundGroup = SoundGroup(BlockSoundSets.NETHER_ORE)
        val BONE_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.BONE_BLOCK)
        val NETHERITE_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.NETHERITE_BLOCK)
        val ANCIENT_DEBRIS: SoundGroup = SoundGroup(BlockSoundSets.ANCIENT_DEBRIS)
        val LODESTONE: SoundGroup = SoundGroup(BlockSoundSets.LODESTONE)
        val CHAIN: SoundGroup = SoundGroup(BlockSoundSets.CHAIN)
        val NETHER_GOLD_ORE: SoundGroup = SoundGroup(BlockSoundSets.NETHER_GOLD_ORE)
        val GILDED_BLACKSTONE: SoundGroup = SoundGroup(BlockSoundSets.GILDED_BLACKSTONE)
        val CANDLE: SoundGroup = SoundGroup(BlockSoundSets.CANDLE)
        val AMETHYST_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.AMETHYST_BLOCK)
        val AMETHYST_CLUSTER: SoundGroup = SoundGroup(BlockSoundSets.AMETHYST_CLUSTER)
        val SMALL_AMETHYST_BUD: SoundGroup = SoundGroup(BlockSoundSets.SMALL_AMETHYST_BUD)
        val MEDIUM_AMETHYST_BUD: SoundGroup = SoundGroup(BlockSoundSets.MEDIUM_AMETHYST_BUD)
        val LARGE_AMETHYST_BUD: SoundGroup = SoundGroup(BlockSoundSets.LARGE_AMETHYST_BUD)
        val TUFF: SoundGroup = SoundGroup(BlockSoundSets.TUFF)
        val TUFF_BRICKS: SoundGroup = SoundGroup(BlockSoundSets.TUFF_BRICKS)
        val POLISHED_TUFF: SoundGroup = SoundGroup(BlockSoundSets.POLISHED_TUFF)
        val CALCITE: SoundGroup = SoundGroup(BlockSoundSets.CALCITE)
        val DRIPSTONE_BLOCK: SoundGroup = SoundGroup(BlockSoundSets.DRIPSTONE_BLOCK)
        val POINTED_DRIPSTONE: SoundGroup = SoundGroup(BlockSoundSets.POINTED_DRIPSTONE)
        val COPPER: SoundGroup = SoundGroup(BlockSoundSets.COPPER)
        val COPPER_BULB: SoundGroup = SoundGroup(BlockSoundSets.COPPER_BULB)
        val COPPER_GRATE: SoundGroup = SoundGroup(BlockSoundSets.COPPER_GRATE)
        val COPPER_GOLEM_STATUE: SoundGroup = SoundGroup(BlockSoundSets.COPPER_GOLEM_STATUE)
        val CAVE_VINES: SoundGroup = SoundGroup(BlockSoundSets.CAVE_VINES)
        val SPORE_BLOSSOM: SoundGroup = SoundGroup(BlockSoundSets.SPORE_BLOSSOM)
        val CACTUS_FLOWER: SoundGroup = SoundGroup(BlockSoundSets.CACTUS_FLOWER)
        val AZALEA: SoundGroup = SoundGroup(BlockSoundSets.AZALEA)
        val FLOWERING_AZALEA: SoundGroup = SoundGroup(BlockSoundSets.FLOWERING_AZALEA)
        val MOSS_CARPET: SoundGroup = SoundGroup(BlockSoundSets.MOSS_CARPET)
        val PINK_PETALS: SoundGroup = SoundGroup(BlockSoundSets.PINK_PETALS)
        val LEAF_LITTER: SoundGroup = SoundGroup(BlockSoundSets.LEAF_LITTER)
        val MOSS: SoundGroup = SoundGroup(BlockSoundSets.MOSS)
        val BIG_DRIPLEAF: SoundGroup = SoundGroup(BlockSoundSets.BIG_DRIPLEAF)
        val SMALL_DRIPLEAF: SoundGroup = SoundGroup(BlockSoundSets.SMALL_DRIPLEAF)
        val ROOTED_DIRT: SoundGroup = SoundGroup(BlockSoundSets.ROOTED_DIRT)
        val HANGING_ROOTS: SoundGroup = SoundGroup(BlockSoundSets.HANGING_ROOTS)
        val AZALEA_LEAVES: SoundGroup = SoundGroup(BlockSoundSets.AZALEA_LEAVES)
        val SCULK_SENSOR: SoundGroup = SoundGroup(BlockSoundSets.SCULK_SENSOR)
        val SCULK_CATALYST: SoundGroup = SoundGroup(BlockSoundSets.SCULK_CATALYST)
        val SCULK: SoundGroup = SoundGroup(BlockSoundSets.SCULK)
        val SCULK_VEIN: SoundGroup = SoundGroup(BlockSoundSets.SCULK_VEIN)
        val SCULK_SHRIEKER: SoundGroup = SoundGroup(BlockSoundSets.SCULK_SHRIEKER)
        val GLOW_LICHEN: SoundGroup = SoundGroup(BlockSoundSets.GLOW_LICHEN)
        val DEEPSLATE: SoundGroup = SoundGroup(BlockSoundSets.DEEPSLATE)
        val DEEPSLATE_BRICKS: SoundGroup = SoundGroup(BlockSoundSets.DEEPSLATE_BRICKS)
        val DEEPSLATE_TILES: SoundGroup = SoundGroup(BlockSoundSets.DEEPSLATE_TILES)
        val POLISHED_DEEPSLATE: SoundGroup = SoundGroup(BlockSoundSets.POLISHED_DEEPSLATE)
        val FROGLIGHT: SoundGroup = SoundGroup(BlockSoundSets.FROGLIGHT)
        val FROGSPAWN: SoundGroup = SoundGroup(BlockSoundSets.FROGSPAWN)
        val MANGROVE_ROOTS: SoundGroup = SoundGroup(BlockSoundSets.MANGROVE_ROOTS)
        val MUDDY_MANGROVE_ROOTS: SoundGroup = SoundGroup(BlockSoundSets.MUDDY_MANGROVE_ROOTS)
        val MUD: SoundGroup = SoundGroup(BlockSoundSets.MUD)
        val MUD_BRICKS: SoundGroup = SoundGroup(BlockSoundSets.MUD_BRICKS)
        val PACKED_MUD: SoundGroup = SoundGroup(BlockSoundSets.PACKED_MUD)
        val HANGING_SIGN: SoundGroup = SoundGroup(BlockSoundSets.HANGING_SIGN)
        val NETHER_WOOD_HANGING_SIGN: SoundGroup = SoundGroup(BlockSoundSets.NETHER_WOOD_HANGING_SIGN)
        val BAMBOO_WOOD_HANGING_SIGN: SoundGroup = SoundGroup(BlockSoundSets.BAMBOO_WOOD_HANGING_SIGN)
        val BAMBOO_WOOD: SoundGroup = SoundGroup(BlockSoundSets.BAMBOO_WOOD)
        val NETHER_WOOD: SoundGroup = SoundGroup(BlockSoundSets.NETHER_WOOD)
        val CHERRY_WOOD: SoundGroup = SoundGroup(BlockSoundSets.CHERRY_WOOD)
        val CHERRY_SAPLING: SoundGroup = SoundGroup(BlockSoundSets.CHERRY_SAPLING)
        val CHERRY_LEAVES: SoundGroup = SoundGroup(BlockSoundSets.CHERRY_LEAVES)
        val CHERRY_WOOD_HANGING_SIGN: SoundGroup = SoundGroup(BlockSoundSets.CHERRY_WOOD_HANGING_SIGN)
        val CHISELED_BOOKSHELF: SoundGroup = SoundGroup(BlockSoundSets.CHISELED_BOOKSHELF)
        val SHELF: SoundGroup = SoundGroup(BlockSoundSets.SHELF)
        val SUSPICIOUS_SAND: SoundGroup = SoundGroup(BlockSoundSets.SUSPICIOUS_SAND)
        val SUSPICIOUS_GRAVEL: SoundGroup = SoundGroup(BlockSoundSets.SUSPICIOUS_GRAVEL)
        val DECORATED_POT: SoundGroup = SoundGroup(BlockSoundSets.DECORATED_POT)
        val DECORATED_POT_CRACKED: SoundGroup = SoundGroup(BlockSoundSets.DECORATED_POT_CRACKED)
        val TRIAL_SPAWNER: SoundGroup = SoundGroup(BlockSoundSets.TRIAL_SPAWNER)
        val SPONGE: SoundGroup = SoundGroup(BlockSoundSets.SPONGE)
        val WET_SPONGE: SoundGroup = SoundGroup(BlockSoundSets.WET_SPONGE)
        val VAULT: SoundGroup = SoundGroup(BlockSoundSets.VAULT)
        val CREAKING_HEART: SoundGroup = SoundGroup(BlockSoundSets.CREAKING_HEART)
        val HEAVY_CORE: SoundGroup = SoundGroup(BlockSoundSets.HEAVY_CORE)
        val COBWEB: SoundGroup = SoundGroup(BlockSoundSets.COBWEB)
        val SPAWNER: SoundGroup = SoundGroup(BlockSoundSets.SPAWNER)
        val RESIN: SoundGroup = SoundGroup(BlockSoundSets.RESIN)
        val RESIN_BRICKS: SoundGroup = SoundGroup(BlockSoundSets.RESIN_BRICKS)
        val IRON: SoundGroup = SoundGroup(BlockSoundSets.IRON)
        val DRIED_GHAST: SoundGroup = SoundGroup(BlockSoundSets.DRIED_GHAST)
        val SULFUR: SoundGroup = SoundGroup(BlockSoundSets.SULFUR)
        val POTENT_SULFUR: SoundGroup = SoundGroup(BlockSoundSets.POTENT_SULFUR)
        val SULFUR_SPIKE: SoundGroup = SoundGroup(BlockSoundSets.SULFUR_SPIKE)
        val CINNABAR: SoundGroup = SoundGroup(BlockSoundSets.CINNABAR)
        val SHELF_MUSHROOM: SoundGroup = SoundGroup(BlockSoundSets.SHELF_MUSHROOM)
        val POPLAR_LEAVES: SoundGroup = SoundGroup(BlockSoundSets.POPLAR_LEAVES)
        val STRAW_BED: SoundGroup = SoundGroup(BlockSoundSets.STRAW_BED)
        val RED_SHRUB: SoundGroup = SoundGroup(BlockSoundSets.RED_SHRUB)
        val ICE: SoundGroup = SoundGroup(BlockSoundSets.ICE)
        val BLUE_ICE: SoundGroup = SoundGroup(BlockSoundSets.BLUE_ICE)
        val BRITTLE_ICE: SoundGroup = SoundGroup(BlockSoundSets.BRITTLE_ICE)
        val FROSTED_ICE: SoundGroup = SoundGroup(BlockSoundSets.FROSTED_ICE)
        val PACKED_ICE: SoundGroup = SoundGroup(BlockSoundSets.PACKED_ICE)
        val ICE_CRYSTAL: SoundGroup = SoundGroup(BlockSoundSets.ICE_CRYSTAL)
        val ICICLE: SoundGroup = SoundGroup(BlockSoundSets.ICICLE)
        val CHISELED_SOULSHALE: SoundGroup = SoundGroup(BlockSoundSets.CHISELED_SOULSHALE)
        //</editor-fold>
        
        /**
         * Creates a [SoundGroup] equivalent to [soundGroup].
         */
        fun from(soundGroup: BukkitSoundGroup): SoundGroup {
            if (soundGroup is CraftSoundGroup) {
                val key = REGISTRY_ACCESS.lookupOrThrow(Registries.BLOCK_SOUND_SET).getResourceKey(soundGroup.set).getOrNull()
                return if (key != null) SoundGroup(key) else SoundGroup(soundGroup.set)
            }
            
            return SoundGroup(BlockSoundSet(
                soundGroup.volume,
                soundGroup.pitch,
                Optional.ofNullable(soundGroup.breakSound).map(CraftSound::bukkitToMinecraftHolder),
                Optional.ofNullable(soundGroup.stepSound).map(CraftSound::bukkitToMinecraftHolder),
                Optional.ofNullable(soundGroup.placeSound).map(CraftSound::bukkitToMinecraftHolder),
                Optional.ofNullable(soundGroup.hitSound).map(CraftSound::bukkitToMinecraftHolder),
                Optional.ofNullable(soundGroup.fallSound).map(CraftSound::bukkitToMinecraftHolder)
            ))
        }
        
        private fun soundEventHolder(sound: String?): Optional<Holder<SoundEvent>> =
            Optional.ofNullable(sound).map { Holder.direct(SoundEvent.createVariableRangeEvent(Identifier.parse(it))) }
        
        private fun Optional<Holder<SoundEvent>>.toSoundName(): String? =
            map { it.value().location.toString() }.orElse(null)
        
    }
    
}
