package xyz.xenondevs.nova.registry

import net.minecraft.core.HolderGetter
import net.minecraft.world.entity.animal.wolf.WolfSoundVariant
import org.bukkit.Sound
import org.bukkit.entity.Wolf
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.util.toHolder
import java.util.*

internal class WolfSoundVariantBuilderImpl(
    override val entry: RegistryEntry.Paper<Wolf.SoundVariant>
) : RegistryElementBuilder.Vanilla<Wolf.SoundVariant, WolfSoundVariant>, WolfSoundVariantBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<Wolf.SoundVariant>>>
        field = mutableProvider(emptySet())
    
    private var configureAdultSounds: (WolfSoundSetBuilder.() -> Unit)? = null
    private var configureBabySounds: (WolfSoundSetBuilder.() -> Unit)? = null
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<Wolf.SoundVariant>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    /**
     * Configures the adult wolf sound set.
     */
    override fun adultSounds(adultSounds: WolfSoundSetBuilder.() -> Unit) {
        this.configureAdultSounds = adultSounds
    }
    
    /**
     * Configures the baby wolf sound set.
     *
     * If not specified, the adult sounds are used.
     */
    override fun babySounds(babySounds: WolfSoundSetBuilder.() -> Unit) {
        this.configureBabySounds = babySounds
    }
    
    override fun build(lookup: HolderGetter.Provider): WolfSoundVariant {
        val adultSet = WolfSoundSetBuilder()
            .apply(configureAdultSounds ?: throw IllegalStateException("Adult sounds are not defined"))
            .build(lookup)
        val babySet = configureBabySounds
            ?.let { WolfSoundSetBuilder().apply(it).build(lookup) }
            ?: adultSet
        return WolfSoundVariant(adultSet, babySet)
    }
    
}

@RegistryElementBuilderDsl
class WolfSoundSetBuilder internal constructor() {
    
    private var ambientSound: RegistryElementHolder.Paper<Sound>? = null
    private var deathSound: RegistryElementHolder.Paper<Sound>? = null
    private var growlSound: RegistryElementHolder.Paper<Sound>? = null
    private var hurtSound: RegistryElementHolder.Paper<Sound>? = null
    private var pantSound: RegistryElementHolder.Paper<Sound>? = null
    private var whineSound: RegistryElementHolder.Paper<Sound>? = null
    private var stepSound: RegistryElementHolder.Paper<Sound>? = null
    
    /**
     * Configures the sound played regularly.
     */
    fun ambientSound(ambientSound: RegistryElementHolder.Paper<Sound>) {
        this.ambientSound = ambientSound
    }
    
    /**
     * Configures the sound played when the wolf dies.
     */
    fun deathSound(deathSound: RegistryElementHolder.Paper<Sound>) {
        this.deathSound = deathSound
    }
    
    /**
     * Configures the sound played when the wolf growls.
     */
    fun growlSound(growlSound: RegistryElementHolder.Paper<Sound>) {
        this.growlSound = growlSound
    }
    
    /**
     * Configures the sound played when the wolf gets hurt.
     */
    fun hurtSound(hurtSound: RegistryElementHolder.Paper<Sound>) {
        this.hurtSound = hurtSound
    }
    
    /**
     * Configures the sound played when the wolf pants.
     */
    fun pantSound(pantSound: RegistryElementHolder.Paper<Sound>) {
        this.pantSound = pantSound
    }
    
    /**
     * Configures the sound played when the wolf whines.
     */
    fun whineSound(whineSound: RegistryElementHolder.Paper<Sound>) {
        this.whineSound = whineSound
    }
    
    /**
     * Configures the sound played when the wolf steps.
     */
    fun stepSound(stepSound: RegistryElementHolder.Paper<Sound>) {
        this.stepSound = stepSound
    }
    
    internal fun build(lookup: HolderGetter.Provider) = WolfSoundVariant.WolfSoundSet(
        Optional.ofNullable(ambientSound?.toHolder(lookup)),
        Optional.ofNullable(deathSound?.toHolder(lookup)),
        Optional.ofNullable(growlSound?.toHolder(lookup)),
        Optional.ofNullable(hurtSound?.toHolder(lookup)),
        Optional.ofNullable(pantSound?.toHolder(lookup)),
        Optional.ofNullable(whineSound?.toHolder(lookup)),
        Optional.ofNullable(stepSound?.toHolder(lookup)),
    )
    
}
