package dev.autobuilder.mixin;

import dev.autobuilder.EasyHopper;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin {
    /** Cầm item trong danh sách thì coi như đang ngồi: đặt khối thay vì mở rương/phễu. */
    @Inject(method = "isSecondaryUseActive", at = @At("HEAD"), cancellable = true)
    private void autobuilder$forceSecondaryUse(CallbackInfoReturnable<Boolean> cir) {
        if (!EasyHopper.isActive() || EasyHopper.isForceSuppressed()) return;
        Player self = (Player) (Object) this;
        if (EasyHopper.holdsTarget(self)) cir.setReturnValue(true);
    }
}
