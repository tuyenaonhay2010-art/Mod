package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Máy trạng thái chạy mỗi tick: xây -> (lấy đồ) -> đổ nước -> dọn khối tạm. Mọi thông số đọc live từ Config. */
final class BuildTask {
    enum Phase { BUILD, RESTOCK, WATER, CLEANUP }

    private record WaterJob(BlockPos pos, boolean waterlog) {}

    private final Minecraft mc = Minecraft.getInstance();
    private final Actions act = new Actions();
    private final Map<BlockPos, BlockState> targets = new HashMap<>();
    private final List<WaterJob> waterJobs = new ArrayList<>();
    private final Set<WaterJob> waterDeferred = new HashSet<>();
    private final Map<WaterJob, Integer> waterTries = new HashMap<>();
    /** Khối tạm do mod đặt, chỉ những ô này mới được phá. */
    private final Set<BlockPos> temp = new LinkedHashSet<>();
    private final Set<BlockPos> deferred = new HashSet<>();
    private final Map<BlockPos, Integer> tries = new HashMap<>();
    private final Set<Item> unavailable = new HashSet<>();

    private Phase phase = Phase.BUILD;
    private Phase returnPhase = Phase.BUILD;
    private Deque<Pathfinder.Step> path = new ArrayDeque<>();
    private int cooldown, stepTicks, mineTicks, passPlaced, statTicks, doneCount, suppressTicks;
    private BlockPos mining;

    private Item wanted;
    private int chestIndex, openTicks;
    private boolean opening;

    boolean finished;

    BuildTask(Schematic schematic, BlockPos origin) {
        int skipped = 0;
        for (var e : schematic.blocks.entrySet()) {
            BlockState st = e.getValue();
            BlockPos pos = e.getKey().offset(origin);
            if (st.getBlock() instanceof LiquidBlock) {
                FluidState fs = st.getFluidState();
                if (fs.isSource() && fs.is(FluidTags.WATER)) waterJobs.add(new WaterJob(pos, false));
                else if (fs.is(FluidTags.LAVA)) skipped++;
                continue;
            }
            if (secondHalf(st)) continue;
            if (st.getBlock().asItem() == Items.AIR) { skipped++; continue; }
            targets.put(pos, st);
            if (st.hasProperty(BlockStateProperties.WATERLOGGED) && st.getValue(BlockStateProperties.WATERLOGGED))
                waterJobs.add(new WaterJob(pos, true));
        }
        SchematicHook.set(targets);
        if (skipped > 0) say("Bỏ qua " + skipped + " ô không đặt được bằng item (lava, ...)");
    }

    void dispose() {
        releaseKeys();
        SchematicHook.clear();
        EasyHopper.setForceSuppressed(false);
    }

    private static boolean secondHalf(BlockState st) {
        return (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER)
                || (st.hasProperty(BlockStateProperties.BED_PART)
                && st.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD);
    }

    private LocalPlayer player() { return mc.player; }

    private Item scaffold() { return Config.get().scaffoldItem(); }

    private void say(String msg) {
        player().displayClientMessage(Component.literal("§b[AutoBuild]§r " + msg), false);
    }

