package dev.autobuilder;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class AutoBuilderClient implements ClientModInitializer {
    public static AutoBuilderClient INSTANCE;
    public static KeyMapping openKey;

    private Schematic schematic;
    private String loadedName = "";
    private BuildTask task;
    private boolean paused;
    private Schematic rotCache, rotCacheSrc;
    private int rotCacheTurns = -1;

    /** Bản đã xoay theo cấu hình hiện tại, dùng cho xem trước. */
    Schematic previewSchematic() {
        if (schematic == null) return null;
        int turns = Config.get().rotation;
        if (rotCache == null || rotCacheSrc != schematic || rotCacheTurns != turns) {
            rotCache = schematic.rotated(turns);
            rotCacheSrc = schematic;
            rotCacheTurns = turns;
        }
        return rotCache;
    }

    // ---------------------------------------------------------------- khởi tạo

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        Config cfg = Config.get();

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("autobuilder", "main"));
        openKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.autobuilder.gui", InputConstants.Type.KEYSYM, 66, category)); // phím B

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("autobuilder", "hud"), new AutoBuilderHud());

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            cfg.tickSave();
            while (openKey.consumeClick()) if (mc.screen == null) mc.setScreen(new AutoBuilderScreen(null));

            if (task != null && (mc.player == null || mc.level == null || mc.player.isDeadOrDying())) stop();
            if (task != null && !paused) {
                task.tick();
                if (task.finished) {
                    String done = "Đã xong (" + task.done() + "/" + task.total() + " khối)";
                    stop();
                    if (mc.player != null) chat(done);
                }
            }
            // Bật EasyHopper chỉ khi đang xây (không tạm dừng/dừng/xong); đọc live nên đổi toggle có hiệu lực ngay
            EasyHopper.setActive(task != null && !paused && cfg.autoEasyHopper);
            EasyHopper.tick(mc);
            Preview.tick(mc, cfg, previewSchematic());
        });

        ClientCommandRegistrationCallback.EVENT.register((d, registry) -> d.register(literal("ab")
                .then(literal("gui").executes(c -> {
                    Minecraft.getInstance().schedule(() -> Minecraft.getInstance().setScreen(new AutoBuilderScreen(null)));
                    return 1;
                }))
                .then(literal("load").then(argument("file", StringArgumentType.greedyString()).executes(c ->
                        feedback(c.getSource(), loadSchematic(StringArgumentType.getString(c, "file"))))))
                .then(literal("origin")
                        .executes(c -> feedback(c.getSource(), setOrigin(c.getSource().getPlayer().blockPosition())))
                        .then(argument("x", IntegerArgumentType.integer())
                                .then(argument("y", IntegerArgumentType.integer())
                                        .then(argument("z", IntegerArgumentType.integer()).executes(c -> feedback(c.getSource(),
                                                setOrigin(new BlockPos(IntegerArgumentType.getInteger(c, "x"),
                                                        IntegerArgumentType.getInteger(c, "y"),
                                                        IntegerArgumentType.getInteger(c, "z")))))))))
                .then(literal("rotate").executes(c -> feedback(c.getSource(), rotate())))
                .then(literal("chest")
                        .then(literal("add").executes(c -> {
                            HitResult hit = Minecraft.getInstance().hitResult;
                            if (!(hit instanceof BlockHitResult b) || hit.getType() != HitResult.Type.BLOCK)
                                return feedback(c.getSource(), "Hãy nhìn vào rương/shulker rồi gõ lại");
                            BlockPos p = b.getBlockPos();
                            cfg.chests.add(new int[]{p.getX(), p.getY(), p.getZ()});
                            cfg.touch();
                            return feedback(c.getSource(), "Đã thêm kho tại " + p.toShortString());
                        }))
                        .then(literal("clear").executes(c -> {
                            cfg.chests.clear();
                            cfg.touch();
                            return feedback(c.getSource(), "Đã xoá danh sách kho");
                        }))
                        .then(literal("list").executes(c -> {
                            for (int[] p : cfg.chests) feedback(c.getSource(), p[0] + " " + p[1] + " " + p[2]);
                            return feedback(c.getSource(), cfg.chests.size() + " kho");
                        })))
                .then(literal("scaffold").then(argument("block", StringArgumentType.greedyString()).executes(c -> {
                    cfg.scaffold = StringArgumentType.getString(c, "block");
                    cfg.touch();
                    return feedback(c.getSource(), "Khối tạm: " + cfg.scaffold);
                })))
                .then(literal("delay").then(argument("ticks", IntegerArgumentType.integer(0, 10)).executes(c -> {
                    cfg.delay = IntegerArgumentType.getInteger(c, "ticks");
                    cfg.touch();
                    return feedback(c.getSource(), "Nghỉ " + cfg.delay + " tick giữa mỗi lượt");
                })))
                .then(literal("materials").executes(c -> {
                    if (schematic == null) return feedback(c.getSource(), "Chưa nạp file");
                    Map<String, Integer> m = new TreeMap<>();
                    for (var st : schematic.blocks.values())
                        m.merge(new ItemStack(st.getBlock().asItem()).getHoverName().getString(), 1, Integer::sum);
                    m.forEach((k, v) -> feedback(c.getSource(), k + " x" + v));
                    return 1;
                }))
                .then(literal("start").executes(c -> feedback(c.getSource(), start())))
                .then(literal("pause").executes(c -> feedback(c.getSource(), pause())))
                .then(literal("stop").executes(c -> feedback(c.getSource(), stop())))
                .then(literal("status").executes(c ->
                        feedback(c.getSource(), task == null ? "Không chạy" : task.status())))));
    }

    private static int feedback(FabricClientCommandSource s, String msg) {
        s.sendFeedback(Component.literal("§b[AutoBuild]§r " + msg));
        return 1;
    }

    private static void chat(String msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal("§b[AutoBuild]§r " + msg), false);
    }

    // ---------------------------------------------------------------- API dùng chung cho lệnh, GUI, HUD

    public static Path schematicDir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("schematics");
    }

    public static List<String> listSchematics() {
        try (Stream<Path> s = Files.list(schematicDir())) {
            return s.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".litematic") || n.endsWith(".schem"))
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public boolean isRunning() { return task != null; }

    public boolean isPaused() { return task != null && paused; }

    public double progress() { return task != null ? task.progress() : 0.0; }

    public int doneBlocks() { return task != null ? task.done() : 0; }

    public int totalBlocks() { return task != null ? task.total() : (schematic != null ? schematic.blocks.size() : 0); }

    public String phaseLabel() {
        if (task == null) return schematic == null ? "Chưa nạp file" : "Sẵn sàng";
        return paused ? "Tạm dừng" : task.phaseLabel();
    }

    public int loadedBlocks() { return schematic != null ? schematic.blocks.size() : 0; }

    public String loadSchematic(String name) {
        Config cfg = Config.get();
        if (task != null) return "Hãy dừng công trình đang xây trước khi đổi file";
        try {
            schematic = Schematic.load(schematicDir().resolve(name));
            loadedName = name;
            cfg.schematicFile = name;
            cfg.touch();
            return "Đã nạp " + name + ": " + schematic.blocks.size() + " khối";
        } catch (Exception e) {
            schematic = null;
            loadedName = "";
            return "Lỗi: " + e.getMessage();
        }
    }

    public String setOrigin(BlockPos p) {
        Config cfg = Config.get();
        if (task != null) return "Hãy dừng công trình đang xây trước khi đổi tọa độ";
        cfg.originSet = true;
        cfg.originX = p.getX();
        cfg.originY = p.getY();
        cfg.originZ = p.getZ();
        cfg.touch();
        return "Gốc công trình: " + p.toShortString() + " (xây về hướng +X, +Y, +Z)";
    }

    public String rotate() {
        Config cfg = Config.get();
        if (task != null) return "Hãy dừng công trình đang xây trước khi xoay";
        cfg.rotation = (cfg.rotation + 1) & 3;
        cfg.touch();
        return "Xoay " + (cfg.rotation * 90) + "°";
    }

    public String start() {
        Config cfg = Config.get();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return "Chưa vào thế giới";
        if (task != null) return "Đang xây rồi";
        if (schematic == null && !cfg.schematicFile.isEmpty()) {
            String msg = loadSchematic(cfg.schematicFile);
            if (schematic == null) return msg;
        }
        if (schematic == null) return "Chưa chọn file schematic";
        if (!cfg.originSet) return "Chưa đặt tọa độ gốc";
        task = new BuildTask(schematic.rotated(cfg.rotation), new BlockPos(cfg.originX, cfg.originY, cfg.originZ));
        paused = false;
        EasyHopper.setActive(cfg.autoEasyHopper);
        return "Bắt đầu xây " + loadedName + " (xoay " + cfg.rotation * 90 + "°)";
    }

    public String pause() {
        if (task == null) return "Không có công trình đang chạy";
        paused = !paused;
        task.releaseKeys();
        EasyHopper.setActive(!paused && Config.get().autoEasyHopper);
        return paused ? "Tạm dừng" : "Tiếp tục";
    }

    public String stop() {
        if (task == null) return "Không có công trình đang chạy";
        task.dispose();
        task = null;
        paused = false;
        EasyHopper.setActive(false);
        return "Đã dừng";
    }
}
