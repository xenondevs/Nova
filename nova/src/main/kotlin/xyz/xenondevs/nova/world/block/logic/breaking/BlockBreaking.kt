package xyz.xenondevs.nova.world.block.logic.breaking

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.CustomModelData.customModelData
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket.AttributeSnapshot
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.block.entity.BlockEntity
import org.bukkit.Axis
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.craftbukkit.block.CraftBlock
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.WorldUnloadEvent
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.commons.provider.provider
import xyz.xenondevs.invui.dsl.itemProvider
import xyz.xenondevs.invui.item.ItemProvider
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockBreak
import xyz.xenondevs.nova.context.intention.ImplicitIntentions
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.PacketListener
import xyz.xenondevs.nova.network.event.clientbound.ClientboundUpdateAttributesPacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener
import xyz.xenondevs.nova.network.send
import xyz.xenondevs.nova.packetentity.packetItemDisplay
import xyz.xenondevs.nova.util.advance
import xyz.xenondevs.nova.util.asBukkitCopy
import xyz.xenondevs.nova.util.axis
import xyz.xenondevs.nova.util.exec
import xyz.xenondevs.nova.util.novaSoundGroup
import xyz.xenondevs.nova.util.particle.item
import xyz.xenondevs.nova.util.particle.particle
import xyz.xenondevs.nova.util.playSound
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.serverPlayer
import xyz.xenondevs.nova.util.toBlock
import xyz.xenondevs.nova.world.block.NovaBlock
import xyz.xenondevs.nova.world.block.NovaBlockStateImpl
import xyz.xenondevs.nova.world.block.NovaTileEntityProxy
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.block.clientsideBlockState
import xyz.xenondevs.nova.world.block.logic.sound.SoundEngine
import xyz.xenondevs.nova.world.item.DefaultBlockOverlays
import java.util.function.Supplier
import net.minecraft.world.item.ItemStack as NmsItemStack
import net.minecraft.world.level.block.state.BlockState as NmsBlockState

internal object BlockBreaking : Listener, PacketListener {
    
    private val displayBreakers = HashMap<Int, DisplayEntityBreakOverlay>()
    
    @InternalInit(stage = PRE_WORLD)
    private fun init() {
        registerEvents()
        registerPacketListener()
    }
    
    fun getDestroyProgress(player: Player): Double? {
        val gameMode = player.serverPlayer.gameMode
        if (!gameMode.isDestroyingBlock)
            return null
        
        val ticksSpent = gameMode.gameTicks - gameMode.destroyProgressStart
        if (ticksSpent < 0)
            return 0.0
        
        val level = player.serverPlayer.level()
        val state = level.getBlockStateIfLoaded(gameMode.destroyPos)
            ?: return null
        
        return (state.getDestroyProgress(player.serverPlayer, level, gameMode.destroyPos) * (ticksSpent + 1))
            .toDouble()
            .coerceIn(0.0, 1.0)
    }
    
    @JvmStatic
    fun handleDestroyBlockProgress(level: ServerLevel, id: Int, pos: BlockPos, progress: Int): Boolean {
        val block = pos.toBlock(level.world)
        val novaBlock = level.getBlockStateIfLoaded(pos)?.block as? NovaBlock
        val isBarrierNova = novaBlock != null && block.clientsideBlockState.blockType == BlockType.BARRIER
        
        if (progress in 0..9 && novaBlock != null) {
            if (!novaBlock.showBreakAnimation) {
                clearOverlay(id)
                sendSelfBreakStage(level, id, pos, -1)
                return true
            }
            if (isBarrierNova) {
                var overlay = displayBreakers[id]
                if (overlay == null || overlay.block != block) {
                    overlay?.stop()
                    overlay = DisplayEntityBreakOverlay(block)
                    displayBreakers[id] = overlay
                }
                overlay.breakStage = progress
                return true
            }
        }
        
        clearOverlay(id)
        sendSelfBreakStage(level, id, pos, if (progress in 0..9) progress else -1)
        return false
    }
    
    private fun clearOverlay(id: Int) {
        displayBreakers.remove(id)?.stop()
    }
    
    private fun sendSelfBreakStage(level: ServerLevel, id: Int, pos: BlockPos, progress: Int) {
        val breaker = level.getEntity(id) as? ServerPlayer ?: return
        breaker.connection.send(ClientboundBlockDestructionPacket(id.inv(), pos, progress))
    }
    
