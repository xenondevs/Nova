@file:Suppress("UNCHECKED_CAST")

package xyz.xenondevs.nova.network.event

import net.minecraft.network.protocol.Packet
import org.bukkit.entity.Player
import org.bukkit.event.EventPriority
import xyz.xenondevs.nova.network.event.clientbound.ClientboundAddEntityPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundAnimatePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockDestructionPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockEntityDataPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockEventPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockUpdatePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBossEventPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBundleDelimiterPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBundlePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundChunkBatchStartPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundClearDialogPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundClearTitlesPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundCommandsPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundContainerClosePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundContainerSetDataPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundContainerSetSlotPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundEntityEventPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundFinishConfigurationPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundGameEventPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundHelloPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundInitializeBorderPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundKeepAlivePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLevelEventPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLoginCompressionPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLowDiskSpaceWarningPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundMerchantOffersPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundMountScreenOpenPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundMoveEntityPosPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundMoveEntityPosRotPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundMoveEntityRotPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundOpenScreenPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPingPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPlayerAbilitiesPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPlayerCombatEndPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPlayerCombatEnterPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPlayerInfoUpdatePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundPlayerLookAtPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundProjectilePowerPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundResetChatPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundRotateHeadPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSectionBlocksUpdatePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSelectAdvancementsTabPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetBorderCenterPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetBorderLerpSizePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetBorderSizePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetBorderWarningDelayPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetBorderWarningDistancePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetCameraPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetChunkCacheCenterPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetChunkCacheRadiusPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetDisplayObjectivePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetEntityLinkPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetEquipmentPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetExperiencePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetHealthPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetObjectivePacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetPassengersPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetPlayerTeamPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSetTitlesAnimationPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSoundEntityPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundSoundPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundStartConfigurationPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundStopSoundPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundTagQueryPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundTakeItemEntityPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundUpdateAttributesPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundUpdateMobEffectPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundBlockEntityTagQueryPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundClientCommandPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundConfigurationAcknowledgedPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundContainerClosePacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundEntityTagQueryPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundFinishConfigurationPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundJigsawGeneratePacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundKeepAlivePacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundKeyPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundLockDifficultyPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundLoginAcknowledgedPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundMovePlayerPosPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundMovePlayerPosRotPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundMovePlayerRotPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundMovePlayerStatusOnlyPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPaddleBoatPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPingRequestPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPlayerAbilitiesPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPlayerActionPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPlayerCommandPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundPongPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundRecipeBookChangeSettingsPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundRenameItemPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSeenAdvancementsPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSelectTradePacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSetCarriedItemPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSetCommandBlockPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSetCommandMinecartPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSetJigsawBlockPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundSetStructureBlockPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundStatusRequestPacketEvent
import xyz.xenondevs.nova.network.event.serverbound.ServerboundTeleportToEntityPacketEvent
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import net.minecraft.network.PacketListener as MojangPacketListener

private class Listener(
    val instance: PacketListener,
    val handle: MethodHandle,
    val priority: EventPriority,
    val ignoreIfCancelled: Boolean
)

private class EventDispatcher(
    val constructor: (Player?, Packet<*>) -> PacketEvent<Packet<*>>?,
    val listeners: List<Listener>
)

internal object PacketEventManager {
    
    private val LOCK = ReentrantLock()
    
    private val packetClasses = HashMap<Class<out PacketEvent<*>>, Class<out Packet<*>>>()
    private val eventConstructors = HashMap<Class<out Packet<*>>, (Player?, Packet<*>) -> PacketEvent<Packet<*>>?>()
    
    @Volatile
    private var dispatchers: Map<Class<out Packet<*>>, EventDispatcher> = emptyMap()
    
