package xyz.xenondevs.nova.registry

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import net.minecraft.core.HolderGetter
import net.minecraft.world.item.Instrument
import org.bukkit.MusicInstrument
import org.bukkit.Sound
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.util.component.adventure.toNMSComponent
import xyz.xenondevs.nova.util.toHolder
import kotlin.time.Duration
import kotlin.time.DurationUnit

internal class InstrumentBuilderImpl(
    override val entry: RegistryEntry.Paper<MusicInstrument>
) : RegistryElementBuilder.Vanilla<MusicInstrument, Instrument>, InstrumentBuilder {
    
    override val tags: Provider<Set<RegistryEntrySet.Paper.Tag<MusicInstrument>>>
        field = mutableProvider(emptySet())
    
    private var sound: RegistryElementHolder.Paper<Sound>? = null
    private var useDuration: Float? = null
    private var range: Float? = null
    private var durabilityDamage: Int = 0
    private var name: Component = Component.translatable("instrument.${entry.key.namespace()}.${entry.key.value()}")
    private var style: Style = Style.empty()
    
    override fun tags(vararg tags: RegistryEntrySet.Paper.Tag<MusicInstrument>) {
        this.tags.set(this.tags.get() + tags)
    }
    
    override fun sound(sound: RegistryElementHolder.Paper<Sound>) {
        this.sound = sound
    }
    
    override fun useDuration(useDuration: Duration) {
        val seconds = useDuration.toDouble(DurationUnit.SECONDS).toFloat()
        require(seconds.isFinite() && seconds >= 0f) { "Use duration must be finite and non-negative, was $useDuration" }
        this.useDuration = seconds
    }
    
    override fun range(range: Float) {
        require(range.isFinite() && range > 0f) { "Range must be finite and positive, was $range" }
        this.range = range
    }
    
    override fun durabilityDamage(durabilityDamage: Int) {
        require(durabilityDamage >= 0) { "Durability damage must be non-negative, was $durabilityDamage" }
        this.durabilityDamage = durabilityDamage
    }
    
    override fun name(name: Component) {
        this.name = name
    }
    
    override fun style(style: Style) {
        this.style = style
    }
    
    override fun build(lookup: HolderGetter.Provider): Instrument {
        val sound = checkNotNull(sound) { "Sound is not defined" }
        val useDuration = checkNotNull(useDuration) { "Use duration is not defined" }
        val range = checkNotNull(range) { "Range is not defined" }
        return Instrument(
            sound.toHolder(lookup),
            useDuration,
            range,
            durabilityDamage,
            name.applyFallbackStyle(style).toNMSComponent()
        )
    }
    
}
