package dev.autobuilder;

import com.mojang.blaze3d.platform.InputConstants;
import dev.autobuilder.StyledWidgets.Frame;
import dev.autobuilder.StyledWidgets.Label;
import dev.autobuilder.StyledWidgets.Look;
import dev.autobuilder.StyledWidgets.StyledButton;
import dev.autobuilder.StyledWidgets.StyledSlider;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bảng điều khiển: mọi thao tác ghi thẳng vào Config (lưu tự động), có hiệu lực ngay cả khi đang xây. */
public final class AutoBuilderScreen extends Screen {
    private static final String VERSION = "v1.2.0";
    private static final int DROP_ROWS = 6;

    private final Screen parent;
    private final Config cfg = Config.get();
    private List<String> files = new ArrayList<>();
    private int fileIndex;

    private StyledButton ddBtn, startBtn, pauseBtn, stopBtn, keyBtn, getPosBtn;
    private final StyledButton[] rotBtns = new StyledButton[4];
    private EditBox bx, by, bz;
    private boolean listening;
    private boolean dropdownOpen;
    private int dropScroll;
    private int panelX, panelY, panelW, barY, rowH;
    private String message = "";

    public AutoBuilderScreen(Screen parent) {
        super(Component.literal("AutoBuilder Settings"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() { return false; } // không dừng game: công trình vẫn chạy khi mở bảng

    @Override
    protected void init() {
        files = AutoBuilderClient.listSchematics();
        fileIndex = Math.max(0, files.indexOf(cfg.schematicFile));

        rowH = Math.max(13, Math.min(20, (height - 110) / 12));
        int rs = rowH + 2;
        panelW = Math.min(330, width - 8);
        int inner = panelW - 16;
        int bh = rowH;

        int s1 = 10 + 2 * rs + 4, s2 = 10 + rs + 4, s3 = 3 * rs + 4, s4 = 5 * rs + 4;
        int panelH = 18 + 10 + s1 + 4 + s2 + 4 + s3 + 4 + s4 + 4 + rs + 6;
        panelX = (width - panelW) / 2;
        panelY = Math.max(2, (height - panelH) / 2);
        int x = panelX + 8;
        int y = panelY + 18;

        StyledButton panel = addRenderableWidget(new StyledButton(panelX, panelY, panelW, panelH, Component.empty(),
                b -> { }, Look.PANEL, null));
        panel.active = false;
        panel.labels.add(new Label(panelX + 8, panelY + 6, "AutoBuilder Settings", 0xFFFFFFFF));
        panel.labels.add(new Label(panelX + 8 + font.width("AutoBuilder Settings ") + 2, panelY + 7, VERSION, 0xFFE8B84A));

        addRenderableWidget(new StyledButton(panelX + panelW - 16, panelY + 3, 12, 12, Component.literal("x"),
                b -> onClose(), Look.NORMAL, null));

        barY = y + 2;
        y += 10;

        // ---- Schematic Selection
        panel.frames.add(new Frame(x, y + 4, inner, s1 - 4, "Schematic Selection"));
        int cy = y + 10;
        ddBtn = addRenderableWidget(new StyledButton(x + 4, cy, inner - 8, bh, ddText(), b -> {
            if (!files.isEmpty()) dropdownOpen = !dropdownOpen;
        }, Look.NORMAL, null));
        cy += rs;
        panel.labels.add(new Label(x + 6, cy + (bh - 8) / 2, "Rotation:", 0xFFC8C8C8));
        int rx0 = x + 6 + font.width("Rotation:") + 6;
        int rw = (x + inner - 4 - rx0 - 3 * 4) / 4;
        for (int i = 0; i < 4; i++) {
            final int turns = i;
            rotBtns[i] = addRenderableWidget(new StyledButton(rx0 + i * (rw + 4), cy, rw, bh,
                    Component.literal(i * 90 + "°"), b -> {
                cfg.rotation = turns;
                cfg.touch();
            }, Look.NORMAL, null));
        }
        y += s1 + 4;

        // ---- Target Coordinates
        panel.frames.add(new Frame(x, y + 4, inner, s2 - 4, "Target Coordinates"));
        cy = y + 10;
        int setW = Math.min(80, inner / 4);
        int bw = (inner - 8 - setW - 3 * 12 - 3 * 6) / 3;
        int bx0 = x + 4;
        String[] names = {"X:", "Y:", "Z:"};
        EditBox[] boxes = new EditBox[3];
        Integer[] vals = {cfg.originX, cfg.originY, cfg.originZ};
        for (int i = 0; i < 3; i++) {
            panel.labels.add(new Label(bx0 + 2, cy + (bh - 8) / 2, names[i], 0xFFC8C8C8));
            boxes[i] = box(bx0 + 12, cy, bw, bh, names[i], cfg.originSet ? vals[i] : null);
            bx0 += 12 + bw + 6;
        }
        bx = boxes[0];
        by = boxes[1];
        bz = boxes[2];
        getPosBtn = addRenderableWidget(new StyledButton(x + inner - 4 - setW, cy, setW, bh,
                Component.literal("Set Current Pos"), b -> {
            var p = Minecraft.getInstance().player;
            if (p == null) return;
            BlockPos pos = p.blockPosition();
            bx.setValue(Integer.toString(pos.getX()));
            by.setValue(Integer.toString(pos.getY()));
            bz.setValue(Integer.toString(pos.getZ()));
            applyOrigin();
        }, Look.NORMAL, null));
        y += s2 + 4;

        // ---- sliders
        panel.frames.add(new Frame(x, y + 2, inner, s3, null));
        cy = y + 4;
        addRenderableWidget(new StyledSlider(x + 4, cy, inner - 8, bh, "Placement Delay", "ticks", 0, 10, 1,
                cfg.delay, v -> cfg.delay = (int) v));
        cy += rs;
        addRenderableWidget(new StyledSlider(x + 4, cy, inner - 8, bh, "Blocks Per Tick", "bpt", 1, 8, 1,
                cfg.blocksPerTick, v -> cfg.blocksPerTick = (int) v));
        cy += rs;
        addRenderableWidget(new StyledSlider(x + 4, cy, inner - 8, bh, "Reach Distance", "blocks", 3.0, 6.0, 0.1,
                cfg.range, v -> cfg.range = v));
        y += s3 + 4;

        // ---- toggles (2 cột)
        panel.frames.add(new Frame(x, y + 2, inner, s4, null));
        int cw = (inner - 12) / 2;
        int lx = x + 6, rxx = x + 6 + cw + 4;
        cy = y + 4;
        toggle(lx, cy, cw, bh, "Anti-AirPlace", () -> cfg.antiAirPlace, v -> cfg.antiAirPlace = v);
        toggle(rxx, cy, cw, bh, "Water Handling", () -> cfg.placeWater, v -> cfg.placeWater = v);
        cy += rs;
        toggle(lx, cy, cw, bh, "Layer-by-Layer", () -> cfg.layerByLayer, v -> cfg.layerByLayer = v);
        toggle(rxx, cy, cw, bh, "Pathfinding", () -> cfg.usePathfinder, v -> cfg.usePathfinder = v);
        cy += rs;
        toggle(lx, cy, cw, bh, "Support Blocks", () -> cfg.useScaffold, v -> cfg.useScaffold = v);
        toggle(rxx, cy, cw, bh, "Auto EasyHopper", () -> cfg.autoEasyHopper, v -> cfg.autoEasyHopper = v);
        cy += rs;
        toggle(lx, cy, cw, bh, "Auto-Sneak", () -> cfg.autoSneak, v -> cfg.autoSneak = v);
        toggle(rxx, cy, cw, bh, "Inventory Refill", () -> cfg.inventoryRefill, v -> cfg.inventoryRefill = v);
        cy += rs;
        toggle(lx, cy, cw, bh, "Preview Frame", () -> cfg.showPreview, v -> cfg.showPreview = v);
        toggle(rxx, cy, cw, bh, "Preview Blocks", () -> cfg.previewBlocks, v -> cfg.previewBlocks = v);
        y += s4 + 4;

        // ---- hàng dưới
        int kw = 66;
        int cbw = (inner - kw - 3 * 4) / 3;
        keyBtn = addRenderableWidget(new StyledButton(x, y, kw, bh + 2, keyLabel(), b -> {
            listening = true;
            b.setMessage(Component.literal("Press a key"));
        }, Look.NORMAL, null));
        startBtn = addRenderableWidget(new StyledButton(x + kw + 4, y, cbw, bh + 2, Component.literal("Start"),
                b -> message = AutoBuilderClient.INSTANCE.start(), Look.GREEN, null));
        pauseBtn = addRenderableWidget(new StyledButton(x + kw + 8 + cbw, y, cbw, bh + 2, Component.literal("Pause"),
                b -> message = AutoBuilderClient.INSTANCE.pause(), Look.YELLOW, null));
        stopBtn = addRenderableWidget(new StyledButton(x + kw + 12 + 2 * cbw, y, cbw, bh + 2, Component.literal("Stop"),
                b -> message = AutoBuilderClient.INSTANCE.stop(), Look.RED, null));
        refreshStates();
    }

    private EditBox box(int x, int y, int w, int h, String label, Integer value) {
        EditBox e = new EditBox(font, x, y, w, h, Component.literal(label));
        e.setMaxLength(9);
        e.setFilter(s -> s.matches("-?\\d*"));
        if (value != null) e.setValue(Integer.toString(value));
        e.setResponder(s -> applyOrigin());
        return addRenderableWidget(e);
    }

    private void applyOrigin() {
        try {
            int x = Integer.parseInt(bx.getValue()), y = Integer.parseInt(by.getValue()), z = Integer.parseInt(bz.getValue());
            cfg.originSet = true;
            cfg.originX = x;
            cfg.originY = y;
            cfg.originZ = z;
            cfg.touch();
        } catch (NumberFormatException ignored) {
            // chưa nhập đủ ba ô
        }
    }

    private void toggle(int x, int y, int w, int h, String label, BooleanSupplier get, Consumer<Boolean> set) {
        addRenderableWidget(new StyledButton(x, y, w, h, Component.literal(label), b -> {
            set.accept(!get.getAsBoolean());
            cfg.touch();
        }, Look.SWITCH, get));
    }

    private Component keyLabel() {
        return Component.literal("Keybind: ").append(AutoBuilderClient.openKey.getTranslatedKeyMessage());
    }

    private Component ddText() {
        String f = files.isEmpty() ? "(schematics folder is empty)" : files.get(fileIndex);
        int max = Math.max(10, (panelW - 60) / 6);
        if (f.length() > max) f = f.substring(0, max - 1) + "…";
        return Component.literal("Schematic: " + f + (files.isEmpty() ? "" : "  v"));
    }

    private void select(int index) {
        if (index < 0 || index >= files.size()) return;
        fileIndex = index;
        message = AutoBuilderClient.INSTANCE.loadSchematic(files.get(index));
        ddBtn.setMessage(ddText());
    }

    private void refreshStates() {
        AutoBuilderClient c = AutoBuilderClient.INSTANCE;
        boolean running = c.isRunning();
        startBtn.active = !running;
        pauseBtn.active = running;
        stopBtn.active = running;
        ddBtn.active = !running && !files.isEmpty();
        getPosBtn.active = !running;
        for (int i = 0; i < 4; i++) {
            rotBtns[i].active = !running;
            StyledButton r = rotBtns[i];
            // gán lại kiểu bằng cách thay đổi trạng thái chọn: vẽ viền vàng qua thông báo nhãn
            r.selected = cfg.rotation == i;
        }
        for (EditBox e : new EditBox[]{bx, by, bz}) e.setEditable(!running);
        pauseBtn.setMessage(Component.literal(c.isPaused() ? "Resume" : "Pause"));
    }

    @Override
    public void tick() {
        refreshStates();
        if (!listening) keyBtn.setMessage(keyLabel());
        if (dropdownOpen && AutoBuilderClient.INSTANCE.isRunning()) dropdownOpen = false;
    }

    // ---------------------------------------------------------------- phím gán

    private void bind(InputConstants.Key key) {
        AutoBuilderClient.openKey.setKey(key);
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        listening = false;
        keyBtn.setMessage(keyLabel());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listening) {
            if (event.key() == 256) { // ESC: huỷ
                listening = false;
                keyBtn.setMessage(keyLabel());
            } else {
                bind(InputConstants.Type.KEYSYM.getOrCreate(event.key()));
            }
            return true;
        }
        if (dropdownOpen && event.key() == 256) { dropdownOpen = false; return true; }
        if (!(getFocused() instanceof EditBox) && AutoBuilderClient.openKey.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    private int dropIndexAt(double mx, double my) {
        int x = ddBtn.getX() + 4, y = ddBtn.getY() + ddBtn.getHeight(), w = ddBtn.getWidth() - 8;
        if (mx < x || mx >= x + w || my < y) return -1;
        int row = (int) ((my - y) / rowH);
        int shown = Math.min(DROP_ROWS, files.size() - dropScroll);
        return row >= 0 && row < shown ? dropScroll + row : -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listening) {
            if (event.button() >= 2) {
                bind(InputConstants.Type.MOUSE.getOrCreate(event.button())); // chuột giữa/phụ
                return true;
            }
            listening = false; // chuột trái/phải: huỷ gán
            keyBtn.setMessage(keyLabel());
        }
        if (dropdownOpen) {
            int idx = dropIndexAt(event.x(), event.y());
            if (idx >= 0) {
                select(idx);
                dropdownOpen = false;
                return true;
            }
            boolean onBtn = ddBtn.isMouseOver(event.x(), event.y());
            dropdownOpen = false;
            if (onBtn) return true; // bấm lại nút để đóng
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (dropdownOpen && files.size() > DROP_ROWS) {
            dropScroll = Math.max(0, Math.min(files.size() - DROP_ROWS, dropScroll - (int) Math.signum(scrollY)));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    // ---------------------------------------------------------------- vẽ

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        AutoBuilderClient c = AutoBuilderClient.INSTANCE;
        int x = panelX + 8, w = panelW - 16;

        // thanh tiến độ ngay dưới tiêu đề
        g.fill(x, barY, x + w, barY + 7, 0xFF262626);
        g.fill(x, barY, x + (int) (w * c.progress()), barY + 7, 0xFF3FA34D);
        String txt = c.isRunning()
                ? Math.round(c.progress() * 100) + "%  " + c.doneBlocks() + "/" + c.totalBlocks() + "  " + c.phaseLabel()
                : c.phaseLabel() + (c.loadedBlocks() > 0 ? "  (" + c.loadedBlocks() + " blocks)" : "");
        g.drawCenteredString(font, txt, x + w / 2, barY - 1, 0xFFFFFFFF);

        // lựa chọn xoay: viền vàng quanh nút đang chọn
        for (int i = 0; i < 4; i++)
            if (cfg.rotation == i)
                StyledWidgets.outline(g, rotBtns[i].getX(), rotBtns[i].getY(), rotBtns[i].getWidth(), rotBtns[i].getHeight(),
                        StyledWidgets.GOLD);

        if (dropdownOpen) renderDropdown(g, mouseX, mouseY);
        if (!message.isEmpty()) g.drawCenteredString(font, message, width / 2, Math.min(height - 10, panelY + panelHeight() + 4), 0xFFFFE08A);
    }

    private int panelHeight() {
        return stopBtn.getY() + stopBtn.getHeight() + 6 - panelY;
    }

    private void renderDropdown(GuiGraphics g, int mouseX, int mouseY) {
        int x = ddBtn.getX() + 4, y = ddBtn.getY() + ddBtn.getHeight(), w = ddBtn.getWidth() - 8;
        int shown = Math.min(DROP_ROWS, files.size() - dropScroll);
        int h = shown * rowH;
        g.fill(x, y, x + w, y + h, 0xFF101010);
        StyledWidgets.outline(g, x, y, w, h, 0xFF6A6A6A);
        int hover = dropIndexAt(mouseX, mouseY);
        for (int i = 0; i < shown; i++) {
            int idx = dropScroll + i;
            int ry = y + i * rowH;
            if (idx == hover) g.fill(x + 1, ry, x + w - 1, ry + rowH, 0xFF3A3A3A);
            int color = idx == fileIndex ? StyledWidgets.GOLD : 0xFFE0E0E0;
            g.drawString(font, files.get(idx), x + 4, ry + (rowH - 8) / 2, color);
        }
        if (files.size() > DROP_ROWS)
            g.drawString(font, (dropScroll + 1) + "-" + (dropScroll + shown) + "/" + files.size(),
                    x + w - 60, y + h + 2, 0xFF909090);
    }

    @Override
    public void onClose() {
        cfg.save();
        Minecraft.getInstance().setScreen(parent);
    }
}
