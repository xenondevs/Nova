package xyz.xenondevs.nova.world.block

import ca.spottedleaf.moonrise.patches.chunk_system.scheduling.NewChunkHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.Containers
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import org.bukkit.block.Block
import org.bukkit.block.BlockType
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.inventory.ItemType
import org.bukkit.persistence.PersistentDataType
import xyz.xenondevs.cbf.Cbf
import xyz.xenondevs.cbf.Compound
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.nova.config.ConfigProvider
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.BlockBreak
import xyz.xenondevs.nova.context.intention.BlockPlace
import xyz.xenondevs.nova.context.intention.ImplicitIntentions
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.registry.FlammableSettings
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.resources.builder.layout.block.BlockSelectorScope
import xyz.xenondevs.nova.util.bukkitBlockData
import xyz.xenondevs.nova.util.getOrNull
import xyz.xenondevs.nova.util.levelChunk
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.toBlock
import xyz.xenondevs.nova.util.unwrap
import xyz.xenondevs.nova.world.block.behavior.BlockBehavior
import xyz.xenondevs.nova.world.block.sound.SoundGroup
import xyz.xenondevs.nova.world.block.state.property.BlockStateProperty
import xyz.xenondevs.nova.world.block.tileentity.TileEntity
import java.lang.invoke.MethodHandles
import java.lang.invoke.VarHandle
import xyz.xenondevs.nova.LOGGER as NOVA_LOGGER

typealias TileEntityConstructor = ((Block, NovaBlockState, Compound) -> TileEntity)

private val COROUTINE_SUPERVISOR: VarHandle = MethodHandles.lookup()
    .findVarHandle(NewChunkHolder::class.java, $$"nova$coroutineSupervisor", Any::class.java)

internal val NewChunkHolder.coroutineSupervisor: Job?
    get() = COROUTINE_SUPERVISOR.get(this) as Job?

