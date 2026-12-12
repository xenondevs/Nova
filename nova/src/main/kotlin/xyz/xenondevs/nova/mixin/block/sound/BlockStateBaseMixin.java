package xyz.xenondevs.nova.mixin.block.sound;

import net.minecraft.core.Holder;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.xenondevs.nova.world.block.logic.sound.SoundEngine;

import java.util.Optional;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
    
    @Shadow
    protected abstract BlockState asState();
    
    @Inject(method = "getSoundsAsHolder", at = @At("HEAD"), cancellable = true)
    private void getCustomSoundsAsHolder(LevelReader level, CallbackInfoReturnable<Optional<Holder<BlockSoundSet>>> cir) {
        var holder = SoundEngine.getCustomSoundSetHolder(asState());
        if (holder != null)
            cir.setReturnValue(Optional.of(holder));
    }
    
}