    init {
        // generated events for all record-based packets
        registerGeneratedPacketEvents()
        
        // handwritten events for non-record packets
        registerPlayerEventType(::ClientboundAddEntityPacketEvent)
        registerPlayerEventType(::ClientboundAnimatePacketEvent)
        registerPlayerEventType(::ClientboundBlockDestructionPacketEvent)
        registerPlayerEventType(::ClientboundBlockEntityDataPacketEvent)
        registerPlayerEventType(::ClientboundBlockEventPacketEvent)
        registerPlayerEventType(::ClientboundBlockUpdatePacketEvent)
        registerPlayerEventType(::ClientboundBossEventPacketEvent)
        registerPlayerEventType(::ClientboundBundleDelimiterPacketEvent)
        registerPlayerEventType(::ClientboundBundlePacketEvent)
        registerPlayerEventType(::ClientboundChunkBatchStartPacketEvent)
        registerEventType(::ClientboundClearDialogPacketEvent)
        registerPlayerEventType(::ClientboundClearTitlesPacketEvent)
        registerPlayerEventType(::ClientboundCommandsPacketEvent)
        registerPlayerEventType(::ClientboundContainerClosePacketEvent)
        registerPlayerEventType(::ClientboundContainerSetDataPacketEvent)
        registerPlayerEventType(::ClientboundContainerSetSlotPacketEvent)
        registerPlayerEventType(::ClientboundEntityEventPacketEvent)
        registerEventType(::ClientboundFinishConfigurationPacketEvent)
        registerPlayerEventType(::ClientboundGameEventPacketEvent)
        registerEventType(::ClientboundHelloPacketEvent)
        registerPlayerEventType(::ClientboundInitializeBorderPacketEvent)
        registerEventType(::ClientboundKeepAlivePacketEvent)
        registerPlayerEventType(::ClientboundLevelEventPacketEvent)
        registerEventType(::ClientboundLoginCompressionPacketEvent)
        registerPlayerEventType(::ClientboundLowDiskSpaceWarningPacketEvent)
        registerPlayerEventType(::ClientboundMerchantOffersPacketEvent)
        registerPlayerEventType(::ClientboundMountScreenOpenPacketEvent)
        registerPlayerEventType(::ClientboundMoveEntityPosPacketEvent)
        registerPlayerEventType(::ClientboundMoveEntityPosRotPacketEvent)
        registerPlayerEventType(::ClientboundMoveEntityRotPacketEvent)
        registerPlayerEventType(::ClientboundOpenScreenPacketEvent)
        registerEventType(::ClientboundPingPacketEvent)
        registerPlayerEventType(::ClientboundPlayerAbilitiesPacketEvent)
        registerPlayerEventType(::ClientboundPlayerCombatEndPacketEvent)
        registerPlayerEventType(::ClientboundPlayerCombatEnterPacketEvent)
        registerPlayerEventType(::ClientboundPlayerInfoUpdatePacketEvent)
        registerPlayerEventType(::ClientboundPlayerLookAtPacketEvent)
        registerPlayerEventType(::ClientboundProjectilePowerPacketEvent)
        registerEventType(::ClientboundResetChatPacketEvent)
        registerPlayerEventType(::ClientboundRotateHeadPacketEvent)
        registerPlayerEventType(::ClientboundSectionBlocksUpdatePacketEvent)
        registerPlayerEventType(::ClientboundSelectAdvancementsTabPacketEvent)
        registerPlayerEventType(::ClientboundSetBorderCenterPacketEvent)
        registerPlayerEventType(::ClientboundSetBorderLerpSizePacketEvent)
        registerPlayerEventType(::ClientboundSetBorderSizePacketEvent)
        registerPlayerEventType(::ClientboundSetBorderWarningDelayPacketEvent)
        registerPlayerEventType(::ClientboundSetBorderWarningDistancePacketEvent)
        registerPlayerEventType(::ClientboundSetCameraPacketEvent)
        registerPlayerEventType(::ClientboundSetChunkCacheCenterPacketEvent)
        registerPlayerEventType(::ClientboundSetChunkCacheRadiusPacketEvent)
        registerPlayerEventType(::ClientboundSetDisplayObjectivePacketEvent)
        registerPlayerEventType(::ClientboundSetEntityLinkPacketEvent)
        registerPlayerEventType(::ClientboundSetEquipmentPacketEvent)
        registerPlayerEventType(::ClientboundSetExperiencePacketEvent)
        registerPlayerEventType(::ClientboundSetHealthPacketEvent)
        registerPlayerEventType(::ClientboundSetObjectivePacketEvent)
        registerPlayerEventType(::ClientboundSetPassengersPacketEvent)
        registerPlayerEventType(::ClientboundSetPlayerTeamPacketEvent)
        registerPlayerEventType(::ClientboundSetTitlesAnimationPacketEvent)
        registerPlayerEventType(::ClientboundSoundEntityPacketEvent)
        registerPlayerEventType(::ClientboundSoundPacketEvent)
        registerPlayerEventType(::ClientboundStartConfigurationPacketEvent)
        registerPlayerEventType(::ClientboundStopSoundPacketEvent)
        registerPlayerEventType(::ClientboundTagQueryPacketEvent)
        registerPlayerEventType(::ClientboundTakeItemEntityPacketEvent)
        registerPlayerEventType(::ClientboundUpdateAttributesPacketEvent)
        registerPlayerEventType(::ClientboundUpdateMobEffectPacketEvent)
        registerPlayerEventType(::ServerboundBlockEntityTagQueryPacketEvent)
        registerPlayerEventType(::ServerboundClientCommandPacketEvent)
        registerPlayerEventType(::ServerboundConfigurationAcknowledgedPacketEvent)
        registerPlayerEventType(::ServerboundContainerClosePacketEvent)
        registerPlayerEventType(::ServerboundEntityTagQueryPacketEvent)
        registerEventType(::ServerboundFinishConfigurationPacketEvent)
        registerPlayerEventType(::ServerboundJigsawGeneratePacketEvent)
        registerEventType(::ServerboundKeepAlivePacketEvent)
        registerEventType(::ServerboundKeyPacketEvent)
        registerPlayerEventType(::ServerboundLockDifficultyPacketEvent)
        registerEventType(::ServerboundLoginAcknowledgedPacketEvent)
        registerPlayerEventType(::ServerboundMovePlayerPosPacketEvent)
        registerPlayerEventType(::ServerboundMovePlayerPosRotPacketEvent)
        registerPlayerEventType(::ServerboundMovePlayerRotPacketEvent)
        registerPlayerEventType(::ServerboundMovePlayerStatusOnlyPacketEvent)
        registerPlayerEventType(::ServerboundPaddleBoatPacketEvent)
        registerEventType(::ServerboundPingRequestPacketEvent)
        registerPlayerEventType(::ServerboundPlayerAbilitiesPacketEvent)
        registerPlayerEventType(::ServerboundPlayerActionPacketEvent)
        registerPlayerEventType(::ServerboundPlayerCommandPacketEvent)
        registerEventType(::ServerboundPongPacketEvent)
        registerPlayerEventType(::ServerboundRecipeBookChangeSettingsPacketEvent)
        registerPlayerEventType(::ServerboundRenameItemPacketEvent)
        registerPlayerEventType(::ServerboundSeenAdvancementsPacketEvent)
        registerPlayerEventType(::ServerboundSelectTradePacketEvent)
        registerPlayerEventType(::ServerboundSetCarriedItemPacketEvent)
        registerPlayerEventType(::ServerboundSetCommandBlockPacketEvent)
        registerPlayerEventType(::ServerboundSetCommandMinecartPacketEvent)
        registerPlayerEventType(::ServerboundSetJigsawBlockPacketEvent)
        registerPlayerEventType(::ServerboundSetStructureBlockPacketEvent)
        registerEventType(::ServerboundStatusRequestPacketEvent)
        registerPlayerEventType(::ServerboundTeleportToEntityPacketEvent)
    }
    
