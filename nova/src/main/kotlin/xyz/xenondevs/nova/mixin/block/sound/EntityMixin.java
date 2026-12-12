package xyz.xenondevs.nova.mixin.block.sound;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.xenondevs.nova.world.block.logic.sound.SoundEngine;

@Mixin(Entity.class)
abstract class EntityMixin {
    
    @WrapOperation(
        method = {"playStepSound", "playCombinationStepSounds"},
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getSounds(Lnet/minecraft/world/level/LevelReader;)Lnet/minecraft/world/level/block/sounds/BlockSoundSet;"
        ),
        require = 2
    )
    private BlockSoundSet playStepSound(BlockState state, LevelReader level, Operation<BlockSoundSet> original) {
        var soundSet = original.call(state, level);
        return SoundEngine.playEntityBlockSound((Entity) (Object) this, state, soundSet, BlockSoundSet::stepSound, 0.15f, 1f);
    }
    
    @WrapOperation(
        method = "playMuffledStepSound",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getSounds(Lnet/minecraft/world/level/LevelReader;)Lnet/minecraft/world/level/block/sounds/BlockSoundSet;"
        )
    )
    private BlockSoundSet playMuffledStepSound(BlockState state, LevelReader level, Operation<BlockSoundSet> original) {
        var soundSet = original.call(state, level);
        return SoundEngine.playEntityBlockSound((Entity) (Object) this, state, soundSet, BlockSoundSet::stepSound, 0.05f, 0.8f);
    }
    
}
