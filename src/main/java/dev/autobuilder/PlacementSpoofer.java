package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Đặt khối với góc nhìn "giả": xoay chỉ trong gói tin gửi lên server, rồi trả lại góc thật,
 * nên camera không giật. Port từ EasyRedstone.
 */
public final class PlacementSpoofer {
    private static InteractionHand pendingHand;
    private static BlockHitResult pendingHit;
    private static float spoofYaw, spoofPitch, realYaw, realPitch;
    private static boolean spoofApplied, spoofSent, placingNow, needsRotationSpoof;
    private static int pendingTicks;

    private PlacementSpoofer() {}

    public static boolean isPlacingNow() { return placingNow; }

    public static boolean hasPending() { return pendingHit != null; }

    public static void queueWithYawPitch(LocalPlayer player, InteractionHand hand, BlockHitResult hit, float yaw, float pitch) {
        spoofYaw = yaw;
        spoofPitch = pitch;
        needsRotationSpoof = true;
        pendingHand = hand;
        pendingHit = hit;
        pendingTicks = 0;
        spoofSent = false;
    }

    public static void queue(LocalPlayer player, InteractionHand hand, BlockHitResult hit, RotationState state) {
        if (state != null && state != RotationState.AUTO) {
            spoofYaw = state.getSpoofYaw(player.getYRot());
            spoofPitch = state.getSpoofPitch(player.getXRot());
            needsRotationSpoof = true;
        } else {
            spoofYaw = player.getYRot();
            spoofPitch = player.getXRot();
            needsRotationSpoof = false;
        }
        pendingHand = hand;
        pendingHit = hit;
        pendingTicks = 0;
        spoofSent = false;
    }

    /** Đầu sendPosition: áp góc giả. */
    public static void beforeMovementPackets(LocalPlayer player) {
        if (pendingHit == null || spoofSent) return;
        if (!needsRotationSpoof) {
            spoofSent = true;
            return;
        }
        realYaw = player.getYRot();
        realPitch = player.getXRot();
        player.setYRot(spoofYaw);
        player.setXRot(spoofPitch);
        spoofApplied = true;
    }

    /** Cuối sendPosition: trả góc thật. */
    public static void afterMovementPackets(LocalPlayer player) {
        if (!spoofApplied) return;
        player.setYRot(realYaw);
        player.setXRot(realPitch);
        spoofApplied = false;
        spoofSent = true;
    }

    static void endTick(Minecraft mc) {
        if (pendingHit == null) return;
        pendingTicks++;
        if (!spoofSent && pendingTicks < 4) return;
        InteractionHand hand = pendingHand;
        BlockHitResult hit = pendingHit;
        pendingHand = null;
        pendingHit = null;
        spoofSent = false;
        if (mc.player == null || mc.gameMode == null) return;
        placingNow = true;
        try {
            InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
            if (result.consumesAction()) mc.player.swing(hand);
        } finally {
            placingNow = false;
        }
    }
}