internal class NovaTileEntityBlock(
    entry: RegistryEntry.Paper<BlockType>,
    name: Provider<Component>,
    style: Provider<Style>,
    behaviors: Provider<List<BlockBehavior>>,
    stateProperties: List<BlockStateProperty<*>>,
    item: Provider<RegistryEntry.Paper<ItemType>?>,
    config: Provider<ConfigProvider>,
    properties: Provider<Properties>,
    flammable: Provider<FlammableSettings>,
    selectFluidFlowMode: Provider<BlockSelectorScope.() -> FluidFlowMode>,
    selectSoundGroup: Provider<BlockSelectorScope.() -> SoundGroup>,
    hitParticles: Provider<ItemType?>,
    breakParticles: Provider<BlockType?>,
    showBreakAnimation: Provider<Boolean>,
    val tileEntityConstructor: TileEntityConstructor,
    val tickrate: Provider<Int>
) : NovaBlock(
    entry,
    name,
    style,
    behaviors,
    stateProperties,
    item,
    config,
    properties,
    flammable,
    selectFluidFlowMode,
    selectSoundGroup,
    hitParticles,
    breakParticles,
    showBreakAnimation
), EntityBlock {
    
    lateinit var blockEntityType: BlockEntityType<NovaTileEntityProxy>
    
    fun nmsHandlePlace(
        nmsBlockState: BlockState,
        nmsLevel: Level,
        nmsPos: BlockPos,
        nmsOldBlockState: BlockState,
        tileEntityProxy: NovaTileEntityProxy?
    ) {
        val block = nmsPos.toBlock(nmsLevel.world)
        val blockState = NovaBlockStateImpl(nmsBlockState)
        val ctx = ImplicitIntentions.BLOCK_PLACE.getOrNull()
            ?: Context.intention(BlockPlace)
                .param(BlockPlace.BLOCK, block)
                .param(BlockPlace.BLOCK_STATE, blockState)
                .param(BlockPlace.PREVIOUS_BLOCK_STATE, nmsOldBlockState.bukkitBlockData)
                .build()
        
        runSafely("handle tile entity place") {
            tileEntityProxy?.tileEntity?.handlePlace(ctx)
        }
        handlePlace(block, blockState, ctx)
    }
    
    fun nmsHandleBreak(
        nmsBlockState: BlockState,
        nmsLevel: Level,
        nmsPos: BlockPos,
        nmsNewBlockState: BlockState, // TODO: expose this or not?
        tileEntityProxy: NovaTileEntityProxy?
    ) {
        val block = nmsPos.toBlock(nmsLevel.world)
        val blockState = NovaBlockStateImpl(nmsBlockState)
        val tileEntity = tileEntityProxy?.tileEntity
        
        // TODO: also look for block place implicit intention as that can cause replacement -> break
        val ctx = ImplicitIntentions.BLOCK_BREAK.getOrNull()?.takeIf { it[BlockBreak.BLOCK] == block }
            ?: Context.intention(BlockBreak)
                .param(BlockBreak.BLOCK, block)
                .param(BlockBreak.BLOCK_STATE, blockState)
                .param(BlockBreak.TILE_ENTITY_NOVA, tileEntity)
                .build()
        
        handleBreak(block, blockState, ctx)
        runSafely("handle tile entity break") {
            tileEntity?.handleBreak(ctx)
        }
    }
    
    @Suppress("UNCHECKED_CAST")
    override fun <T : BlockEntity> getTicker(level: Level, blockState: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T> =
        NovaTileEntityTicker as BlockEntityTicker<T>
    
    override fun newBlockEntity(worldPosition: BlockPos, blockState: BlockState) =
        blockEntityType.create(worldPosition, blockState)
    
}

private object NovaTileEntityTicker : BlockEntityTicker<NovaTileEntityProxy> {
    
    override fun tick(level: Level, pos: BlockPos, state: BlockState, entity: NovaTileEntityProxy) {
        entity.tick(level, pos, state, entity)
        entity.setChanged()
    }
    
}

internal class NovaTileEntityProxy(
    private val block: NovaTileEntityBlock,
    worldPosition: BlockPos,
    blockState: BlockState
) : BlockEntity(block.blockEntityType, worldPosition, blockState), BlockEntityTicker<NovaTileEntityProxy> {
    
    private val tickOffset = Math.floorMod(worldPosition.hashCode(), 20)
    
    val data = Compound()
    var tileEntity: TileEntity? = null
        private set
    
    init {
        val ctx = ImplicitIntentions.BLOCK_PLACE.getOrNull()
        if (ctx != null) {
            val persistent = ctx[BlockPlace.TILE_ENTITY_DATA_NOVA]
            data["persistent"] = persistent
            val owner = ctx[BlockPlace.RESPONSIBLE_PLAYER]
            if (owner != null)
                data["ownerUuid"] = owner.uniqueId
        }
    }
    
    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (tileEntity != null)
            return
        try {
            tileEntity = block.tileEntityConstructor(
                worldPosition.toBlock(level.world),
                NovaBlockStateImpl(blockState),
                data
            )
        } catch (t: Throwable) {
            xyz.xenondevs.nova.LOGGER.error("Failed to initialize tile entity for $blockState at $worldPosition with data $data", t)
        }
    }
    
    fun enable(chunk: LevelChunk) {
        val tileEntity = tileEntity ?: return
        if (isRemoved)
            return
        
        if (!tileEntity.isEnabled) {
            tileEntity.isEnabled = true
            runSafely("enable tile entity") {
                tileEntity.handleEnable()
            }
        }
        
        val supervisor = chunk.`moonrise$getChunkHolder`().coroutineSupervisor
        if (supervisor != null)
            enableTicking(supervisor)
    }
    
    fun enableTicking(parent: Job) {
        val tileEntity = tileEntity ?: return
        if (isRemoved || !tileEntity.isEnabled || tileEntity.isTicking)
            return
        
        tileEntity.coroutineSupervisor = SupervisorJob(parent)
        tileEntity.isTicking = true
        runSafely("enable tile entity ticking") {
            tileEntity.handleEnableTicking()
        }
    }
    
    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        val level = level ?: return
        val tileEntity = tileEntity ?: return
        val block = pos.toBlock(level.world)
        val ctx = ImplicitIntentions.BLOCK_BREAK.getOrNull()?.takeIf { it[BlockBreak.BLOCK] == block }
            ?: Context.intention(BlockBreak)
                .param(BlockBreak.BLOCK, block)
                .param(BlockBreak.BLOCK_STATE, tileEntity.blockState)
                .param(BlockBreak.TILE_ENTITY_NOVA, tileEntity)
                .build()
        if (!ctx[BlockBreak.BLOCK_STORAGE_DROPS])
            return
        
        runSafely("drop tile entity storage") {
            for (item in tileEntity.getStorageDrops(ctx)) {
                Containers.dropItemStack(level, pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble(), item.unwrap().copy())
            }
        }
    }
    
    override fun setRemoved() {
        super.setRemoved()
        
        val tileEntity = tileEntity
            ?: return
        
        if (tileEntity.isTicking) {
            tileEntity.isTicking = false
            tileEntity.coroutineSupervisor?.cancel()
            tileEntity.coroutineSupervisor = null
            runSafely("disable tile entity ticking") {
                tileEntity.handleDisableTicking()
            }
        }
        if (tileEntity.isEnabled) {
            tileEntity.isEnabled = false
            runSafely("disable tile entity") {
                tileEntity.handleDisable()
            }
        }
    }
    
    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        runSafely("load tile entity data") {
            val additional: Compound? = persistentDataContainer
                .get(TileEntity.TILE_ENTITY_DATA_KEY, PersistentDataType.BYTE_ARRAY)
                ?.let(Cbf::read)
            if (additional != null)
                data.putAll(additional)
        }
    }
    
    override fun saveAdditional(output: ValueOutput) {
        runSafely("save tile entity data") {
            tileEntity?.saveData()
            persistentDataContainer.set(TileEntity.TILE_ENTITY_DATA_KEY, PersistentDataType.BYTE_ARRAY, Cbf.write(data))
        }
        super.saveAdditional(output)
    }
    
    override fun sanitizeSentNbt(tag: CompoundTag): CompoundTag {
        tag.remove("nova")
        return super.sanitizeSentNbt(tag)
    }
    
    private inline fun runSafely(name: String, run: () -> Unit) = runSafely(name, {}, run)
    
    private inline fun <T> runSafely(name: String, fallback: () -> T, run: () -> T): T {
        try {
            return run()
        } catch (t: Throwable) {
            NOVA_LOGGER.error("Failed to $name for ${block.key.asString()} at ${worldPosition.x}, ${worldPosition.y}, ${worldPosition.z} in ${level?.dimension()?.identifier()}", t)
        }
        return fallback()
    }
    
    override fun tick(level: Level, pos: BlockPos, state: BlockState, entity: NovaTileEntityProxy) {
        val tickrate = block.tickrate.get()
        if (tickrate == 0)
            return
        
        if ((level.gameTime * tickrate + tickOffset) % 20L < tickrate) {
            runSafely("tick tile entity") {
                tileEntity?.handleTick()
            }
        }
    }
    
    companion object : Listener {
        
        @InternalInit(stage = PRE_WORLD)
        private fun registerListener() {
            registerEvents()
        }
        
        @EventHandler(priority = EventPriority.LOWEST)
        private fun handleChunkLoad(event: ChunkLoadEvent) {
            val chunk = event.chunk.levelChunk
            val tileEntities = chunk.blockEntities.values.filterIsInstance<NovaTileEntityProxy>()
            for (tileEntity in tileEntities) {
                tileEntity.enable(chunk)
            }
        }
        
    }
    
}