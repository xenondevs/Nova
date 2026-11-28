package xyz.xenondevs.nova.mixin.block.breaking;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.xenondevs.nova.world.block.logic.breaking.BlockBreaking;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    
    @Inject(
        method = "destroyBlockProgress",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getPlayerList()Lnet/minecraft/server/players/PlayerList;"
        ),
        cancellable = true
    )
    private void handleNovaDestroyBlockProgress(int id, BlockPos blockPos, int progress, CallbackInfo ci) {
        var level = (ServerLevel) (Object) this;
        if (BlockBreaking.handleDestroyBlockProgress(level, id, blockPos, progress)) {
            ci.cancel();
        }
    }
    
}
