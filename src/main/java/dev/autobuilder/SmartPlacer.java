package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;

/** Tự đưa đúng item lên tay (hotbar hoặc tráo từ túi). */
public final class SmartPlacer {
    private SmartPlacer() {}

    public static boolean autoSwapToItem(Minecraft mc, Item item) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return false;
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++)
            if (inv.getItem(i).is(item)) {
                inv.setSelectedSlot(i);
                return true;
            }
        for (int i = 9; i < 36; i++)
            if (inv.getItem(i).is(item)) {
                mc.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId, i, inv.getSelectedSlot(), ClickType.SWAP, p);
                return true;
            }
        return false;
    }
}
