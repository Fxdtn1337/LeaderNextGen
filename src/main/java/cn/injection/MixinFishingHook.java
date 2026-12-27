package cn.injection;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingHook.class)
public abstract class MixinFishingHook {
    // During a quick recast, onClientRemoval for the old hook may run after
    // setOwner for the new one. Only clear the reference this hook owns.
    @Inject(method = "updateOwnerInfo", at = @At("HEAD"), cancellable = true)
    private void leader$keepNewHook(FishingHook next, CallbackInfo ci) {
        if (next != null) return;
        FishingHook self = (FishingHook) (Object) this;
        if (self.getPlayerOwner() instanceof LocalPlayer player && player.fishing != self) ci.cancel();
    }
}
