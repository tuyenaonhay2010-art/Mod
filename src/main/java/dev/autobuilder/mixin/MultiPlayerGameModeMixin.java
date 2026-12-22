package dev.autobuilder.mixin;

import dev.autobuilder.Actions;
import dev.autobuilder.Config;
import dev.autobuilder.EasyHopper;
import dev.autobuilder.PlacementSpoofer;
import dev.autobuilder.RotationState;
import dev.autobuilder.SchematicHook;
import dev.autobuilder.SmartPlacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Shadow @Final private Minecraft minecraft;
    @Unique private boolean autobuilder$fakeSneaking;
    @Unique private boolean autobuilder$wasSprinting;

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void autobuilder$useHead(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                     CallbackInfoReturnable<InteractionResult> cir) {
        autobuilder$fakeSneaking = false;
        autobuilder$wasSprinting = false;
        if (!EasyHopper.isActive()) return;
        Config cfg = Config.get();
        BlockPos clicked = hit.getBlockPos();
        BlockState clickedState = minecraft.level != null ? minecraft.level.getBlockState(clicked) : null;
        BlockPos target = clicked;
        if (clickedState != null && !clickedState.isAir()) target = clicked.relative(hit.getDirection());
        boolean own = Actions.isOwnPlacement();

        // 1. Smart placement: đổi sang đúng item của schematic (chỉ khi người chơi tự đặt tay)
        if (!own && cfg.smartPlacementEnabled && minecraft.level != null) {
            Item required = SchematicHook.requiredItem(target);
            if (required != null) SmartPlacer.autoSwapToItem(minecraft, required);
        }

        // 2. Rotation spoofer: tìm góc nhìn cho ra đúng trạng thái trong schematic (hoặc hướng ép buộc)
        if (!own && cfg.rotationSpooferEnabled && !PlacementSpoofer.isPlacingNow()) {
            ItemStack held = player.getItemInHand(hand);
            float[] look = null;
            BlockState want = SchematicHook.stateAt(target);
            if (want != null) look = Actions.solveLook(player, held, hit, st -> Actions.matches(st, want));
            RotationState forced = cfg.rotationState;
            if (look == null && forced != null && forced != RotationState.AUTO) {
                net.minecraft.core.Direction dir = forced.direction;
                look = Actions.solveLook(player, held, hit, st -> Actions.facingOf(st) == dir);
                if (look == null) look = new float[]{forced.getSpoofYaw(player.getYRot()), forced.getSpoofPitch(player.getXRot())};
            }
            if (look != null && (Math.abs(net.minecraft.util.Mth.wrapDegrees(look[0] - player.getYRot())) > 1.0F
                    || Math.abs(look[1] - player.getXRot()) > 1.0F)) {
                PlacementSpoofer.queueWithYawPitch(player, hand, hit, look[0], look[1]);
                cir.setReturnValue(InteractionResult.SUCCESS);
                return;
            }
        }

        // 3. Giả lập ngồi bằng gói tin để không mở nhầm rương/phễu/cửa
        if (EasyHopper.isForceSuppressed() || !EasyHopper.holdsTarget(player) || player.isShiftKeyDown()) return;
        if (clickedState == null || !EasyHopper.isInteractive(clickedState)) return;
        if (minecraft.hasSingleplayerServer()) return;
        autobuilder$wasSprinting = player.isSprinting();
        Input last = ((LocalPlayerAccessor) player).autobuilder$getLastSentInput();
        if (last == null) last = new Input(false, false, false, false, false, false, false);
        ClientPacketListener conn = player.connection;
        if (conn != null) {
            Input sneaking = new Input(last.forward(), last.backward(), last.left(), last.right(), last.jump(), true, last.sprint());
            conn.send(new ServerboundPlayerInputPacket(sneaking));
            autobuilder$fakeSneaking = true;
        }
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void autobuilder$useReturn(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        if (!autobuilder$fakeSneaking) return;
        autobuilder$fakeSneaking = false;
        ClientPacketListener conn = player.connection;
        if (conn != null) {
            Input last = ((LocalPlayerAccessor) player).autobuilder$getLastSentInput();
            if (last == null) last = new Input(false, false, false, false, false, false, false);
            conn.send(new ServerboundPlayerInputPacket(last));
        }
        if (autobuilder$wasSprinting) {
            player.setSprinting(true);
            EasyHopper.requestSprintRestore(5);
        }
        autobuilder$wasSprinting = false;
    }
}
