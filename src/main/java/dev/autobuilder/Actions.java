package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.function.Predicate;

/** Thao tác cấp thấp: nhìn, cầm đồ, đặt, phá. Mọi thông số đọc trực tiếp từ Config mỗi lần gọi. */
public final class Actions {
    private static final Set<String> CHECKED =
            Set.of("facing", "axis", "half", "face", "rotation", "hanging", "attachment", "orientation", "type");
    private static volatile boolean ownPlacement;
    private final Minecraft mc = Minecraft.getInstance();

    record Placement(BlockHitResult hit, float yaw, float pitch) {}
    record Aim(float yaw, float pitch) {}

    /** True trong lúc chính BuildTask đặt khối (mixin không can thiệp xoay/đổi item). */
    public static boolean isOwnPlacement() { return ownPlacement; }

    double reach() { return Config.get().range; }

    private LocalPlayer player() { return mc.player; }

    public static boolean matches(BlockState have, BlockState want) {
        if (have.getBlock() != want.getBlock()) return false;
        for (Property<?> p : want.getProperties()) {
            if (!CHECKED.contains(p.getName())) continue;
            if (p.getName().equals("type") && !(want.getBlock() instanceof SlabBlock)) continue;
            if (!have.getValue(p).equals(want.getValue(p))) return false;
        }
        return true;
    }

    /** Hướng "mặt" của khối nếu có (piston, hopper, observer, dispenser...). */
    public static Direction facingOf(BlockState st) {
        if (st.hasProperty(BlockStateProperties.FACING)) return st.getValue(BlockStateProperties.FACING);
        if (st.hasProperty(BlockStateProperties.FACING_HOPPER)) return st.getValue(BlockStateProperties.FACING_HOPPER);
        if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return null;
    }

    int count(Item item) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = player().getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    /** Đưa item lên tay. False nếu không có, hoặc vừa phải tráo từ túi (thử lại tick sau). */
    boolean hold(Item item) {
        var inv = player().getInventory();
        for (int i = 0; i < 9; i++)
            if (inv.getItem(i).is(item)) {
                if (inv.getSelectedSlot() != i) inv.setSelectedSlot(i);
                return true;
            }
        for (int i = 9; i < 36; i++)
            if (inv.getItem(i).is(item)) {
                mc.gameMode.handleInventoryMouseClick(player().inventoryMenu.containerId, i, inv.getSelectedSlot(),
                        ClickType.SWAP, player());
                return false;
            }
        return false;
    }

    private boolean inReach(Vec3 v) {
        return player().getEyePosition().distanceTo(v) <= reach();
    }

