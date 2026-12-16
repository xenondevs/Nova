package xyz.xenondevs.nova.registry

import org.bukkit.JukeboxSong
import org.bukkit.Sound
import kotlin.time.Duration

/**
 * A builder for [JukeboxSong].
 */
@RegistryElementBuilderDsl
sealed interface JukeboxSongBuilder : NameableBuilder, RegistryEntryBuilder.Paper<JukeboxSong> {
    
    /**
     * Sets the sound played by the jukebox.
     */
    fun sound(sound: RegistryElementHolder.Paper<Sound>)
    
    /**
     * Sets the length of the song (must be finite and positive).
     */
    fun length(length: Duration)
    
    /**
     * Sets the redstone comparator output while this song is playing (0..15). Defaults to `0`.
     */
    fun comparatorOutput(comparatorOutput: Int)
    
}
