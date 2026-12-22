package dev.autobuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Đọc .litematic và .schem (Sponge v2/v3). Toạ độ tương đối, góc nhỏ nhất là (0,0,0). */
public final class Schematic {
    public final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    public int sizeX, sizeY, sizeZ;

    public static Schematic load(Path file) throws IOException {
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        Schematic s = new Schematic();
        if (file.toString().endsWith(".litematic")) s.litematic(root);
        else s.sponge(root);
        if (s.blocks.isEmpty()) throw new IOException("File không có khối nào (hoặc sai định dạng)");
        s.normalize();
        return s;
    }

    private void litematic(CompoundTag root) throws IOException {
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        for (String name : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(name);
            CompoundTag pos = r.getCompoundOrEmpty("Position"), size = r.getCompoundOrEmpty("Size");
            int sx = size.getIntOr("x", 0), sy = size.getIntOr("y", 0), sz = size.getIntOr("z", 0);
            int ox = pos.getIntOr("x", 0) + (sx < 0 ? sx + 1 : 0);
            int oy = pos.getIntOr("y", 0) + (sy < 0 ? sy + 1 : 0);
            int oz = pos.getIntOr("z", 0) + (sz < 0 ? sz + 1 : 0);
            sx = Math.abs(sx); sy = Math.abs(sy); sz = Math.abs(sz);

            ListTag list = r.getListOrEmpty("BlockStatePalette");
            List<BlockState> palette = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompoundOrEmpty(i);
                Map<String, String> props = new HashMap<>();
                CompoundTag p = e.getCompoundOrEmpty("Properties");
                for (String k : p.keySet()) props.put(k, p.getStringOr(k, ""));
                palette.add(state(e.getStringOr("Name", "minecraft:air"), props));
            }
            long[] data = r.getLongArray("BlockStates").orElseThrow(() -> new IOException("Thiếu BlockStates"));
            int bits = BitArray.bitsFor(palette.size());
            for (int y = 0; y < sy; y++)
                for (int z = 0; z < sz; z++)
                    for (int x = 0; x < sx; x++) {
                        long index = (long) y * sx * sz + (long) z * sx + x;
                        put(ox + x, oy + y, oz + z, palette.get(BitArray.get(data, bits, index)));
                    }
        }
    }

    private void sponge(CompoundTag root) throws IOException {
        CompoundTag s = root.contains("Schematic") ? root.getCompoundOrEmpty("Schematic") : root;
        int w = s.getShortOr("Width", (short) 0) & 0xFFFF, l = s.getShortOr("Length", (short) 0) & 0xFFFF;
        CompoundTag holder = s.contains("Blocks") ? s.getCompoundOrEmpty("Blocks") : s;
        CompoundTag pal = holder.getCompoundOrEmpty("Palette");
        byte[] data = holder.getByteArray(s.contains("Blocks") ? "Data" : "BlockData")
                .orElseThrow(() -> new IOException("Thiếu dữ liệu khối"));
        Map<Integer, BlockState> palette = new HashMap<>();
        for (String key : pal.keySet()) {
            int br = key.indexOf('[');
            Map<String, String> props = new HashMap<>();
            if (br >= 0)
                for (String kv : key.substring(br + 1, key.length() - 1).split(",")) {
                    String[] a = kv.split("=");
                    props.put(a[0], a[1]);
                }
            palette.put(pal.getIntOr(key, 0), state(br < 0 ? key : key.substring(0, br), props));
        }
        int i = 0, index = 0;
        while (i < data.length) {
            int value = 0, shift = 0, b;
            do {
                b = data[i++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            put(index % w, index / (w * l), (index / w) % l, palette.get(value));
            index++;
        }
    }

    private static BlockState state(String name, Map<String, String> props) throws IOException {
        Identifier id = Identifier.tryParse(name);
        Block block = id == null ? null : BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (block == null) throw new IOException("Khối không tồn tại trong bản này: " + name);
        BlockState st = block.defaultBlockState();
        for (var e : props.entrySet()) {
            Property<?> p = block.getStateDefinition().getProperty(e.getKey());
            if (p != null) st = with(st, p, e.getValue());
        }
        return st;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState st, Property<T> p, String value) {
        return p.getValue(value).map(v -> st.setValue(p, v)).orElse(st);
    }

    private void put(int x, int y, int z, BlockState st) {
        if (st != null && !st.isAir() && !st.is(Blocks.STRUCTURE_VOID)) blocks.put(new BlockPos(x, y, z), st);
    }

    private void normalize() {
        int x = Integer.MAX_VALUE, y = x, z = x;
        for (BlockPos p : blocks.keySet()) {
            x = Math.min(x, p.getX()); y = Math.min(y, p.getY()); z = Math.min(z, p.getZ());
        }
        Map<BlockPos, BlockState> moved = new LinkedHashMap<>();
        for (var e : blocks.entrySet()) moved.put(e.getKey().offset(-x, -y, -z), e.getValue());
        blocks.clear();
        blocks.putAll(moved);
        sizeX = sizeY = sizeZ = 0;
        for (BlockPos p : blocks.keySet()) {
            sizeX = Math.max(sizeX, p.getX() + 1);
            sizeY = Math.max(sizeY, p.getY() + 1);
            sizeZ = Math.max(sizeZ, p.getZ() + 1);
        }
    }

    /** Bản xoay theo chiều kim đồng hồ (nhìn từ trên xuống), quarterTurns lần 90 độ. */
    public Schematic rotated(int quarterTurns) {
        int turns = Math.floorMod(quarterTurns, 4);
        if (turns == 0) return this;
        Rotation rot = switch (turns) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            default -> Rotation.COUNTERCLOCKWISE_90;
        };
        Schematic out = new Schematic();
        for (var e : blocks.entrySet()) {
            BlockPos p = e.getKey();
            int x = p.getX(), z = p.getZ(), nx, nz;
            switch (turns) {
                case 1 -> { nx = (sizeZ - 1) - z; nz = x; }
                case 2 -> { nx = (sizeX - 1) - x; nz = (sizeZ - 1) - z; }
                default -> { nx = z; nz = (sizeX - 1) - x; }
            }
            out.blocks.put(new BlockPos(nx, p.getY(), nz), e.getValue().rotate(rot));
        }
        out.normalize();
        return out;
    }
}
