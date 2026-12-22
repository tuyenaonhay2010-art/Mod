package dev.autobuilder.mixin;

import dev.autobuilder.PlacementSpoofer;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void autobuilder$before(CallbackInfo ci) {
        PlacementSpoofer.beforeMovementPackets((LocalPlayer) (Object) this);
    }

    @Inject(method = "sendPosition", at = @At("RETURN"))
    private void autobuilder$after(CallbackInfo ci) {
        PlacementSpoofer.afterMovementPackets((LocalPlayer) (Object) this);
    }
}
