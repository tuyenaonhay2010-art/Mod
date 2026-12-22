package dev.autobuilder;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Khung nhỏ ở góc trái trên: trạng thái, tên file, phần trăm hoàn thành. */
public final class AutoBuilderHud implements HudElement {
    @Override
    public void render(GuiGraphics g, DeltaTracker tickCounter) {
        Minecraft mc = Minecraft.getInstance();
        AutoBuilderClient c = AutoBuilderClient.INSTANCE;
        if (c == null || mc.player == null || mc.options.hideGui) return;
        String file = Config.get().schematicFile;
        if (!c.isRunning() && file.isEmpty()) return;

        int pct = (int) Math.round(c.progress() * 100);
        String l1 = "AutoBuild: " + c.phaseLabel();
        String l2 = file.isEmpty() ? "(chưa chọn file)" : file;
        String l3 = c.isRunning() ? pct + "%  (" + c.doneBlocks() + "/" + c.totalBlocks() + ")" : c.loadedBlocks() + " khối";

        int w = Math.max(mc.font.width(l1), Math.max(mc.font.width(l2), mc.font.width(l3))) + 8;
        int x = 4, y = 4, h = 3 * 11 + 6;
        g.fill(x, y, x + w, y + h, 0x90000000);
        g.drawString(mc.font, l1, x + 4, y + 3, 0xFF7FD4FF);
        g.drawString(mc.font, l2, x + 4, y + 14, 0xFFFFFFFF);
        g.drawString(mc.font, l3, x + 4, y + 25, 0xFFB8F2B8);
        if (c.isRunning()) {
            g.fill(x, y + h, x + w, y + h + 2, 0xFF303030);
            g.fill(x, y + h, x + (int) (w * c.progress()), y + h + 2, 0xFF3FA34D);
        }
    }
}
