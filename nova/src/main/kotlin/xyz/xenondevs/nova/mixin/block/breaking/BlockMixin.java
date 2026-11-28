package xyz.xenondevs.nova.mixin.block.breaking;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Block.class)
abstract class BlockMixin {
    
    @WrapOperation(
        method = "spawnDestroyByEntityParticles",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;levelEvent(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V"
        )
    )
    private void includeSurvivalBreakerInDestroyParticles(
        Level level,
        Entity source,
        int type,
        BlockPos pos,
        int data,
        Operation<Void> original
    ) {
        if (source instanceof Player player && !player.getAbilities().instabuild)
            source = null;
        original.call(level, source, type, pos, data);
    }
    
}
