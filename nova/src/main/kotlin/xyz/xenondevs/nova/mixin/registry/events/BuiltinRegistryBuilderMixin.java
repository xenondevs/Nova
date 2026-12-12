package xyz.xenondevs.nova.mixin.registry.events;

import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.BuiltinRegistryBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import xyz.xenondevs.nova.registry.RegistryEventManager;
import xyz.xenondevs.nova.registry.RegistryWriter;

@Mixin(BuiltinRegistryBuilder.class)
abstract class BuiltinRegistryBuilderMixin {
    
    @Redirect(
        method = "freeze",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/core/Registry;freeze()Lnet/minecraft/core/Registry;"
        )
    )
    private <T> Registry<T> freeze(Registry<T> registry) {
        var lookup = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var entries = new RegistryWriter.Direct<>((WritableRegistry<T>) registry);
        RegistryEventManager.handlePreFreeze(entries, lookup);
        var frozen = registry.freeze();
        RegistryEventManager.handlePostFreeze(frozen, lookup);
        return frozen;
    }
    
}
