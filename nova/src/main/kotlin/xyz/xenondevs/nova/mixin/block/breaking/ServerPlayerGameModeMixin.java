package xyz.xenondevs.nova.mixin.block.breaking;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import org.bukkit.event.block.BlockBreakEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.xenondevs.nova.world.block.logic.breaking.BlockBreaking;

@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    
    @Unique
    private static final int BREAK_COOLDOWN_TICKS = 5;
    
    @Shadow
    protected ServerLevel level;
    @Shadow
    @Final
    protected ServerPlayer player;
    @Shadow
    public boolean isDestroyingBlock;
    @Shadow
    public int destroyProgressStart;
    @Shadow
    public BlockPos destroyPos;
    @Shadow
    private Direction destroyDirection;
    @Shadow
    public int gameTicks;
    @Shadow
    private int lastSentState;
    
    @Shadow
    public abstract boolean destroyBlock(BlockPos pos);
    
    @Unique
    private int nova$breakCooldownUntil;
    
    @ModifyVariable(
        method = "handleBlockBreakAction",
        at = @At("HEAD"),
        argsOnly = true,
        name = "action"
    )
    private Action rewriteSurvivalStopToAbort(Action action) {
        return action == Action.STOP_DESTROY_BLOCK && !player.getAbilities().instabuild
            ? Action.ABORT_DESTROY_BLOCK
            : action;
    }
    
    @Inject(
        method = "handleBlockBreakAction",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;isDestroyingBlock:Z",
            opcode = Opcodes.PUTFIELD,
            ordinal = 0
        )
    )
    private void applyBreakCooldownOnStart(
        BlockPos pos,
        Action action,
        Direction direction,
        int maxY,
        int sequence,
        CallbackInfo ci
    ) {
        if (nova$breakCooldownUntil > destroyProgressStart)
            destroyProgressStart = nova$breakCooldownUntil;
    }
    
    @Inject(
        method = "tick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;incrementDestroyProgress(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;I)F",
            ordinal = 1
        ),
        cancellable = true
    )
    private void autoCompleteAndPlayEffectsInTick(
        CallbackInfo ci,
        @Local(name = "blockState") BlockState blockState,
        @Local(name = "ticksSpentDestroying") int ticksSpentDestroying
    ) {
        if (ticksSpentDestroying < 0) {
            ci.cancel();
            return;
        }
        
        float progress = blockState.getDestroyProgress(player, level, destroyPos) * (ticksSpentDestroying + 1);
        if (progress >= 1.0F) {
            isDestroyingBlock = false;
            lastSentState = -1;
            level.destroyBlockProgress(player.getId(), destroyPos, -1);
            destroyBlock(destroyPos);
            nova$breakCooldownUntil = gameTicks + BREAK_COOLDOWN_TICKS + 1;
            ci.cancel();
            return;
        }
        
        BlockBreaking.handleBreakTickEffects(player, level, destroyPos, destroyDirection, blockState, ticksSpentDestroying);
    }
    
    @WrapOperation(
        method = "destroyBlock",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"
        )
    )
    private boolean bindBlockBreakContextAroundRemove(
        ServerLevel serverLevel,
        BlockPos pos,
        boolean isMoving,
        Operation<Boolean> original,
        @Local(name = "event") BlockBreakEvent event
    ) {
        var state = serverLevel.getBlockState(pos);
        var blockEntity = serverLevel.getBlockEntity(pos);
        boolean dropItems = event != null && event.isDropItems();
        boolean blockDrops = dropItems
                             && serverLevel.getGameRules().get(GameRules.BLOCK_DROPS)
                             && !player.preventsBlockDrops()
                             && player.hasCorrectToolForDrops(state);
        return BlockBreaking.runWithBreakContext(
            serverLevel,
            pos,
            player,
            state,
            blockEntity,
            player.getMainHandItem(),
            blockDrops,
            dropItems,
            () -> original.call(serverLevel, pos, isMoving)
        );
    }
    
    @WrapOperation(
        method = "destroyBlock",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;playerDestroy(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;ZZ)V"
        )
    )
    private void bindBlockBreakContextAroundPlayerDestroy(
        Block block,
        ServerLevel level,
        ServerPlayer player,
        BlockPos pos,
        BlockState state,
        BlockEntity blockEntity,
        ItemStack destroyedWith,
        boolean includeDrops,
        boolean dropExp,
        Operation<Void> original
    ) {
        boolean blockDrops = includeDrops && level.getGameRules().get(GameRules.BLOCK_DROPS);
        BlockBreaking.runWithBreakContext(level, pos, player, state, blockEntity, destroyedWith, blockDrops, includeDrops, () -> {
            original.call(block, level, player, pos, state, blockEntity, destroyedWith, includeDrops, dropExp);
            return null;
        });
    }
    
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void cancelBreakOnWorldChange(ServerLevel newLevel, CallbackInfo ci) {
        if (isDestroyingBlock) {
            isDestroyingBlock = false;
            lastSentState = -1;
            level.destroyBlockProgress(player.getId(), destroyPos, -1);
        }
    }
    
}