    @JvmStatic
    fun handleBreakTickEffects(player: ServerPlayer, level: ServerLevel, pos: BlockPos, direction: Direction, state: NmsBlockState, ticksSpent: Int) {
        val block = pos.toBlock(level.world)
        val clientsideState = block.clientsideBlockState
        
        val clientsideHitSound = clientsideState.soundGroup.hitSound
        if (ticksSpent % 4 == 0 && clientsideHitSound != null && SoundEngine.overridesSound(clientsideHitSound)) {
            val soundGroup = block.novaSoundGroup
            soundGroup.hitSound?.let { block.playSound(it, SoundCategory.BLOCKS, soundGroup.hitVolume, soundGroup.hitPitch) }
        }
        
        val novaBlock = state.block as? NovaBlock
        if (novaBlock != null && clientsideState.blockType == BlockType.BARRIER) {
            val texture = novaBlock.hitParticles ?: return
            val side = CraftBlock.notchToBlockFace(direction)
            val packet = particle(ParticleTypes.ITEM, block.location.add(0.5, 0.5, 0.5).advance(side, 0.6)) {
                Axis.entries.forEach { if (it != side.axis) offset(it, 0.2) }
                amount(1)
                speed(0f)
                item(texture)
            }
            player.bukkitEntity.send(packet)
        }
    }
    
    @JvmStatic
    fun <T> runWithBreakContext(
        level: ServerLevel,
        pos: BlockPos,
        player: ServerPlayer,
        state: NmsBlockState,
        blockEntity: BlockEntity?,
        nmsTool: NmsItemStack,
        blockDrops: Boolean,
        blockStorageDrops: Boolean,
        action: Supplier<T>
    ): T {
        val bukkitPlayer = player.bukkitEntity
        val tool = nmsTool.takeUnless { it.isEmpty }?.asBukkitCopy()
        val ctxBuilder = Context.intention(BlockBreak)
            .param(BlockBreak.BLOCK, pos.toBlock(level.world))
            .param(BlockBreak.SOURCE_ENTITY, bukkitPlayer)
            .param(BlockBreak.TOOL_ITEM_STACK, tool)
            .param(BlockBreak.HELD_ITEM_STACK, tool)
            .param(BlockBreak.TILE_ENTITY_NOVA, (blockEntity as? NovaTileEntityProxy)?.tileEntity)
            .param(BlockBreak.BLOCK_DROPS, blockDrops)
            .param(BlockBreak.BLOCK_STORAGE_DROPS, blockStorageDrops)
        if (state.block is NovaBlock)
            ctxBuilder.param(BlockBreak.BLOCK_STATE, NovaBlockStateImpl(state))
        return ScopedValue.where(ImplicitIntentions.BLOCK_BREAK, ctxBuilder.build()).exec(action::get)
    }
    
    @PacketHandler
    private fun handleAttributes(event: ClientboundUpdateAttributesPacketEvent) {
        if (event.player.entityId != event.entityId)
            return
        
        event.values = event.values.map {
            if (it.attribute.value() == Attributes.BLOCK_BREAK_SPEED.value())
                AttributeSnapshot(it.attribute, 0.0, emptyList())
            else it
        }
    }
    
    @EventHandler
    private fun handleJoin(event: PlayerJoinEvent) {
        val player = event.player
        player.send(ClientboundUpdateAttributesPacket(player.entityId, listOf(AttributeSnapshot(Attributes.BLOCK_BREAK_SPEED, 0.0, emptyList()))))
    }
    
    @EventHandler(priority = EventPriority.LOWEST)
    private fun handleQuit(event: PlayerQuitEvent) {
        val serverPlayer = event.player.serverPlayer
        val gameMode = serverPlayer.gameMode
        if (gameMode.isDestroyingBlock)
            gameMode.abortDestroyBlock(gameMode.destroyPos, 0)
        clearOverlay(serverPlayer.id)
    }
    
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private fun handleWorldUnload(event: WorldUnloadEvent) {
        displayBreakers.values.removeIf { overlay ->
            if (overlay.block.world == event.world) {
                overlay.stop()
                return@removeIf true
            }
            false
        }
    }
    
}

private class DisplayEntityBreakOverlay(val block: Block) {
    
    private val _breakStage = mutableProvider(-1)
    var breakStage by _breakStage
    
    private val itemDisplay = packetItemDisplay {
        location by block.location.add(.5, .5, .5)
        metadata { itemStack by _breakStage.flatMap { items.getOrNull(it) ?: provider(ItemStack.empty()) } }
    }.apply { spawn() }
    
    fun stop() = itemDisplay.despawn()
    
    companion object {
        private val items = (0..9).map { stage ->
            itemProvider(DefaultBlockOverlays.BREAK_STAGE_OVERLAY) {
                data[DataComponentTypes.CUSTOM_MODEL_DATA] by customModelData().addFloat(stage.toFloat()).build()
            }.map(ItemProvider::get)
        }
    }
    
}
