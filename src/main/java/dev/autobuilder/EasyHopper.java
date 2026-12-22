package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** Trạng thái chung của phần EasyHopper. Bật/tắt tự động theo BuildTask, không có phím riêng. */
public final class EasyHopper {
    private static volatile boolean active;
    private static volatile boolean suppressForce;
    private static int sprintRestoreTicks;

    private EasyHopper() {}

    public static boolean isActive() { return active; }

    public static void setActive(boolean value) { active = value; }

    /** Tạm tắt việc ép "ngồi" (cần khi chỉnh repeater/comparator bằng chuột phải). */
    public static boolean isForceSuppressed() { return suppressForce; }

    static void setForceSuppressed(boolean value) { suppressForce = value; }

    public static void requestSprintRestore(int ticks) { sprintRestoreTicks = ticks; }

    /** Gọi mỗi cuối tick client. */
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (sprintRestoreTicks > 0 && p != null) {
            if (!p.isShiftKeyDown() && p.input.keyPresses.forward()) p.setSprinting(true);
            sprintRestoreTicks--;
        }
        PlacementSpoofer.endTick(mc);
    }

    public static boolean isInteractive(BlockState st) {
        Block b = st.getBlock();
        return b instanceof BaseEntityBlock || b instanceof CraftingTableBlock || b instanceof AnvilBlock
                || b instanceof GrindstoneBlock || b instanceof StonecutterBlock || b instanceof LoomBlock
                || b instanceof CartographyTableBlock || b instanceof SmithingTableBlock
                || b instanceof FenceGateBlock || b instanceof TrapDoorBlock || b instanceof DoorBlock
                || b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof BedBlock
                || b instanceof NoteBlock || b instanceof DiodeBlock || b instanceof ComposterBlock;
    }

    public static boolean holdsTarget(Player p) {
        Config c = Config.get();
        return c.isTargetItem(p.getMainHandItem()) || c.isTargetItem(p.getOffhandItem());
    }

    public static boolean isTarget(ItemStack s) { return Config.get().isTargetItem(s); }
}
