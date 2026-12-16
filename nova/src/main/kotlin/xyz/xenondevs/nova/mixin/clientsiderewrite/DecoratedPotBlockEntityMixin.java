package xyz.xenondevs.nova.mixin.clientsiderewrite;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.PotDecorations;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.xenondevs.nova.world.item.logic.PacketItems;

@Mixin(DecoratedPotBlockEntity.class)
abstract class DecoratedPotBlockEntityMixin {
    
    @ModifyExpressionValue(
        method = "getUpdateTag",
        at = @At(
            value = "FIELD",
            opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/block/entity/DecoratedPotBlockEntity;decorations:Lnet/minecraft/world/level/block/entity/PotDecorations;",
            ordinal = 1
        )
    )
    private PotDecorations rewriteDecorationsForClient(PotDecorations original) {
        return PacketItems.INSTANCE.getClientSidePotDecorations(null, original);
    }
    
}
