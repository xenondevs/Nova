package xyz.xenondevs.nova.mixin.block.breakactionevent;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.bukkit.Bukkit;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.xenondevs.nova.world.block.event.BlockBreakActionEvent;

@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    
    @Shadow
    protected ServerLevel level;
    @Shadow
    @Final
    protected ServerPlayer player;
    @Shadow
    public boolean isDestroyingBlock;
    
    @Unique
    private BlockPos nova$activeBreakActionPos;
    
    @Unique
    private void nova$startBreakAction(BlockPos pos) {
        nova$endBreakAction(false);
        nova$activeBreakActionPos = pos.immutable();
        nova$fireBreakAction(nova$activeBreakActionPos, BlockBreakActionEvent.Action.START);
    }
    
    @Unique
    private void nova$endBreakAction(boolean finished) {
        if (nova$activeBreakActionPos != null) {
            var activePos = nova$activeBreakActionPos;
            nova$activeBreakActionPos = null;
            var action = finished ? BlockBreakActionEvent.Action.FINISH : BlockBreakActionEvent.Action.CANCEL;
            nova$fireBreakAction(activePos, action);
        }
    }
    
    @Unique
    private void nova$fireBreakAction(BlockPos pos, BlockBreakActionEvent.Action action) {
        var block = level.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        Bukkit.getPluginManager().callEvent(new BlockBreakActionEvent(player.getBukkitEntity(), block, action));
    }
    
    @Inject(
        method = "handleBlockBreakAction",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F",
            ordinal = 0
        )
    )
    private void fireStartBreakAction(
        BlockPos pos,
        Action action,
        Direction direction,
        int maxY,
        int sequence,
        CallbackInfo ci
    ) {
        nova$startBreakAction(pos);
    }
    
    @Inject(
        method = "handleBlockBreakAction",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;destroyAndAck(Lnet/minecraft/core/BlockPos;ILjava/lang/String;)V",
            ordinal = 0
        )
    )
    private void fireCreativeStartBreakAction(
        BlockPos pos,
        Action action,
        Direction direction,
        int maxY,
        int sequence,
        CallbackInfo ci
    ) {
        nova$startBreakAction(pos);
    }
    
    @Inject(method = "handleBlockBreakAction", at = @At("RETURN"))
    private void cancelBreakActionIfStartDidNotBegin(
        BlockPos pos,
        Action action,
        Direction direction,
        int maxY,
        int sequence,
        CallbackInfo ci
    ) {
        if (action == Action.START_DESTROY_BLOCK && !isDestroyingBlock)
            nova$endBreakAction(false);
    }
    
    @Inject(method = "abortDestroyBlock", at = @At("TAIL"))
    private void fireCancelOnAbort(BlockPos pos, int sequence, CallbackInfo ci) {
        nova$endBreakAction(false);
    }
    
    @Inject(
        method = "tick",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;isDestroyingBlock:Z",
            opcode = Opcodes.PUTFIELD
        )
    )
    private void fireCancelWhenBlockGoneInTick(CallbackInfo ci) {
        nova$endBreakAction(false);
    }
    
    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void fireFinishOrCancelAfterDestroy(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        nova$endBreakAction(cir.getReturnValueZ());
    }
    
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void cancelBreakActionOnWorldChange(ServerLevel newLevel, CallbackInfo ci) {
        nova$endBreakAction(false);
    }
    
}
