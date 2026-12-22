package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * Các widget vẽ tay cho bảng điều khiển. Hàm vẽ cố tình KHÔNG đặt @Override: nếu tên hàm vẽ của
 * Minecraft khác đi thì nó rơi về hình dạng mặc định thay vì làm hỏng bản build.
 */
final class StyledWidgets {
    static final int GOLD = 0xFFE8B84A;

    private StyledWidgets() {}

    enum Look { NORMAL, SELECTED, GREEN, YELLOW, RED, SWITCH, PANEL }

    record Frame(int x, int y, int w, int h, String title) {}
    record Label(int x, int y, String text, int color) {}

    static class StyledButton extends Button {
        final Look look;
        final BooleanSupplier on;
        final List<Frame> frames = new ArrayList<>();
        final List<Label> labels = new ArrayList<>();
        boolean selected;

        StyledButton(int x, int y, int w, int h, Component msg, Button.OnPress press, Look look, BooleanSupplier on) {
            super(x, y, w, h, msg, press, Button.DEFAULT_NARRATION);
            this.look = look;
            this.on = on;
        }

        @Override
        protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (look == Look.PANEL) {
                g.fill(x, y, x + w, y + h, 0xEE141414);
                outline(g, x, y, w, h, 0xFF3A3A3A);
                for (Frame f : frames) {
                    outline(g, f.x(), f.y(), f.w(), f.h(), 0xFF3A3A3A);
                    if (f.title() != null) {
                        int tw = font.width(f.title());
                        g.fill(f.x() + 6, f.y() - 1, f.x() + 10 + tw, f.y() + 1, 0xEE141414);
                        g.drawString(font, f.title(), f.x() + 8, f.y() - 4, 0xFFB0B0B0);
                    }
                }
                for (Label l : labels) g.drawString(font, l.text(), l.x(), l.y(), l.color());
                return;
            }
            boolean hov = active && isHoveredOrFocused();
            Component msg = getMessage();
            if (look == Look.SWITCH) {
                g.fill(x, y, x + w, y + h, 0xFF161616); // phủ nền nút mặc định
                boolean state = on != null && on.getAsBoolean();
                int ty = y + (h - 9) / 2;
                g.fill(x, ty, x + 19, ty + 9, state ? 0xFF3DDC5A : 0xFF6A6A6A);
                int kx = state ? x + 11 : x + 1;
                g.fill(kx, ty + 1, kx + 7, ty + 8, 0xFFF2F2F2);
                int c = !active ? 0xFF707070 : hov ? 0xFFFFFFFF : 0xFFE0E0E0;
                g.drawString(font, msg, x + 24, y + (h - 8) / 2, c);
                return;
            }
            int bg, border, fg = active ? 0xFFFFFFFF : 0xFF808080;
            switch (look) {
                case GREEN -> { bg = hov ? 0xFF3FBF55 : 0xFF2E9E43; border = 0xFF63D97A; }
                case YELLOW -> { bg = hov ? 0xFFE0B83A : 0xFFC9A22E; border = 0xFFF0D060; fg = active ? 0xFF1A1A1A : 0xFF6A5A20; }
                case RED -> { bg = hov ? 0xFFDB4646 : 0xFFB83636; border = 0xFFF07070; }
                case SELECTED -> { bg = 0xFF4A4630; border = GOLD; }
                default -> { bg = hov ? 0xFF505050 : 0xFF3A3A3A; border = 0xFF5A5A5A; }
            }
            if (!active && (look == Look.GREEN || look == Look.YELLOW || look == Look.RED)) { bg = 0xFF303030; border = 0xFF444444; }
            g.fill(x, y, x + w, y + h, bg);
            outline(g, x, y, w, h, border);
            g.drawCenteredString(font, msg, x + w / 2, y + (h - 8) / 2, fg);
        }
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** Thanh trượt: nhãn bên trái, giá trị bên phải, rãnh mỏng ở dưới. */
    static final class StyledSlider extends AbstractSliderButton {
        private final String label, unit;
        private final double min, max, step;
        private final DoubleConsumer setter;

        StyledSlider(int x, int y, int w, int h, String label, String unit, double min, double max, double step,
                     double current, DoubleConsumer setter) {
            super(x, y, w, h, Component.empty(), (current - min) / (max - min));
            this.label = label;
            this.unit = unit;
            this.min = min;
            this.max = max;
            this.step = step;
            this.setter = setter;
            updateMessage();
        }

        private double actual() {
            double v = Math.round((min + value * (max - min)) / step) * step;
            return Math.max(min, Math.min(max, v));
        }

        private String valueText() {
            return (step < 1 ? String.format(Locale.ROOT, "%.1f", actual()) : String.format(Locale.ROOT, "%.0f", actual()))
                    + " " + unit;
        }

        @Override
        protected void updateMessage() {
            if (label == null) return;
            setMessage(Component.literal(label + ": " + valueText()));
        }

        @Override
        protected void applyValue() {
            setter.accept(actual());
            Config.get().touch();
        }

        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hov = isHoveredOrFocused();
            g.drawString(font, label, x + 2, y + 1, hov ? 0xFFFFFFFF : 0xFFC8C8C8);
            String v = valueText();
            g.drawString(font, v, x + w - 2 - font.width(v), y + 1, 0xFFFFFFFF);
            int ty = y + h - 4, tx0 = x + 4, tx1 = x + w - 4;
            g.fill(tx0, ty, tx1, ty + 2, 0xFF5A5A5A);
            int kx = tx0 + (int) (value * (tx1 - tx0));
            g.fill(tx0, ty, kx, ty + 2, 0xFF8A8A8A);
            g.fill(kx - 2, ty - 2, kx + 2, ty + 4, hov ? 0xFFFFFFFF : 0xFFD8D8D8);
        }
    }
}
