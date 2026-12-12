package xyz.xenondevs.nova.mixin.block.sound;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.xenondevs.nova.world.block.logic.sound.SoundEngine;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    
    @WrapOperation(
        method = "playBlockFallSound",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getSounds(Lnet/minecraft/world/level/LevelReader;)Lnet/minecraft/world/level/block/sounds/BlockSoundSet;"
        )
    )
    private BlockSoundSet playBlockFallSound(BlockState state, LevelReader level, Operation<BlockSoundSet> original) {
        var soundSet = original.call(state, level);
        return SoundEngine.playEntityBlockSound((LivingEntity) (Object) this, state, soundSet, BlockSoundSet::fallSound, 0.5f, 0.75f);
    }
    
}
