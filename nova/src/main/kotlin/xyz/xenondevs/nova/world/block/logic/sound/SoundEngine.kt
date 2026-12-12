package xyz.xenondevs.nova.world.block.logic.sound

import net.minecraft.core.Holder
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.sounds.BlockSoundSet
import org.bukkit.Sound
import org.bukkit.craftbukkit.CraftSound
import org.bukkit.event.Listener
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.PacketListener
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSoundEntityPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSoundPacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.MINECRAFT_SERVER
import xyz.xenondevs.nova.util.REGISTRY_ACCESS
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.take
import xyz.xenondevs.nova.world.block.NovaBlock
import xyz.xenondevs.nova.world.format.WorldDataManager
import java.util.*
import kotlin.jvm.optionals.getOrNull
import kotlin.random.Random
import net.minecraft.world.level.block.state.BlockState as NmsBlockState

internal object SoundEngine : Listener, PacketListener {
    
    @InternalInit(
        stage = PRE_WORLD,
        runAfter = [WorldDataManager::class]
    )
    private fun init() {
        registerEvents()
        registerPacketListener()
    }
    
    fun overridesSound(sound: String): Boolean {
        return sound.removePrefix("minecraft:") in ResourceLookups.soundOverrides
    }
    
    fun overridesSound(sound: Sound): Boolean {
        return overridesSound(CraftSound.bukkitToMinecraft(sound))
    }
    
    fun overridesSound(sound: SoundEvent): Boolean {
        return overridesSound(sound.location.toString())
    }
    
    /**
     * Gets the [BlockSoundSet] of [state], including custom sound groups of Nova blocks.
     */
    @JvmStatic
    fun getSoundSet(state: NmsBlockState): BlockSoundSet =
        (state.block as? NovaBlock)?.getSoundGroup(state)?.nmsSoundSet
            ?: state.sounds.flatMap { REGISTRY_ACCESS.get(it) }.map { it.value() }.orElse(BlockSoundSet.EMPTY)
    
    /**
     * Gets a direct [Holder] of the custom (unregistered) sound group of [state],
     * or `null` if [state] is not a Nova block or uses a registered sound group.
     */
    @JvmStatic
    fun getCustomSoundSetHolder(state: NmsBlockState): Holder<BlockSoundSet>? =
        (state.block as? NovaBlock)?.getSoundGroup(state)?.directHolder
    
    /**
     * Plays the sound selected by [selectSound] from [soundSet] of the block [state] that [entity]
     * interacted with, also sending it to the player itself if the sound of the client-side block state is overridden.
     *
     * Returns the [BlockSoundSet] that vanilla should continue to use, which is [BlockSoundSet.EMPTY]
     * if the sound was handled.
     */
    @JvmStatic
    fun playEntityBlockSound(
        entity: Entity,
        state: NmsBlockState,
        soundSet: BlockSoundSet,
        selectSound: (BlockSoundSet) -> Optional<Holder<SoundEvent>>,
        volumeMultiplier: Float,
        pitchMultiplier: Float
    ): BlockSoundSet {
        if (entity !is Player)
            return soundSet
        
        val sound = selectSound(soundSet).getOrNull()
        if (sound != null) {
            val clientsideState = (state.block as? NovaBlock)?.clientsideBlockStates[state] ?: state
            val oldSound = selectSound(getSoundSet(clientsideState)).getOrNull()
            broadcast(entity, oldSound, sound, soundSet.volume * volumeMultiplier, soundSet.pitch * pitchMultiplier)
        }
        
        return BlockSoundSet.EMPTY
    }
    
    private fun broadcast(entity: Entity, oldSound: Holder<SoundEvent>?, newSound: Holder<SoundEvent>, volume: Float, pitch: Float) {
        val level = entity.level()
        val player = if (oldSound != null && overridesSound(oldSound.value())) null else entity as? Player
        
        level.playSound(
            player,
            entity.x, entity.y, entity.z,
            newSound,
            entity.soundSource,
            volume, pitch
        )
    }
    
    @JvmStatic
    fun broadcastIfOverridden(
        level: Level, x: Double, y: Double, z: Double, radius: Double,
        oldSound: String, newSound: String, volume: Float, pitch: Float, source: SoundSource
    ) {
        if (!overridesSound(oldSound))
            return
        
        MINECRAFT_SERVER.playerList.broadcast(
            null,
            x, y, z,
            radius,
            level.dimension(),
            ClientboundSoundPacket(
                Holder.direct(SoundEvent.createVariableRangeEvent(Identifier.parse(newSound))),
                source,
                x, y, z,
                volume, pitch,
                Random.nextLong()
            )
        )
    }
    
    @PacketHandler
    private fun handleSoundPacket(event: ClientboundSoundPacketEvent) {
        val location = event.sound.unwrap().mapBoth({ it.identifier() }, { it.location }).take()
        if (location.namespace == "minecraft" && location.path in ResourceLookups.soundOverrides) {
            event.sound = getNovaSound(location.path)
        }
    }
    
    @PacketHandler
    private fun handleSoundPacket(event: ClientboundSoundEntityPacketEvent) {
        val location = event.sound.unwrap().mapBoth({ it.identifier() }, { it.location }).take()
        if (location.namespace == "minecraft" && location.path in ResourceLookups.soundOverrides) {
            event.sound = getNovaSound(location.path)
        }
    }
    
    private fun getNovaSound(path: String): Holder<SoundEvent> =
        Holder.direct(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("nova", path)))
    
}