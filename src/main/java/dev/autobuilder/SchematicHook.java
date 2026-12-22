package dev.autobuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;

/** Thay cho LitematicaHook: nguồn trạng thái khối mong muốn chính là BuildTask đang chạy. */
public final class SchematicHook {
    private static volatile Map<BlockPos, BlockState> targets = Map.of();

    private SchematicHook() {}

    static void set(Map<BlockPos, BlockState> map) { targets = map; }

    static void clear() { targets = Map.of(); }

    public static BlockState stateAt(BlockPos pos) { return targets.get(pos); }

    public static Item requiredItem(BlockPos pos) {
        BlockState st = targets.get(pos);
        if (st == null) return null;
        Item item = st.getBlock().asItem();
        return item == Items.AIR ? null : item;
    }
}
