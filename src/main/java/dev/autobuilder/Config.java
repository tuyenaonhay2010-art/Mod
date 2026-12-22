package dev.autobuilder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Cấu hình chung của AutoBuilder và EasyHopper. Luôn đọc qua Config.get() để có giá trị mới nhất. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("autobuilder.json");
    private static Config instance;

    private transient boolean dirty;
    private transient int sinceSave;
    private transient Set<Item> resolvedItems;
    private transient Item scaffoldCache;
    private transient String scaffoldKey;

    // ---- AutoBuilder
    /** Toạ độ rương / shulker lấy đồ. */
    public List<int[]> chests = new ArrayList<>();
    public String scaffold = "minecraft:dirt";
    /** Số tick nghỉ giữa hai lượt đặt (0..10). */
    public int delay = 2;
    /** Số khối đặt mỗi lượt (1..8). */
    public int blocksPerTick = 1;
    /** Tầm với khi đặt (3.0..6.0). */
    public double range = 4.5;
    public boolean autoEasyHopper = true;
    public boolean autoSneak = true;
    public boolean placeWater = true;
    public boolean useScaffold = true;
    public boolean usePathfinder = true;
    public boolean antiAirPlace = true;
    public boolean layerByLayer = true;
    public boolean inventoryRefill = true;
    public boolean showPreview = true;
    public boolean previewBlocks = false;
    public String schematicFile = "";
    /** Số lần xoay 90 độ theo chiều kim đồng hồ (0..3). */
    public int rotation = 0;
    public boolean originSet;
    public int originX, originY, originZ;

    // ---- EasyHopper (EasyRedstone)
    public boolean rotationSpooferEnabled = true;
    public boolean smartPlacementEnabled = true;
    public RotationState rotationState = RotationState.AUTO;
    public boolean showActionBarMessage = true;
    public boolean allowAllBlockItems = false;
    public List<String> enabledItems = defaultItems();

    private static List<String> defaultItems() {
        List<String> l = new ArrayList<>(List.of("minecraft:hopper", "minecraft:dropper", "minecraft:dispenser",
                "minecraft:chest", "minecraft:trapped_chest", "minecraft:ender_chest", "minecraft:barrel",
                "minecraft:shulker_box"));
        for (DyeColor c : DyeColor.values()) l.add("minecraft:" + c.getName() + "_shulker_box");
        l.addAll(List.of("minecraft:comparator", "minecraft:repeater", "minecraft:observer", "minecraft:redstone",
                "minecraft:piston", "minecraft:sticky_piston"));
        return l;
    }

    public static synchronized Config get() {
        if (instance == null) instance = load();
        return instance;
    }

    private static Config load() {
        Config c = null;
        try {
            if (Files.exists(FILE)) c = GSON.fromJson(Files.readString(FILE), Config.class);
        } catch (IOException | RuntimeException e) {
            System.err.println("[AutoBuilder] Không đọc được config: " + e);
        }
        if (c == null) c = new Config();
        c.sanitize();
        return c;
    }

    private void sanitize() {
        if (chests == null) chests = new ArrayList<>();
        if (enabledItems == null) enabledItems = defaultItems();
        if (rotationState == null) rotationState = RotationState.AUTO;
        if (schematicFile == null) schematicFile = "";
        if (scaffold == null) scaffold = "minecraft:dirt";
        delay = Math.max(0, Math.min(10, delay));
        blocksPerTick = Math.max(1, Math.min(8, blocksPerTick));
        range = Math.max(3.0, Math.min(6.0, range));
        rotation = Math.floorMod(rotation, 4);
    }

    /** Đánh dấu đã đổi; được ghi xuống file trong vài tick tới. */
    public void touch() {
        dirty = true;
        resolvedItems = null;
        scaffoldKey = null;
    }

    /** Gọi mỗi tick client. */
    public void tickSave() {
        if (!dirty) return;
        if (++sinceSave >= 10) save();
    }

    public void save() {
        dirty = false;
        sinceSave = 0;
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[AutoBuilder] Không lưu được config: " + e);
        }
    }

    public Item scaffoldItem() {
        if (scaffoldCache == null || !scaffold.equals(scaffoldKey)) {
            Item item = Items.DIRT;
            Identifier id = Identifier.tryParse(scaffold);
            if (id != null) item = BuiltInRegistries.ITEM.getOptional(id).orElse(Items.DIRT);
            scaffoldCache = item;
            scaffoldKey = scaffold;
        }
        return scaffoldCache;
    }

    public boolean isTargetItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (allowAllBlockItems && stack.getItem() instanceof BlockItem) return true;
        if (resolvedItems == null) {
            Set<Item> set = new HashSet<>();
            for (String s : enabledItems) {
                Identifier id = Identifier.tryParse(s);
                if (id == null) continue;
                BuiltInRegistries.ITEM.getOptional(id).ifPresent(set::add);
            }
            resolvedItems = set;
        }
        return resolvedItems.contains(stack.getItem());
    }
}
