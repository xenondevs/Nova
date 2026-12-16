package xyz.xenondevs.nova.registry

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import net.minecraft.core.HolderGetter
import org.bukkit.JukeboxSong
import org.bukkit.Sound
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.util.component.adventure.toNMSComponent
import xyz.xenondevs.nova.util.toHolder
import kotlin.time.Duration
import kotlin.time.DurationUnit
import net.minecraft.world.item.JukeboxSong as MojangJukeboxSong

internal class JukeboxSongBuilderImpl(
    override val entry: RegistryEntry.Paper<JukeboxSong>
) : RegistryElementBuilder.Vanilla<JukeboxSong, MojangJukeboxSong>, JukeboxSongBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<JukeboxSong>>>
        field = mutableProvider(emptySet())
    
    private var sound: RegistryElementHolder.Paper<Sound>? = null
    private var name: Component = Component.translatable("jukebox_song.${entry.key.namespace()}.${entry.key.value()}")
    private var style: Style = Style.empty()
    private var lengthInSeconds: Float? = null
    private var comparatorOutput: Int = 0
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<JukeboxSong>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun sound(sound: RegistryElementHolder.Paper<Sound>) {
        this.sound = sound
    }
    
    override fun name(name: Component) {
        this.name = name
    }
    
    override fun style(style: Style) {
        this.style = style
    }
    
    override fun length(length: Duration) {
        val seconds = length.toDouble(DurationUnit.SECONDS).toFloat()
        require(seconds.isFinite() && seconds > 0f) { "Jukebox song length must be finite and positive, was $length" }
        this.lengthInSeconds = seconds
    }
    
    override fun comparatorOutput(comparatorOutput: Int) {
        require(comparatorOutput in 0..15) { "Comparator output must be between 0 and 15, was $comparatorOutput" }
        this.comparatorOutput = comparatorOutput
    }
    
    override fun build(lookup: HolderGetter.Provider): MojangJukeboxSong {
        val sound = checkNotNull(sound) { "Sound is not defined" }
        val lengthInSeconds = checkNotNull(lengthInSeconds) { "Song length is not defined" }
        return MojangJukeboxSong(
            sound.toHolder(lookup),
            name.applyFallbackStyle(style).toNMSComponent(),
            lengthInSeconds,
            comparatorOutput
        )
    }
    
}
