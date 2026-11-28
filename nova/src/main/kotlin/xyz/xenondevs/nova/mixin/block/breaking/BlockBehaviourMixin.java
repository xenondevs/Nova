package xyz.xenondevs.nova.mixin.block.breaking;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.xenondevs.nova.world.item.NovaItem;

@Mixin(BlockBehaviour.class)
abstract class BlockBehaviourMixin {
    
    @ModifyReturnValue(method = "getDestroyProgress", at = @At("RETURN"))
    private float modifyDestroyProgress(float original, BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (player instanceof ServerPlayer serverPlayer
            && level instanceof ServerLevel serverLevel
            && serverPlayer.getMainHandItem().getItem() instanceof NovaItem novaItem
        ) {
            var bukkitPlayer = serverPlayer.getBukkitEntity();
            var tool = bukkitPlayer.getInventory().getItemInMainHand();
            var block = serverLevel.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
            return (float) novaItem.modifyBlockDamage(bukkitPlayer, tool, block, original);
        }
        return original;
    }
    
}