    void releaseMoveKeys() {
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    void releaseKeys() {
        releaseMoveKeys();
        mc.options.keyShift.setDown(false);
    }

    // ---------------------------------------------------------------- thông tin cho GUI/HUD

    int total() { return targets.size(); }

    int done() { return doneCount; }

    double progress() { return targets.isEmpty() ? 1.0 : Math.min(1.0, doneCount / (double) targets.size()); }

    String phaseLabel() {
        return switch (phase) {
            case BUILD -> "Đang xây";
            case RESTOCK -> "Lấy đồ";
            case WATER -> "Đổ nước";
            case CLEANUP -> "Dọn khối tạm";
        };
    }

    String status() {
        return phaseLabel() + ", " + doneCount + "/" + targets.size() + " khối, khối tạm " + temp.size();
    }

    private int countDone() {
        int n = 0;
        for (BlockPos p : targets.keySet()) if (done(p)) n++;
        return n;
    }

    // ---------------------------------------------------------------- trạng thái khối

    private boolean done(BlockPos p) { return placed(p) && !needsAdjust(p); }

    private boolean placed(BlockPos p) { return Actions.matches(mc.level.getBlockState(p), targets.get(p)); }

    /** Repeater sai delay hoặc comparator sai chế độ: phải chuột phải thêm. */
    private boolean needsAdjust(BlockPos p) {
        BlockState have = mc.level.getBlockState(p), want = targets.get(p);
        if (have.getBlock() != want.getBlock()) return false;
        if (want.getBlock() instanceof RepeaterBlock)
            return !have.getValue(BlockStateProperties.DELAY).equals(want.getValue(BlockStateProperties.DELAY));
        if (want.getBlock() instanceof ComparatorBlock)
            return have.getValue(BlockStateProperties.MODE_COMPARATOR) != want.getValue(BlockStateProperties.MODE_COMPARATOR);
        return false;
    }

    /** Ô đã có khối khác: không tự phá để tránh làm hỏng công trình có sẵn. */
    private boolean blocked(BlockPos p) {
        BlockState have = mc.level.getBlockState(p), want = targets.get(p);
        if (have.canBeReplaced() || temp.contains(p) || needsAdjust(p)) return false;
        return !(want.getBlock() instanceof SlabBlock && have.getBlock() == want.getBlock());
    }

    /** Linh kiện không phải khối rắn đặt sau khối rắn trong cùng một lớp. */
    private int order(BlockPos p) {
        return targets.get(p).isRedstoneConductor(mc.level, p) ? 0 : 1;
    }

    /** Khối phải bám (đuốc, cần gạt, nút...) mà chỗ bám lại là khối tạm. */
    private boolean leansOnTemp(BlockPos p) {
        BlockState st = targets.get(p);
        Direction d;
        if (st.getBlock() instanceof WallTorchBlock || st.getBlock() instanceof RedstoneWallTorchBlock)
            d = st.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        else if (st.getBlock() instanceof FaceAttachedHorizontalDirectionalBlock)
            d = switch (st.getValue(BlockStateProperties.ATTACH_FACE)) {
                case FLOOR -> Direction.DOWN;
                case CEILING -> Direction.UP;
                case WALL -> st.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            };
        else return false;
        return temp.contains(p.relative(d));
    }

    // ---------------------------------------------------------------- tick

    void tick() {
        Config cfg = Config.get();
        if (statTicks++ % 10 == 0) doneCount = countDone();
        if (suppressTicks > 0) { suppressTicks--; EasyHopper.setForceSuppressed(true); }
        else EasyHopper.setForceSuppressed(false);

        if (cooldown > 0) { cooldown--; return; }
        if (mining != null) { tickMining(); return; }
        if (!path.isEmpty()) { followPath(); return; }
        releaseMoveKeys();
        if (!player().onGround()) return;
        switch (phase) {
            case BUILD -> buildBatch(cfg);
            case RESTOCK -> { mc.options.keyShift.setDown(false); restock(); }
            case WATER -> { mc.options.keyShift.setDown(false); water(cfg); }
            case CLEANUP -> { mc.options.keyShift.setDown(false); cleanup(); }
        }
    }

    private void buildBatch(Config cfg) {
        int n = Math.max(1, Math.min(8, cfg.blocksPerTick));
        boolean any = false;
        for (int i = 0; i < n; i++) {
            if (!build()) break;
            any = true;
            if (phase != Phase.BUILD || mining != null || !path.isEmpty() || cooldown > 0) break;
        }
        if (any && cooldown == 0) cooldown = Math.max(0, cfg.delay);
    }

    /** Làm một việc trong pha xây. Trả về true nếu vừa đặt/chỉnh được một khối. */
    private boolean build() {
        Config cfg = Config.get();
        BlockPos me = player().blockPosition();
        BlockPos next = targets.keySet().stream()
                .filter(p -> !deferred.contains(p) && !done(p) && !blocked(p)
                        // đuốc, cần gạt, dây... chỉ đặt khi chỗ bám thật đã có, không bám vào khối tạm
                        && (needsAdjust(p) || (!unavailable.contains(targets.get(p).getBlock().asItem())
                        && targets.get(p).canSurvive(mc.level, p) && !leansOnTemp(p))))
                .min(cfg.layerByLayer
                        ? Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(this::order)
                                .thenComparingDouble(p -> p.distSqr(me))
                        : Comparator.<BlockPos>comparingInt(this::order).thenComparingDouble(p -> p.distSqr(me)))
                .orElse(null);
        if (next == null) {
            if (passPlaced > 0 && !deferred.isEmpty()) { // làm thêm một lượt cho các ô bị hoãn
                passPlaced = 0;
                deferred.clear();
                tries.clear();
                return false;
            }
            finishBuildPhase();
            return false;
        }
        BlockState want = targets.get(next);
        Item item = want.getBlock().asItem();

        if (temp.contains(next)) { startMining(next); return false; }
        if (needsAdjust(next)) return adjust(next);
        if (act.count(item) == 0) { startRestock(item, Phase.BUILD); return false; }

        if (cfg.antiAirPlace && !act.hasSupport(next)) { // khối lơ lửng: dựng khối hỗ trợ trước
            if (!cfg.useScaffold) { deferred.add(next); return false; }
            BlockPos helper = supportFor(next);
            if (helper == null) { deferred.add(next); return false; }
            if (act.count(scaffold()) == 0) {
                if (unavailable.contains(scaffold())) deferred.add(next);
                else startRestock(scaffold(), Phase.BUILD);
                return false;
            }
            return placeAt(helper, null, scaffold(), next);
        }
        return placeAt(next, want, item, next);
    }

    private void finishBuildPhase() {
        long left = targets.keySet().stream().filter(p -> !done(p)).count();
        if (Config.get().placeWater && !waterJobs.isEmpty()) {
            phase = Phase.WATER;
            say("Xong khung (còn " + left + " khối chưa đặt được), đang đổ nước...");
        } else {
            phase = Phase.CLEANUP;
            say("Xây xong lượt chính, đang phá khối tạm...");
        }
    }

    /** Đặt tại pos; nếu chưa với tới thì đi lại gần. want == null nghĩa là khối tạm. */
    private boolean placeAt(BlockPos pos, BlockState want, Item item, BlockPos owner) {
        if (!act.hold(item)) { cooldown = 2; return false; }
        if (tries.getOrDefault(pos, 0) >= 8) { deferred.add(owner); tries.remove(pos); return false; }

        boolean overlaps = player().getBoundingBox().intersects(new AABB(pos));
        Actions.Placement p = overlaps ? null : act.findPlacement(pos, want, item);
        if (p == null && !overlaps && !Config.get().antiAirPlace) p = act.airPlacement(pos);
        if (p != null) {
            boolean sneak = act.needsSneak(p);
            mc.options.keyShift.setDown(sneak);
            if (sneak && !player().isShiftKeyDown()) { cooldown = 1; return false; } // chờ trạng thái ngồi có hiệu lực
            act.place(p);
            tries.merge(pos, 1, Integer::sum);
            if (want == null) temp.add(pos);
            passPlaced++;
            return true;
        }
        mc.options.keyShift.setDown(false);
        tries.merge(pos, 1, Integer::sum);
        BlockPos from = player().blockPosition();
        if (!walkTo(pos, feet -> near(feet, pos) && !same(feet, from)
                && !(feet.x() == pos.getX() && feet.z() == pos.getZ()
                && (feet.y() == pos.getY() || feet.y() + 1 == pos.getY()))) || path.isEmpty())
            deferred.add(owner);
        return false;
    }

    /** Chỉnh delay repeater / chế độ comparator bằng chuột phải. */
    private boolean adjust(BlockPos pos) {
        if (tries.getOrDefault(pos, 0) >= 12) { deferred.add(pos); return false; }
        if (player().getEyePosition().distanceTo(Vec3.atBottomCenterOf(pos)) > act.reach()) {
            tries.merge(pos, 1, Integer::sum);
            if (!walkTo(pos, feet -> near(feet, pos)) || path.isEmpty()) deferred.add(pos);
            return false;
        }
        mc.options.keyShift.setDown(false);
        if (player().isShiftKeyDown()) { cooldown = 1; return false; } // đang ngồi thì chuột phải không chỉnh được
        suppressTicks = 8; // tạm không ép "ngồi" của EasyHopper
        EasyHopper.setForceSuppressed(true);
        act.use(pos);
        tries.merge(pos, 1, Integer::sum);
        cooldown = Math.max(6, Config.get().delay);
        return true;
    }

    /** Chuỗi ngắn nhất từ ô cần đặt tới một khối thật; trả về ô ngoài cùng cần đặt trước. */
    private BlockPos supportFor(BlockPos target) {
        Deque<BlockPos> queue = new ArrayDeque<>(List.of(target));
        Set<BlockPos> seen = new HashSet<>(queue);
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};
        while (!queue.isEmpty() && seen.size() < 2000) {
            BlockPos p = queue.poll();
            for (Direction d : order) {
                BlockPos n = p.relative(d);
                if (!seen.add(n) || targets.containsKey(n) || !mc.level.getBlockState(n).canBeReplaced()) continue;
                if (act.hasSupport(n)) return n;
                queue.add(n);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- di chuyển

    private static boolean same(Pathfinder.Pos a, BlockPos b) {
        return a.x() == b.getX() && a.y() == b.getY() && a.z() == b.getZ();
    }

    private boolean near(Pathfinder.Pos feet, BlockPos t) {
        double r = Math.max(2.0, Math.min(act.reach() - 0.6, 5.4));
        double dx = feet.x() - t.getX(), dz = feet.z() - t.getZ(), dy = feet.y() + 1.27 - (t.getY() + 0.5);
        return dx * dx + dy * dy + dz * dz <= r * r;
    }

    private final Pathfinder.Grid grid = new Pathfinder.Grid() {
        private BlockState at(int x, int y, int z) { return mc.level.getBlockState(new BlockPos(x, y, z)); }
        public boolean passable(int x, int y, int z) {
            return at(x, y, z).getCollisionShape(mc.level, new BlockPos(x, y, z)).isEmpty();
        }
        public boolean solid(int x, int y, int z) { return !passable(x, y, z); }
        public boolean placeable(int x, int y, int z) {
            return at(x, y, z).canBeReplaced() && !targets.containsKey(new BlockPos(x, y, z));
        }
        @Override public boolean danger(int x, int y, int z) {
            return at(x, y, z).getFluidState().is(FluidTags.LAVA) || at(x, y - 1, z).getFluidState().is(FluidTags.LAVA)
                    || at(x, y, z).getBlock() instanceof FireBlock;
        }
    };

    /** Tìm đường tới nơi thoả goal. Trả về false khi tắt Pathfinder hoặc không có đường. */
    private boolean walkTo(BlockPos hint, Pathfinder.Goal goal) {
        Config cfg = Config.get();
        if (!cfg.usePathfinder) return false;
        BlockPos b = player().blockPosition();
        int budget = cfg.useScaffold ? act.count(scaffold()) : 0;
        var found = Pathfinder.find(grid, new Pathfinder.Pos(b.getX(), b.getY(), b.getZ()), goal,
                new Pathfinder.Pos(hint.getX(), hint.getY(), hint.getZ()), budget, 30000);
        if (found == null) return false;
        path = new ArrayDeque<>(found);
        stepTicks = 0;
        return true;
    }

    private void followPath() {
        Pathfinder.Step s = path.peek();
        BlockPos to = new BlockPos(s.to().x(), s.to().y(), s.to().z());
        if (++stepTicks > 60) { path.clear(); releaseKeys(); return; } // kẹt: tính lại

        if (s.place() != null) {
            BlockPos place = new BlockPos(s.place().x(), s.place().y(), s.place().z());
            if (mc.level.getBlockState(place).canBeReplaced()) {
                if (!act.hold(scaffold())) {
                    if (act.count(scaffold()) == 0) path.clear();
                    return;
                }
                mc.options.keyUp.setDown(false);
                boolean pillar = s.type() == Pathfinder.Type.PILLAR;
                mc.options.keyShift.setDown(!pillar);
                if (pillar) {
                    mc.options.keyJump.setDown(true);
                    if (player().getY() < place.getY() + 1.0) return;
                }
                Actions.Placement p = act.findPlacement(place, null, scaffold());
                if (p != null) {
                    act.place(p);
                    temp.add(place);
                }
                return;
            }
        }
        Vec3 goal = Vec3.atBottomCenterOf(to);
        double dx = goal.x - player().getX(), dz = goal.z - player().getZ();
        double flat = Math.hypot(dx, dz);
        if (flat < 0.25 && Math.abs(player().getY() - to.getY()) < 0.6 && player().onGround()) {
            path.poll();
            stepTicks = 0;
            if (path.isEmpty()) releaseKeys();
            return;
        }
        if (flat > 0.15) {
            player().setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            mc.options.keyUp.setDown(true);
        } else {
            mc.options.keyUp.setDown(false);
        }
        mc.options.keyShift.setDown(s.type() == Pathfinder.Type.BRIDGE);
        mc.options.keyJump.setDown(to.getY() > player().getY() + 0.5 || player().isInWater());
    }

    // ---------------------------------------------------------------- lấy đồ

    private void startRestock(Item item, Phase back) {
        if (!Config.get().inventoryRefill) {
            unavailable.add(item);
            say("Thiếu " + name(item) + " (Inventory Refill đang tắt)");
            return;
        }
        if (Config.get().chests.isEmpty()) {
            unavailable.add(item);
            say("Thiếu " + name(item) + " và chưa đặt rương (/ab chest add)");
            return;
        }
        wanted = item;
        returnPhase = back;
        chestIndex = 0;
        opening = false;
        phase = Phase.RESTOCK;
    }

    private static String name(Item item) { return new ItemStack(item).getHoverName().getString(); }

    private int needed(Item item) {
        if (item == scaffold()) return 64;
        if (item == Items.WATER_BUCKET) return Math.max(1, waterJobs.size());
        return (int) targets.entrySet().stream()
                .filter(e -> e.getValue().getBlock().asItem() == item && !placed(e.getKey())).count();
    }

    private void restock() {
        if (chestIndex >= Config.get().chests.size()) {
            if (act.count(wanted) == 0) {
                unavailable.add(wanted);
                say("Không rương nào còn " + name(wanted) + " (hoặc không tới được), tạm bỏ qua");
            }
            phase = returnPhase;
            return;
        }
        int[] c = Config.get().chests.get(chestIndex);
        BlockPos chest = new BlockPos(c[0], c[1], c[2]);
        double chestReach = Math.min(act.reach(), 4.5);

        if (player().containerMenu != player().inventoryMenu) { takeFromMenu(); return; }

        if (opening) {
            if (++openTicks > 40) { opening = false; chestIndex++; }
            return;
        }
        if (player().getEyePosition().distanceTo(Vec3.atCenterOf(chest)) > chestReach) {
            if (!walkTo(chest, feet -> near(feet, chest)) || path.isEmpty()) chestIndex++;
            return;
        }
        if (player().isShiftKeyDown()) return; // đang ngồi thì không mở được rương
        float[] a = act.anglesTo(Vec3.atCenterOf(chest));
        act.look(a[0], a[1]);
        suppressTicks = 6; // đừng ép "ngồi" khi đang cầm rương/phễu mà muốn mở rương lấy đồ
        EasyHopper.setForceSuppressed(true);
        mc.gameMode.useItemOn(player(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(chest), Direction.UP, chest, false));
        opening = true;
        openTicks = 0;
        cooldown = 8; // chờ server gửi nội dung rương
    }

    private void takeFromMenu() {
        var menu = player().containerMenu;
        var inv = player().getInventory();
        long free = 0;
        for (int i = 0; i < 36; i++) if (inv.getItem(i).isEmpty()) free++;

        if (act.count(wanted) < needed(wanted) && free > 0)
            for (Slot s : menu.slots)
                if (s.container != inv && s.getItem().is(wanted)) {
                    click(s);
                    return;
                }
        // Túi đầy: trả lại vật liệu xây không còn cần
        if (free == 0 && act.count(wanted) == 0)
            for (Slot s : menu.slots) {
                Item it = s.getItem().getItem();
                if (s.container == inv && it != scaffold() && needed(it) == 0
                        && targets.values().stream().anyMatch(t -> t.getBlock().asItem() == it)) {
                    click(s);
                    return;
                }
            }
        boolean got = act.count(wanted) > 0;
        player().closeContainer();
        opening = false;
        cooldown = 5;
        if (got) phase = returnPhase;
        else if (free == 0) { say("Túi đầy, hãy dọn bớt rồi bấm Bắt đầu lại"); finished = true; }
        else chestIndex++;
    }

    private void click(Slot s) {
        mc.gameMode.handleInventoryMouseClick(player().containerMenu.containerId, s.index, 0, ClickType.QUICK_MOVE, player());
        cooldown = 3;
    }

    // ---------------------------------------------------------------- đổ nước

    private boolean waterDone(WaterJob j) {
        if (j.waterlog()) {
            BlockState st = mc.level.getBlockState(j.pos());
            if (!placed(j.pos())) return true; // khối chưa được đặt thì không có gì để ngập
            return st.hasProperty(BlockStateProperties.WATERLOGGED) && st.getValue(BlockStateProperties.WATERLOGGED);
        }
        FluidState fs = mc.level.getFluidState(j.pos());
        return fs.isSource() && fs.is(FluidTags.WATER);
    }

    private void water(Config cfg) {
        waterJobs.removeIf(this::waterDone);
        if (!cfg.placeWater || waterJobs.isEmpty()) { startCleanup(); return; }
        Item bucket = Items.WATER_BUCKET;
        if (act.count(bucket) == 0) {
            if (unavailable.contains(bucket)) {
                say("Hết xô nước, bỏ qua " + waterJobs.size() + " ô nước");
                waterJobs.clear();
                startCleanup();
            } else {
                startRestock(bucket, Phase.WATER);
            }
            return;
        }
        BlockPos me = player().blockPosition();
        WaterJob job = waterJobs.stream().filter(j -> !waterDeferred.contains(j))
                .min(Comparator.<WaterJob>comparingInt(j -> j.pos().getY())
                        .thenComparingDouble(j -> j.pos().distSqr(me)))
                .orElse(null);
        if (job == null) { startCleanup(); return; }
        if (!act.hold(bucket)) { cooldown = 2; return; }

        int t = waterTries.merge(job, 1, Integer::sum);
        if (t > 6) { waterDeferred.add(job); return; }
        Actions.Aim aim = act.findWaterAim(job.pos(), job.waterlog());
        if (aim != null) {
            act.useBucket(aim);
            cooldown = Math.max(4, cfg.delay);
            return;
        }
        if (!walkTo(job.pos(), feet -> near(feet, job.pos())) || path.isEmpty()) waterDeferred.add(job);
    }

    private void startCleanup() {
        phase = Phase.CLEANUP;
        say("Đang phá khối tạm...");
    }

    // ---------------------------------------------------------------- dọn khối tạm

    private void cleanup() {
        temp.removeIf(p -> mc.level.getBlockState(p).canBeReplaced());
        List<BlockPos> order = temp.stream()
                .filter(p -> !deferred.contains(p) && !holdsFallingBlock(p))
                .sorted(Comparator.<BlockPos>comparingInt(BlockPos::getY).reversed()
                        .thenComparingDouble(p -> p.distSqr(player().blockPosition())))
                .toList();
        if (order.isEmpty()) {
            doneCount = countDone();
            long left = targets.size() - doneCount;
            say("Hoàn tất. Còn " + left + " khối chưa đặt được, " + temp.size() + " khối tạm chưa phá.");
            if (!unavailable.isEmpty())
                say("Thiếu: " + String.join(", ", unavailable.stream().map(BuildTask::name).toList()));
            finished = true;
            return;
        }
        BlockPos p = order.get(0);
        if (player().getEyePosition().distanceTo(Vec3.atCenterOf(p)) <= act.reach() && safeToBreak(p)) {
            startMining(p);
            return;
        }
        BlockPos from = player().blockPosition();
        if (!walkTo(p, feet -> near(feet, p) && !same(feet, from)
                && !(feet.x() == p.getX() && feet.z() == p.getZ() && feet.y() - 1 > p.getY()))
                || path.isEmpty())
            deferred.add(p);
    }

    private boolean holdsFallingBlock(BlockPos p) {
        return mc.level.getBlockState(p.above()).getBlock() instanceof FallingBlock && targets.containsKey(p.above());
    }

    /** Không phá khối đang đứng nếu bên dưới sâu hơn 3 ô. */
    private boolean safeToBreak(BlockPos p) {
        if (!player().blockPosition().below().equals(p)) return true;
        for (int k = 1; k <= 3; k++)
            if (!mc.level.getBlockState(p.below(k)).canBeReplaced()) return true;
        return false;
    }

    private void startMining(BlockPos p) {
        releaseMoveKeys();
        mining = p;
        mineTicks = 0;
        mc.gameMode.startDestroyBlock(p, Direction.UP);
    }

    private void tickMining() {
        if (mc.level.getBlockState(mining).canBeReplaced()) {
            temp.remove(mining);
            mining = null;
            cooldown = 6;
        } else if (++mineTicks > 200) {
            deferred.add(mining);
            mc.gameMode.stopDestroyBlock();
            mining = null;
        } else {
            act.mine(mining);
        }
    }
}