    void look(float yaw, float pitch) {
        player().setYRot(yaw);
        player().setXRot(pitch);
        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, player().onGround(), player().horizontalCollision));
    }

    float[] anglesTo(Vec3 v) {
        Vec3 d = v.subtract(player().getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        return new float[]{yaw, pitch};
    }

    /** Đặt "lơ lửng" không cần mặt tựa (khi tắt Anti-AirPlace). Nhiều server sẽ từ chối. */
    Placement airPlacement(BlockPos pos) {
        Vec3 v = Vec3.atCenterOf(pos);
        if (!inReach(v)) return null;
        float[] a = anglesTo(v);
        return new Placement(new BlockHitResult(v, Direction.UP, pos, false), a[0], a[1]);
    }

    /** Có khối rắn kề bên để bấm vào không (chống AirPlace). */
    boolean hasSupport(BlockPos pos) {
        for (Direction d : Direction.values())
            if (!mc.level.getBlockState(pos.relative(d)).canBeReplaced()) return true;
        return !mc.level.getBlockState(pos).canBeReplaced(); // ghép slab đôi
    }

    /** Tìm mặt bấm + góc nhìn cho ra đúng trạng thái. want == null: khối tạm, hướng nào cũng được. */
    Placement findPlacement(BlockPos pos, BlockState want, Item item) {
        ItemStack stack = new ItemStack(item);
        BlockState current = mc.level.getBlockState(pos);
        boolean secondSlab = want != null && want.getBlock() instanceof SlabBlock
                && current.getBlock() == want.getBlock() && want.getValue(SlabBlock.TYPE) == SlabType.DOUBLE;
        for (Direction d : Direction.values()) {
            BlockPos clicked;
            Direction face;
            if (secondSlab) {
                if (d != Direction.UP && d != Direction.DOWN) continue;
                clicked = pos;
                face = current.getValue(SlabBlock.TYPE) == SlabType.BOTTOM ? Direction.UP : Direction.DOWN;
            } else {
                clicked = pos.relative(d);
                face = d.getOpposite();
                if (mc.level.getBlockState(clicked).canBeReplaced()) continue;
            }
            double[] heights = face.getAxis().isHorizontal() ? new double[]{-0.25, 0.25} : new double[]{0};
            for (double h : heights) {
                Vec3 v = Vec3.atCenterOf(clicked)
                        .add(face.getStepX() * 0.5, face.getStepY() * 0.5 + h, face.getStepZ() * 0.5);
                if (secondSlab) v = Vec3.atCenterOf(pos);
                if (!inReach(v)) continue;
                BlockHitResult hit = new BlockHitResult(v, face, clicked, false);
                float[] natural = anglesTo(v);
                if (want == null) return new Placement(hit, natural[0], natural[1]);
                if (secondSlab) return new Placement(hit, natural[0], natural[1]);
                float[] solved = solveLook(player(), stack, hit, want.getBlock(), st -> matchesLoose(st, want, face));
                if (solved != null) return new Placement(hit, solved[0], solved[1]);
            }
        }
        return null;
    }

    private static boolean matchesLoose(BlockState result, BlockState want, Direction face) {
        BlockState expect = want;
        if (want.getBlock() instanceof SlabBlock && want.getValue(SlabBlock.TYPE) == SlabType.DOUBLE
                && result.getBlock() instanceof SlabBlock)
            expect = want.setValue(SlabBlock.TYPE, result.getValue(SlabBlock.TYPE));
        return matches(result, expect);
    }

    private static final float[][] LOOKS = {
            {0, 0}, {90, 0}, {180, 0}, {-90, 0},
            {0, 89}, {90, 89}, {180, 89}, {-90, 89},
            {0, -89}, {90, -89}, {180, -89}, {-90, -89},
            {45, 0}, {135, 0}, {-135, 0}, {-45, 0}};

    /** Tìm góc nhìn để getStateForPlacement ra trạng thái thoả accept. Thử góc hiện tại trước. */
    public static float[] solveLook(LocalPlayer player, ItemStack stack, BlockHitResult hit, Predicate<BlockState> accept) {
        if (!(stack.getItem() instanceof BlockItem bi)) return null;
        return solveLook(player, stack, hit, bi.getBlock(), accept);
    }

    static float[] solveLook(LocalPlayer player, ItemStack stack, BlockHitResult hit, Block block, Predicate<BlockState> accept) {
        float oy = player.getYRot(), op = player.getXRot();
        try {
            if (test(player, stack, block, hit, oy, op, accept)) return new float[]{oy, op};
            // góc "tự nhiên" nhìn thẳng vào điểm bấm
            Vec3 d = hit.getLocation().subtract(player.getEyePosition());
            float ny = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float np = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
            if (test(player, stack, block, hit, ny, np, accept)) return new float[]{ny, np};
            for (float[] a : LOOKS)
                if (test(player, stack, block, hit, a[0], a[1], accept)) return new float[]{a[0], a[1]};
        } finally {
            player.setYRot(oy);
            player.setXRot(op);
        }
        return null;
    }

    private static boolean test(LocalPlayer player, ItemStack stack, Block block, BlockHitResult hit,
                                float yaw, float pitch, Predicate<BlockState> accept) {
        player.setYRot(yaw);
        player.setXRot(pitch);
        BlockPlaceContext ctx = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);
        BlockState result = block.getStateForPlacement(ctx);
        return result != null && accept.test(result);
    }

    /** Khi nào cần ngồi: bấm vào khối tương tác (rương, phễu, lò...) hoặc đang đứng ở mép. */
    boolean needsSneak(Placement p) {
        if (!Config.get().autoSneak) return false;
        BlockState clicked = mc.level.getBlockState(p.hit().getBlockPos());
        return EasyHopper.isInteractive(clicked) || onEdge();
    }

    boolean onEdge() {
        AABB bb = player().getBoundingBox();
        int y = Mth.floor(bb.minY - 0.05);
        double[] xs = {bb.minX + 0.05, bb.maxX - 0.05}, zs = {bb.minZ + 0.05, bb.maxZ - 0.05};
        for (double x : xs)
            for (double z : zs) {
                BlockPos p = new BlockPos(Mth.floor(x), y, Mth.floor(z));
                if (mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty()) return true;
            }
        return false;
    }

    void place(Placement p) {
        look(p.yaw(), p.pitch());
        ownPlacement = true;
        try {
            if (mc.gameMode.useItemOn(player(), InteractionHand.MAIN_HAND, p.hit()).consumesAction())
                player().swing(InteractionHand.MAIN_HAND);
        } finally {
            ownPlacement = false;
        }
    }

    /** Chuột phải vào khối để chỉnh (repeater, comparator). */
    void use(BlockPos pos) {
        Vec3 v = Vec3.atBottomCenterOf(pos).add(0, 0.1, 0);
        float[] a = anglesTo(v);
        look(a[0], a[1]);
        ownPlacement = true;
        try {
            if (mc.gameMode.useItemOn(player(), InteractionHand.MAIN_HAND, new BlockHitResult(v, Direction.UP, pos, false))
                    .consumesAction())
                player().swing(InteractionHand.MAIN_HAND);
        } finally {
            ownPlacement = false;
        }
    }

    /** Tìm góc nhìn để xô nước đổ đúng ô. waterlog: nhắm thẳng vào khối cần ngập nước. */
    Aim findWaterAim(BlockPos pos, boolean waterlog) {
        Vec3 eye = player().getEyePosition();
        for (Direction d : Direction.values()) {
            BlockPos block;
            Direction face;
            if (waterlog) {
                block = pos;
                face = d;
                if (!mc.level.getBlockState(pos.relative(d)).canBeReplaced()) continue;
            } else {
                block = pos.relative(d);
                face = d.getOpposite();
                BlockState s = mc.level.getBlockState(block);
                if (s.isAir() || s.canBeReplaced() || s.getCollisionShape(mc.level, block).isEmpty()) continue;
                if (s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlockContainer) continue;
            }
            Vec3 v = Vec3.atCenterOf(block).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            if (eye.distanceTo(v) > reach()) continue;
            float[] a = anglesTo(v);
            float oy = player().getYRot(), op = player().getXRot();
            player().setYRot(a[0]);
            player().setXRot(a[1]);
            HitResult hr = player().pick(reach(), 1.0F, false);
            player().setYRot(oy);
            player().setXRot(op);
            if (hr instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                    && b.getBlockPos().equals(block) && b.getDirection() == face)
                return new Aim(a[0], a[1]);
        }
        return null;
    }

    void useBucket(Aim aim) {
        look(aim.yaw(), aim.pitch());
        mc.gameMode.useItem(player(), InteractionHand.MAIN_HAND);
        player().swing(InteractionHand.MAIN_HAND);
    }

    /** Gọi mỗi tick cho tới khi khối biến mất. */
    void mine(BlockPos pos) {
        BlockState st = mc.level.getBlockState(pos);
        var inv = player().getInventory();
        int best = inv.getSelectedSlot();
        float speed = inv.getItem(best).getDestroySpeed(st);
        for (int i = 0; i < 9; i++)
            if (inv.getItem(i).getDestroySpeed(st) > speed) {
                speed = inv.getItem(i).getDestroySpeed(st);
                best = i;
            }
        if (inv.getSelectedSlot() != best) inv.setSelectedSlot(best);
        float[] a = anglesTo(Vec3.atCenterOf(pos));
        look(a[0], a[1]);
        if (mc.gameMode.continueDestroyBlock(pos, Direction.UP)) player().swing(InteractionHand.MAIN_HAND);
    }
}