    internal inline fun <reified P : Packet<*>, reified E : PacketEvent<P>> registerEventType(noinline constructor: (P) -> E) {
        packetClasses[E::class.java] = P::class.java
        eventConstructors[P::class.java] = { _, packet -> constructor(packet as P) as PacketEvent<Packet<*>> }
    }
    
    internal inline fun <reified P : Packet<*>, reified E : PlayerPacketEvent<P>> registerPlayerEventType(noinline constructor: (Player, P) -> E) {
        packetClasses[E::class.java] = P::class.java
        eventConstructors[P::class.java] = { player, packet ->
            if (player != null)
                constructor(player, packet as P) as PacketEvent<Packet<*>>
            else null
        }
    }
    
    fun <T : MojangPacketListener, P : Packet<in T>> createAndCallEvent(player: Player?, packet: P): PacketEvent<P>? {
        val (constructor, listeners) = dispatchers[packet.javaClass]
            ?: return null
        val event = constructor(player, packet)
            ?: return null
        callEvent(event, listeners)
        return event as PacketEvent<P>
    }
    
    private fun callEvent(event: PacketEvent<*>, eventListeners: List<Listener>) {
        for ((handle, ignoreIfCancelled) in eventListeners) {
            if (!ignoreIfCancelled || !event.isCancelled) {
                try {
                    handle.invokeExact(event)
                } catch (t: Throwable) {
                    t.printStackTrace()
                }
            }
        }
    }
    
    fun registerListener(listener: PacketListener): Unit = LOCK.withLock {
        val newDispatchers = HashMap(dispatchers)
        
        for (method in listener::class.java.declaredMethods) {
            if (method.parameterCount != 1)
                continue
            val annotation = method.getAnnotation(PacketHandler::class.java)
                ?: continue
            val packetClass = packetClasses[method.parameterTypes[0]]
                ?: continue
            val constructor = eventConstructors[packetClass]
                ?: continue
            
            method.isAccessible = true
            
            val listeners = newDispatchers[packetClass]?.listeners?.toMutableList() ?: ArrayList()
            listeners += Listener(
                listener,
                MethodHandles.lookup()
                    .unreflect(method)
                    .bindTo(listener)
                    .asType(MethodType.methodType(Void.TYPE, PacketEvent::class.java)),
                annotation.priority,
                annotation.ignoreIfCancelled
            )
            listeners.sortBy { it.priority }
            
            newDispatchers[packetClass] = EventDispatcher(constructor, listeners)
        }
        
        dispatchers = newDispatchers
    }
    
    fun unregisterListener(listener: PacketListener): Unit = LOCK.withLock {
        val newDispatchers = HashMap.newHashMap<Class<out Packet<*>>, EventDispatcher>(dispatchers.size)
        for ([packetClass, dispatcher] in dispatchers) {
            val remaining = dispatcher.listeners.filterNot { it.instance === listener }
            if (remaining.isNotEmpty())
                newDispatchers[packetClass] = EventDispatcher(dispatcher.constructor, remaining)
        }
        dispatchers = newDispatchers
    }
    
}
