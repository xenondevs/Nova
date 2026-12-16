package xyz.xenondevs.nova.registry

import org.bukkit.MusicInstrument
import org.bukkit.Sound
import kotlin.time.Duration

/**
 * A builder for [MusicInstrument].
 */
@RegistryElementBuilderDsl
sealed interface InstrumentBuilder : NameableBuilder, RegistryEntryBuilder.Paper<MusicInstrument> {
    
    /**
     * Sets the sound played when using the instrument.
     */
    fun sound(sound: RegistryElementHolder.Paper<Sound>)
    
    /**
     * Sets the use duration of the instrument (must be finite and non-negative).
     */
    fun useDuration(useDuration: Duration)
    
    /**
     * Sets the hearing range of the instrument in blocks (must be positive).
     */
    fun range(range: Float)
    
    /**
     * Sets the durability damage applied on each use (must be non-negative). Defaults to `0`.
     */
    fun durabilityDamage(durabilityDamage: Int)
    
}
